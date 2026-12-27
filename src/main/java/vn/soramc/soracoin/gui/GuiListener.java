package vn.soramc.soracoin.gui;

import org.bukkit.Bukkit;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import vn.soramc.soracoin.SoraCoinPlugin;
import vn.soramc.soracoin.config.ConfigManager;
import vn.soramc.soracoin.config.PackageManager;
import vn.soramc.soracoin.model.FlashOfferTemplate;
import vn.soramc.soracoin.model.PersonalOffer;
import vn.soramc.soracoin.model.PromoDealPackage;
import vn.soramc.soracoin.model.TopUpPackage;
import vn.soramc.soracoin.service.CoinService;
import vn.soramc.soracoin.service.OfferAndPackageService;
import vn.soramc.soracoin.storage.StorageProvider;
import vn.soramc.soracoin.util.TextUtil;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

public final class GuiListener implements Listener {
    private final SoraCoinPlugin plugin;
    private final ConfigManager config;
    private final PackageManager packages;
    private final CoinService coinService;
    private final OfferAndPackageService offerService;
    private final GuiManager guiManager;

    private final Map<UUID, Long> clickCooldown = new ConcurrentHashMap<>();

    public GuiListener(
            SoraCoinPlugin plugin,
            ConfigManager config,
            PackageManager packages,
            CoinService coinService,
            OfferAndPackageService offerService,
            GuiManager guiManager
    ) {
        this.plugin = plugin;
        this.config = config;
        this.packages = packages;
        this.coinService = coinService;
        this.offerService = offerService;
        this.guiManager = guiManager;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        UUID uuid = p.getUniqueId();
        String name = p.getName();

        coinService.markOnline(uuid);
        coinService.loadAccountAsync(uuid, name)
                .exceptionally(ex -> {
                    plugin.getLogger().log(Level.WARNING, "[SoraCoin] Lỗi tải tài khoản khi đăng nhập cho " + name, ex);
                    return null;
                });

        // Auto-claim due daily login cards (Thẻ Tuần / Thẻ Premium)
        offerService.claimDueDailyCardsAsync(uuid, name).thenAccept(claimed -> {
            if (claimed.isEmpty()) {
                return;
            }
            runSyncLater(() -> {
                if (!p.isOnline()) {
                    return;
                }
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.2f);
                for (StorageProvider.DailyClaimResult r : claimed) {
                    p.sendMessage(TextUtil.color(config.msg("daily-card-claimed")
                            .replace("%pack%", r.packageName())
                            .replace("%day%", String.valueOf(r.dayNumber()))
                            .replace("%total_days%", String.valueOf(r.totalDays()))
                            .replace("%coin%", TextUtil.formatNumber(r.coinsReceived()))
                            .replace("%balance%", TextUtil.formatNumber(r.newBalance()))));
                }
            }, 40L);
        }).exceptionally(ex -> {
            plugin.getLogger().log(Level.WARNING, "[SoraCoin] Lỗi tự nhận quà thẻ ngày cho " + name, ex);
            return null;
        });

