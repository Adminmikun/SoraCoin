package vn.soramc.soracoin.gui;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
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
import vn.soramc.soracoin.command.CoinCommand;
import vn.soramc.soracoin.config.ConfigManager;
import vn.soramc.soracoin.config.PackageManager;
import vn.soramc.soracoin.model.PromoDealPackage;
import vn.soramc.soracoin.model.TopUpPackage;
import vn.soramc.soracoin.service.CoinService;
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
    private final GuiManager guiManager;
    private final CoinCommand coinCommand;

    private final Map<UUID, Long> pendingCodeInput = new ConcurrentHashMap<>();
    private final Map<UUID, Long> clickCooldown = new ConcurrentHashMap<>();

    public GuiListener(
            SoraCoinPlugin plugin,
            ConfigManager config,
            PackageManager packages,
            CoinService coinService,
            GuiManager guiManager,
            CoinCommand coinCommand
    ) {
        this.plugin = plugin;
        this.config = config;
        this.packages = packages;
        this.coinService = coinService;
        this.guiManager = guiManager;
        this.coinCommand = coinCommand;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        coinService.loadAccountAsync(p.getUniqueId(), p.getName())
                .exceptionally(ex -> {
                    plugin.getLogger().log(Level.WARNING, "[SoraCoin] Lỗi tải tài khoản khi đăng nhập cho " + p.getName(), ex);
                    return null;
                });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        pendingCodeInput.remove(uuid);
        clickCooldown.remove(uuid);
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
        Long last = clickCooldown.put(player.getUniqueId(), now);
        if (last != null && now - last < 350L) {
            return;
        }

        int slot = event.getRawSlot();
        switch (holder.viewType()) {
            case MAIN -> handleMainClick(player, slot);
            case DEPOSIT_HISTORY -> handleHistoryClick(player, true, holder.page(), slot);
            case SPEND_HISTORY -> handleHistoryClick(player, false, holder.page(), slot);
            case TOP_BALANCE -> handleTopClick(player, false, slot);
            case TOP_DEPOSIT -> handleTopClick(player, true, slot);
            case TOPUP_PACKAGES -> handleTopUpPackageClick(player, slot);
            case PROMO_DEALS -> handlePromoDealClick(player, slot);
            case CONFIRM_DEAL -> handleConfirmDealClick(player, holder.contextId(), slot);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChatCodeInput(AsyncChatEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        Long expiresAt = pendingCodeInput.get(uuid);
        if (expiresAt == null) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now > expiresAt) {
            pendingCodeInput.remove(uuid);
            return;
        }

        event.setCancelled(true);
        pendingCodeInput.remove(uuid);

        String typed = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            if (typed.equalsIgnoreCase("huy") || typed.equalsIgnoreCase("cancel")) {
                player.sendMessage(TextUtil.color(config.msg("code-chat-cancelled")));
                return;
            }
            if (!player.hasPermission("soracoin.code.redeem")) {
                player.sendMessage(TextUtil.color(config.msg("no-permission")));
                return;
            }
            coinCommand.handleRedeemCode(player, typed);
        });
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
            case 13 -> {
                if (!checkPerm(player, "soracoin.top")) return;
                guiManager.openLeaderboard(player, false);
            }
            case 14 -> {
                if (!checkPerm(player, "soracoin.packages")) return;
                guiManager.openTopUpPackages(player);
            }
            case 15 -> {
                if (!checkPerm(player, "soracoin.packages")) return;
                guiManager.openPromoDeals(player);
            }
            case 16 -> {
                if (!checkPerm(player, "soracoin.code.redeem")) return;
                player.closeInventory();
                int timeoutSec = config.chatInputTimeoutSeconds();
                long expireAt = System.currentTimeMillis() + timeoutSec * 1000L;
                pendingCodeInput.put(player.getUniqueId(), expireAt);
                player.sendMessage(TextUtil.color(config.msg("code-chat-prompt")));
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (pendingCodeInput.remove(player.getUniqueId(), expireAt) && player.isOnline()) {
                        player.sendMessage(TextUtil.color(config.msg("code-chat-timeout")));
                    }
                }, timeoutSec * 20L);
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
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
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

    private void handleConfirmDealClick(Player player, String dealId, int slot) {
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

        String playerName = player.getName();
        player.closeInventory();
        coinService.purchaseDealAsync(
                deal.id(), deal.displayName(), player.getUniqueId(), playerName,
                deal.price(), deal.maxPerPlayer(), deal.globalStock()
        ).thenAccept(res -> Bukkit.getScheduler().runTask(plugin, () -> {
            switch (res.outcome()) {
                case SUCCESS -> {
                    // Always grant rewards once SQLite has committed the payment (even if player disconnected mid-tick)
                    for (String rawCmd : deal.consoleCommands()) {
                        String cmd = rawCmd.replace("%player%", playerName).trim();
                        if (cmd.startsWith("/")) {
                            cmd = cmd.substring(1);
                        }
                        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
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
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    player.sendMessage(TextUtil.color(config.msg("database-error")));
                }
            });
            return null;
        });
    }

    private boolean checkPerm(Player player, String perm) {
        if (!player.hasPermission(perm)) {
            player.closeInventory();
            player.sendMessage(TextUtil.color(config.msg("no-permission")));
            return false;
        }
        return true;
    }
}