        // Remind player if they have an active Personal Flash Offer
        offerService.getActiveOfferAsync(uuid).thenAccept(opt -> {
            if (opt.isEmpty()) {
                return;
            }
            PersonalOffer o = opt.get();
            runSyncLater(() -> {
                if (!p.isOnline()) {
                    return;
                }
                String rem = OfferAndPackageService.formatRemaining(o.remainingMillis(System.currentTimeMillis()));
                p.sendMessage(TextUtil.color(config.msg("offer-login-reminder")
                        .replace("%title%", o.title())
                        .replace("%vnd%", TextUtil.formatNumber(o.priceVnd()))
                        .replace("%coin%", TextUtil.formatNumber(o.coinAmount()))
                        .replace("%time%", rem)));
            }, 60L);
        }).exceptionally(ex -> {
            plugin.getLogger().log(Level.WARNING, "[SoraCoin] Lỗi nhắc ưu đãi riêng khi đăng nhập cho " + name, ex);
            return null;
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        clickCooldown.remove(uuid);
        guiManager.clearOpenSequence(uuid);
        coinService.evictCache(uuid);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof SoraCoinGuiHolder) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof SoraCoinGuiHolder holder)) {
            return;
        }
        event.setCancelled(true);

        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getClickedInventory() == null || event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }
        if (event.getCurrentItem() == null || event.getCurrentItem().getType().isAir()) {
            return;
        }

        long now = System.currentTimeMillis();
        Long last = clickCooldown.get(player.getUniqueId());
        if (last != null && now - last < 350L) {
            return;
        }
        clickCooldown.put(player.getUniqueId(), now);

        int slot = event.getRawSlot();
        switch (holder.viewType()) {
            case MAIN -> handleMainClick(player, slot);
            case DEPOSIT_HISTORY -> handleHistoryClick(player, true, holder.page(), slot);
            case SPEND_HISTORY -> handleHistoryClick(player, false, holder.page(), slot);
            case TOP_BALANCE -> handleTopClick(player, false, slot);
            case TOP_DEPOSIT -> handleTopClick(player, true, slot);
            case TOPUP_PACKAGES -> handleTopUpPackageClick(player, slot);
            case PROMO_DEALS -> handlePromoDealClick(player, slot);
            case CONFIRM_DEAL -> handleConfirmDealClick(player, holder, slot);
            case ADMIN_PLAYER_LIST -> handleAdminPlayerListClick(player, holder, slot);
            case ADMIN_PLAYER_DETAIL -> handleAdminPlayerDetailClick(player, holder, slot);
            case ADMIN_CONFIRM_GRANT -> handleAdminConfirmGrantClick(player, holder, slot);
        }
    }

    private void handleMainClick(Player player, int slot) {
        switch (slot) {
            case 11 -> {
                if (!checkPerm(player, "soracoin.history")) return;
                guiManager.openHistory(player, true, 1);
            }
            case 12 -> {
                if (!checkPerm(player, "soracoin.history")) return;
                guiManager.openHistory(player, false, 1);
            }
            case 14 -> {
                if (!checkPerm(player, "soracoin.top")) return;
                guiManager.openLeaderboard(player, false);
            }
            case 15 -> {
                if (!checkPerm(player, "soracoin.packages")) return;
                guiManager.openTopUpPackages(player);
            }
            case 16 -> {
                if (!checkPerm(player, "soracoin.packages")) return;
                guiManager.openPromoDeals(player);
            }
            case 22 -> player.closeInventory();
            default -> {
            }
        }
    }

    private void handleHistoryClick(Player player, boolean incoming, int page, int slot) {
        if (!checkPerm(player, "soracoin.history")) return;
        switch (slot) {
            case 45 -> {
                if (page > 1) guiManager.openHistory(player, incoming, page - 1);
            }
            case 48 -> guiManager.openHistory(player, !incoming, 1);
            case 49 -> guiManager.openMainMenu(player);
            case 53 -> guiManager.openHistory(player, incoming, page + 1);
            default -> {
            }
        }
    }

    private void handleTopClick(Player player, boolean byDeposit, int slot) {
        if (!checkPerm(player, "soracoin.top")) return;
        switch (slot) {
            case 49 -> guiManager.openMainMenu(player);
            case 51 -> guiManager.openLeaderboard(player, !byDeposit);
            default -> {
            }
        }
    }

    private void handleTopUpPackageClick(Player player, int slot) {
        if (slot == 22) {
            guiManager.openMainMenu(player);
            return;
        }
        if (!checkPerm(player, "soracoin.packages")) return;
        TopUpPackage pkg = packages.getTopUpBySlot(slot);
        if (pkg == null) {
            return;
        }
        player.closeInventory();
        for (String line : pkg.chatLines()) {
            player.sendMessage(TextUtil.color(line));
        }
        if (pkg.playerCommand() != null && !pkg.playerCommand().isBlank()) {
            String cmd = pkg.playerCommand().startsWith("/")
                    ? pkg.playerCommand().substring(1)
                    : pkg.playerCommand();
            runSyncLater(() -> {
                if (player.isOnline()) {
                    player.performCommand(cmd);
                }
            }, config.externalGuiDelayTicks());
        }
    }

    private void handlePromoDealClick(Player player, int slot) {
        if (slot == 49) {
            guiManager.openMainMenu(player);
            return;
        }
        if (!checkPerm(player, "soracoin.packages")) return;

        // Slot 11: Personal Flash Offer -> send Discord ticket instructions
        if (slot == 11) {
            player.closeInventory();
            offerService.getActiveOfferAsync(player.getUniqueId()).thenAccept(opt ->
                    runSync(() -> {
                        if (!player.isOnline()) {
                            return;
                        }
                        if (opt.isEmpty()) {
                            player.sendMessage(TextUtil.color(config.msg("offer-none")));
                            return;
                        }
                        PersonalOffer o = opt.get();
                        String rem = OfferAndPackageService.formatRemaining(o.remainingMillis(System.currentTimeMillis()));
                        player.sendMessage(TextUtil.color(config.msg("offer-ticket-guide")
                                .replace("%title%", o.title())
                                .replace("%vnd%", TextUtil.formatNumber(o.priceVnd()))
                                .replace("%coin%", TextUtil.formatNumber(o.coinAmount()))
                                .replace("%time%", rem)));
                    })
            ).exceptionally(ex -> {
                plugin.getLogger().log(Level.WARNING, "[SoraCoin] Lỗi đọc ưu đãi riêng khi bấm GUI", ex);
                return null;
            });
            return;
        }

        // Slots 13..15: Claim due daily cards (in case player stayed online past 00:00 UTC+7)
        if (slot >= 13 && slot <= 15) {
            offerService.claimDueDailyCardsAsync(player.getUniqueId(), player.getName()).thenAccept(claimed ->
                    runSync(() -> {
                        if (!player.isOnline()) {
                            return;
                        }
                        if (!claimed.isEmpty()) {
                            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.2f);
                            for (StorageProvider.DailyClaimResult r : claimed) {
                                player.sendMessage(TextUtil.color(config.msg("daily-card-claimed")
                                        .replace("%pack%", r.packageName())
                                        .replace("%day%", String.valueOf(r.dayNumber()))
                                        .replace("%total_days%", String.valueOf(r.totalDays()))
                                        .replace("%coin%", TextUtil.formatNumber(r.coinsReceived()))
                                        .replace("%balance%", TextUtil.formatNumber(r.newBalance()))));
                            }
                            guiManager.openPromoDeals(player);
                        }
                    })
            ).exceptionally(ex -> {
                plugin.getLogger().log(Level.WARNING, "[SoraCoin] Lỗi nhận quà thẻ ngày từ GUI", ex);
                return null;
            });
            return;
        }

        PromoDealPackage deal = packages.getDealBySlot(slot);
        if (deal == null) {
            return;
        }
        if (!deal.isActiveAt(System.currentTimeMillis())) {
            player.sendMessage(TextUtil.color(config.msg("deal-not-active")));
            return;
        }
        guiManager.openConfirmDeal(player, deal);
    }

    private void handleConfirmDealClick(Player player, SoraCoinGuiHolder holder, int slot) {
        String dealId = holder.contextId();
        if (slot == 15) {
            guiManager.openPromoDeals(player);
            return;
        }
        if (slot != 11 || dealId == null) {
            return;
        }
        if (!checkPerm(player, "soracoin.packages")) return;
        PromoDealPackage deal = packages.getDealById(dealId);
        if (deal == null || !deal.isActiveAt(System.currentTimeMillis())) {
            player.closeInventory();
            player.sendMessage(TextUtil.color(config.msg("deal-not-active")));
            return;
        }

        if (!holder.tryConsume()) {
            return;
        }
        String playerName = player.getName();
        player.closeInventory();
        coinService.purchaseDealAsync(
                deal.id(), deal.displayName(), player.getUniqueId(), playerName,
                deal.price(), deal.maxPerPlayer(), deal.globalStock()
        ).thenAccept(res -> runSync(() -> {
            switch (res.outcome()) {
                case SUCCESS -> {
                    String safePlayer = OfferAndPackageService.sanitizePlayerToken(playerName);
                    for (String rawCmd : deal.consoleCommands()) {
                        if (rawCmd == null || rawCmd.isBlank()) {
                            continue;
                        }
                        if (rawCmd.contains("%player%") && safePlayer == null) {
                            plugin.getLogger().warning("[SoraCoin] Skipped deal command due to unsafe player name: " + playerName);
                            continue;
                        }
                        String cmd = OfferAndPackageService.sanitizeControlChars(
                                rawCmd.replace("%player%", safePlayer == null ? "" : safePlayer)
                        ).trim();
                        if (cmd.startsWith("/")) {
                            cmd = cmd.substring(1).trim();
                        }
                        if (!cmd.isBlank()) {
                            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
                        }
                    }
                    if (player.isOnline()) {
                        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.2f);
                        player.sendMessage(TextUtil.color(config.msg("deal-bought")
                                .replace("%name%", deal.displayName())
                                .replace("%price%", TextUtil.formatNumber(deal.price()))));
                    }
                }
                case NOT_ENOUGH_COIN -> {
                    if (player.isOnline()) {
                        player.sendMessage(TextUtil.color(config.msg("not-enough-coin")
                                .replace("%needed%", TextUtil.formatNumber(deal.price()))
                                .replace("%balance%", TextUtil.formatNumber(res.newBalance()))));
                    }
                }
                case PLAYER_LIMIT_REACHED -> {
                    if (player.isOnline()) {
                        player.sendMessage(TextUtil.color(config.msg("deal-limit-reached")));
                    }
                }
                case OUT_OF_STOCK -> {
                    if (player.isOnline()) {
                        player.sendMessage(TextUtil.color(config.msg("deal-out-of-stock")));
                    }
                }
                case DATABASE_ERROR -> {
                    if (player.isOnline()) {
                        player.sendMessage(TextUtil.color(config.msg("database-error")));
                    }
                }
            }
        })).exceptionally(ex -> {
            plugin.getLogger().log(Level.SEVERE, "[SoraCoin] Lỗi mua gói ưu đãi " + deal.id() + " cho " + playerName, ex);
            runSync(() -> {
                if (player.isOnline()) {
                    player.sendMessage(TextUtil.color(config.msg("database-error")));
                }
            });
            return null;
        });
    }

    // --- Admin Player Manager Click Handlers ---

    private void handleAdminPlayerListClick(Player admin, SoraCoinGuiHolder holder, int slot) {
        if (!checkPerm(admin, "soracoin.admin.manage")) return;
        int page = holder.page();
        if (slot == 49) {
            admin.closeInventory();
            return;
        }
        if (slot == 45 && page > 1) {
            guiManager.openAdminPlayerList(admin, page - 1);
            return;
        }
        if (slot == 53) {
            guiManager.openAdminPlayerList(admin, page + 1);
            return;
        }
        if (slot < 0 || slot >= 36) {
            return;
        }
        SoraCoinGuiHolder.TargetRef target = holder.targetAtSlot(slot);
        if (target != null) {
            guiManager.openAdminPlayerDetail(admin, target.uuid(), target.name());
        }
    }

    private void handleAdminPlayerDetailClick(Player admin, SoraCoinGuiHolder holder, int slot) {
        if (!checkPerm(admin, "soracoin.admin.manage")) return;
        if (slot == 49) {
            guiManager.openAdminPlayerList(admin, 1);
            return;
        }
        SoraCoinGuiHolder.TargetRef target = holder.targetRef();
        if (target == null) {
            return;
        }
        UUID targetUuid = target.uuid();
        String targetName = target.name();

        // Slot 11: Click active Personal Flash Offer -> open Confirm Grant GUI
        if (slot == 11) {
            offerService.getActiveOfferAsync(targetUuid).thenAccept(opt ->
                    runSync(() -> {
                        if (!admin.isOnline()) {
                            return;
                        }
                        if (opt.isEmpty()) {
                            admin.sendMessage(TextUtil.color(config.msg("offer-none-other").replace("%player%", targetName)));
                            return;
                        }
                        PersonalOffer o = opt.get();
                        SoraCoinGuiHolder.GrantContext grantCtx = new SoraCoinGuiHolder.GrantContext(
                                "offer", Long.toString(o.id()), targetUuid, targetName
                        );
                        guiManager.openAdminConfirmGrant(admin, grantCtx, o.title(), o.priceVnd(), o.coinAmount(), 1, targetName);
                    })
            ).exceptionally(ex -> {
                plugin.getLogger().log(Level.WARNING, "[SoraCoin] Lỗi tải ưu đãi riêng trong GUI Admin", ex);
                return null;
            });
            return;
        }

        // Slot 12: Drop a random Personal Flash Offer right now
        if (slot == 12) {
            FlashOfferTemplate tpl = packages.pickRandomFlashOffer();
            if (tpl == null) {
                admin.sendMessage(TextUtil.color(config.prefix() + "&cChưa cấu hình mẫu flash-offers trong packages.yml."));
                return;
            }
            offerService.dropOfferAsync(targetUuid, targetName, tpl).thenAccept(created ->
                    runSync(() -> {
                        if (!admin.isOnline()) {
                            return;
                        }
                        admin.sendMessage(TextUtil.color(config.msg("offer-admin-dropped")
                                .replace("%player%", targetName)
                                .replace("%title%", created.title())
                                .replace("%vnd%", TextUtil.formatNumber(created.priceVnd()))
                                .replace("%coin%", TextUtil.formatNumber(created.coinAmount()))));
                        guiManager.openAdminPlayerDetail(admin, targetUuid, targetName);
                    })
            ).exceptionally(ex -> {
                plugin.getLogger().log(Level.SEVERE, "[SoraCoin] Lỗi thả thính từ GUI Admin cho " + targetName, ex);
                runSync(() -> {
                    if (admin.isOnline()) {
                        admin.sendMessage(TextUtil.color(config.msg("database-error")));
                    }
                });
                return null;
            });
            return;
        }

        // Slots 19..25: Quick-grant configured Top-Up Packages (mapped immutably per slot)
        if (slot >= 19 && slot <= 25) {
            String packageId = holder.packageAtSlot(slot);
            if (packageId != null) {
                TopUpPackage pkg = packages.getTopUpById(packageId);
                if (pkg == null) {
                    admin.sendMessage(TextUtil.color(config.msg("pack-not-found").replace("%pack%", packageId)));
                    return;
                }
                SoraCoinGuiHolder.GrantContext grantCtx = new SoraCoinGuiHolder.GrantContext(
                        "pack", pkg.id(), targetUuid, targetName
                );
                guiManager.openAdminConfirmGrant(
                        admin, grantCtx, TextUtil.stripColor(pkg.displayName()),
                        pkg.priceVnd(), pkg.totalCoins(), pkg.totalDays(), targetName
                );
            }
        }
    }

    private void handleAdminConfirmGrantClick(Player admin, SoraCoinGuiHolder holder, int slot) {
        if (!checkPerm(admin, "soracoin.admin.manage")) return;
        SoraCoinGuiHolder.GrantContext ctx = holder.grantContext();
        if (ctx == null) {
            return;
        }
        String kind = ctx.type();
        String idStr = ctx.itemId();
        UUID targetUuid = ctx.targetUuid();
        String targetName = ctx.targetName();

        if (slot == 15) {
            guiManager.openAdminPlayerDetail(admin, targetUuid, targetName);
            return;
        }
        if (slot != 11) {
            return;
        }
        if (!holder.tryConsume()) {
            return;
        }

        admin.closeInventory();
        if ("offer".equals(kind)) {
            long offerId;
            try {
                offerId = Long.parseLong(idStr);
            } catch (NumberFormatException ex) {
                return;
            }
            offerService.grantPersonalOfferAsync(offerId, targetUuid, targetName, admin.getName())
                    .thenAccept(outcome -> runSync(() -> {
                        if (!admin.isOnline()) {
                            return;
                        }
                        if (!outcome.success()) {
                            admin.sendMessage(TextUtil.color(config.msg(outcome.errorKey() != null ? outcome.errorKey() : "database-error")));
                            return;
                        }
                        admin.sendMessage(TextUtil.color(config.msg("pack-grant-admin-ok")
                                .replace("%player%", targetName)
                                .replace("%pack%", outcome.packageName())
                                .replace("%coin%", TextUtil.formatNumber(outcome.totalCoins()))));
                    }))
                    .exceptionally(ex -> {
                        plugin.getLogger().log(Level.SEVERE, "[SoraCoin] Lỗi cấp ưu đãi riêng từ GUI Admin", ex);
                        runSync(() -> {
                            if (admin.isOnline()) {
                                admin.sendMessage(TextUtil.color(config.msg("database-error")));
                            }
                        });
                        return null;
                    });
        } else if ("pack".equals(kind)) {
            TopUpPackage pkg = packages.getTopUpById(idStr);
            if (pkg == null) {
                admin.sendMessage(TextUtil.color(config.msg("pack-not-found").replace("%pack%", idStr)));
                return;
            }
            offerService.grantTopUpPackageAsync(targetUuid, targetName, pkg, admin.getName())
                    .thenAccept(outcome -> runSync(() -> {
                        if (!admin.isOnline()) {
                            return;
                        }
                        if (!outcome.success()) {
                            admin.sendMessage(TextUtil.color(config.msg(outcome.errorKey() != null ? outcome.errorKey() : "database-error")));
                            return;
                        }
                        admin.sendMessage(TextUtil.color(config.msg("pack-grant-admin-ok")
                                .replace("%player%", targetName)
                                .replace("%pack%", outcome.packageName())
                                .replace("%coin%", TextUtil.formatNumber(outcome.totalCoins()))));
                    }))
                    .exceptionally(ex -> {
                        plugin.getLogger().log(Level.SEVERE, "[SoraCoin] Lỗi cấp gói nạp từ GUI Admin", ex);
                        runSync(() -> {
                            if (admin.isOnline()) {
                                admin.sendMessage(TextUtil.color(config.msg("database-error")));
                            }
                        });
                        return null;
                    });
        }
    }

    private boolean checkPerm(Player player, String perm) {
        if (!player.hasPermission(perm)) {
            player.closeInventory();
            player.sendMessage(TextUtil.color(config.msg("no-permission")));
            return false;
        }
        return true;
    }

    private void runSync(Runnable task) {
        if (!plugin.isEnabled()) {
            return;
        }
        try {
            Bukkit.getScheduler().runTask(plugin, task);
        } catch (IllegalPluginAccessException ignored) {
        }
    }

    private void runSyncLater(Runnable task, long delayTicks) {
        if (!plugin.isEnabled()) {
            return;
        }
        try {
            Bukkit.getScheduler().runTaskLater(plugin, task, delayTicks);
        } catch (IllegalPluginAccessException ignored) {
        }
    }
}
