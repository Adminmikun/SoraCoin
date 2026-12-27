package vn.soramc.soracoin.service;

import org.bukkit.Bukkit;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import vn.soramc.soracoin.SoraCoinPlugin;
import vn.soramc.soracoin.api.event.SoraCoinDepositEvent;
import vn.soramc.soracoin.config.ConfigManager;
import vn.soramc.soracoin.config.PackageManager;
import vn.soramc.soracoin.hook.DiscordWebhookLogger;
import vn.soramc.soracoin.model.DailySubscription;
import vn.soramc.soracoin.model.FlashOfferTemplate;
import vn.soramc.soracoin.model.PersonalOffer;
import vn.soramc.soracoin.model.TopUpPackage;
import vn.soramc.soracoin.storage.StorageProvider;
import vn.soramc.soracoin.util.TextUtil;
import vn.soramc.soracoin.util.TimeUtil;

import java.sql.SQLException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

public final class OfferAndPackageService {
    private static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final SoraCoinPlugin plugin;
    private final ConfigManager config;
    private final PackageManager packages;
    private final CoinService coinService;
    private final DiscordWebhookLogger webhook;

    public OfferAndPackageService(
            SoraCoinPlugin plugin,
            ConfigManager config,
            PackageManager packages,
            CoinService coinService,
            DiscordWebhookLogger webhook
    ) {
        this.plugin = plugin;
        this.config = config;
        this.packages = packages;
        this.coinService = coinService;
        this.webhook = webhook;
    }

    public String todayYmd() {
        return Instant.ofEpochMilli(System.currentTimeMillis()).atZone(config.zoneId()).format(YMD);
    }

    public CompletableFuture<Optional<PersonalOffer>> getActiveOfferAsync(UUID playerUuid) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return coinService.storage().getActivePersonalOffer(playerUuid, System.currentTimeMillis());
            } catch (SQLException ex) {
                plugin.getLogger().log(Level.WARNING, "Failed to load active personal offer for " + playerUuid, ex);
                return Optional.empty();
            }
        }, coinService.executor());
    }

    public CompletableFuture<List<DailySubscription>> getActiveSubscriptionsAsync(UUID playerUuid) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return coinService.storage().getActiveSubscriptions(playerUuid);
            } catch (SQLException ex) {
                plugin.getLogger().log(Level.WARNING, "Failed to load active subscriptions for " + playerUuid, ex);
                return List.of();
            }
        }, coinService.executor());
    }

    /**
     * Drops a Personal Flash Offer (12h-24h random duration) for a specific player and notifies them in chat.
     */
    public CompletableFuture<PersonalOffer> dropOfferAsync(UUID playerUuid, String playerName, FlashOfferTemplate template) {
        long now = System.currentTimeMillis();
        int minH = config.flashOfferMinDurationHours();
        int maxH = config.flashOfferMaxDurationHours();
        int durationHours = (minH >= maxH)
                ? minH
                : ThreadLocalRandom.current().nextInt(minH, maxH + 1);
        long expiresAt = now + durationHours * 3_600_000L;

        return CompletableFuture.supplyAsync(() -> {
            try {
                return coinService.storage().createPersonalOffer(
                        playerUuid, playerName, template.id(), TextUtil.stripColor(template.displayName()),
                        template.priceVnd(), template.coinAmount(), now, expiresAt
                );
            } catch (SQLException ex) {
                throw new RuntimeException("Failed to create personal offer", ex);
            }
        }, coinService.executor()).whenComplete((offer, ex) -> {
            if (ex != null || offer == null) {
                return;
            }
            runSync(() -> {
                Player online = Bukkit.getPlayer(playerUuid);
                if (online != null && online.isOnline()) {
                    notifyPlayerNewOffer(online, offer);
                }
            });
        });
    }

    /**
     * Periodic scheduler: rolls a random chance to drop a Personal Flash Offer ("Thính FF")
     * for eligible online players who don't have an active offer and are past cooldown.
     */
    public void tickAutoDropOffers() {
        if (!config.flashOffersEnabled()) {
            return;
        }
        if (packages.flashOffers().isEmpty()) {
            return;
        }
        double chance = config.flashOfferDropChancePercent();
        if (chance <= 0.0) {
            return;
        }
        long cooldownMillis = config.flashOfferCooldownHours() * 3_600_000L;
        record PlayerSnap(UUID uuid, String name) {}
        List<PlayerSnap> onlineSnapshot = Bukkit.getOnlinePlayers().stream()
                .map(p -> new PlayerSnap(p.getUniqueId(), p.getName()))
                .toList();
        if (onlineSnapshot.isEmpty()) {
            return;
        }

        coinService.executor().execute(() -> {
            long now = System.currentTimeMillis();
            for (PlayerSnap p : onlineSnapshot) {
                if (ThreadLocalRandom.current().nextDouble(100.0) >= chance) {
                    continue;
                }
                try {
                    if (coinService.storage().getActivePersonalOffer(p.uuid(), now).isPresent()) {
                        continue;
                    }
                    Long lastAt = coinService.storage().getLastPersonalOfferTime(p.uuid());
                    if (lastAt != null && (now - lastAt) < cooldownMillis) {
                        continue;
                    }
                    FlashOfferTemplate tpl = packages.pickRandomFlashOffer();
                    if (tpl == null) {
                        continue;
                    }
                    int minH = config.flashOfferMinDurationHours();
                    int maxH = config.flashOfferMaxDurationHours();
                    int hours = (minH >= maxH) ? minH : ThreadLocalRandom.current().nextInt(minH, maxH + 1);
                    PersonalOffer created = coinService.storage().createPersonalOffer(
                            p.uuid(), p.name(), tpl.id(), TextUtil.stripColor(tpl.displayName()),
                            tpl.priceVnd(), tpl.coinAmount(), now, now + hours * 3_600_000L
                    );
                    runSync(() -> {
                        Player online = Bukkit.getPlayer(p.uuid());
                        if (online != null && online.isOnline()) {
                            notifyPlayerNewOffer(online, created);
                        }
                    });
                } catch (SQLException ex) {
                    plugin.getLogger().log(Level.WARNING, "[SoraCoin] Lỗi thả thính ưu đãi cho " + p.name(), ex);
                }
            }
        });
    }

    /**
     * Grants a Personal Flash Offer (from /coin manage GUI or /coin givepack <player> offer)
     * and triggers SoraNap notification / hook commands.
     */
    public CompletableFuture<PackageGrantOutcome> grantPersonalOfferAsync(
            long offerId,
            UUID playerUuid,
            String playerName,
            String adminName
    ) {
        long now = System.currentTimeMillis();
        return CompletableFuture.supplyAsync(() -> {
            try {
                Optional<PersonalOffer> opt = coinService.storage().getPersonalOfferById(offerId);
                if (opt.isEmpty() || !opt.get().playerUuid().equals(playerUuid)) {
                    return new PackageGrantOutcome(false, "offer-not-found", "", 0L, 0L, 0L, 0L, 1);
                }
                PersonalOffer offer = opt.get();
                String reason = TimeUtil.expandTimePlaceholders(
                        "Ưu đãi riêng: " + offer.title() + " ({date})", now, config.zoneId()
                );
                StorageProvider.OfferGrantResult res = coinService.storage().claimPersonalOfferAtomic(
                        offerId, playerUuid, playerName, adminName, reason, config.maxBalance(), now
                );
                if (!res.success()) {
                    return new PackageGrantOutcome(false, res.errorKey(), offer.title(), offer.priceVnd(), 0L, 0L, res.newBalance(), 1);
                }
                coinService.storage().findAccountByUuid(playerUuid).ifPresent(coinService::putCacheIfPresent);
                return new PackageGrantOutcome(true, null, offer.title(), offer.priceVnd(), offer.coinAmount(), offer.coinAmount(), res.newBalance(), 1);
            } catch (SQLException ex) {
                plugin.getLogger().log(Level.SEVERE, "Failed to grant personal offer #" + offerId, ex);
                return new PackageGrantOutcome(false, "database-error", "", 0L, 0L, 0L, 0L, 1);
            }
        }, coinService.executor()).whenComplete((outcome, ex) -> {
            if (ex == null && outcome != null && outcome.success()) {
                postGrantEffects(playerUuid, playerName, "offer_" + offerId, outcome, adminName, "PERSONAL_OFFER");
            }
        });
    }

    /**
     * Grants a configured Top-Up Package (instant pack or multi-day login card like Thẻ Tuần / Thẻ Premium)
     * and triggers SoraNap notification / hook commands.
     */
    public CompletableFuture<PackageGrantOutcome> grantTopUpPackageAsync(
            UUID playerUuid,
            String playerName,
            TopUpPackage pkg,
            String adminName
    ) {
        long now = System.currentTimeMillis();
        String cleanName = TextUtil.stripColor(pkg.displayName());
        if (!pkg.isDailyCard()) {
            long coins = pkg.instantCoins();
            String reason = TimeUtil.expandTimePlaceholders(
                    "Gói nạp: " + cleanName + " ({date})", now, config.zoneId()
            );
            return coinService.giveAsync(playerUuid, playerName, coins, true, adminName, reason)
                    .thenApply(res -> new PackageGrantOutcome(
                            res.success(), res.errorKey(), cleanName, pkg.priceVnd(),
                            coins, coins, res.newBalance(), 1
                    ))
                    .whenComplete((outcome, ex) -> {
                        if (ex == null && outcome != null && outcome.success()) {
                            postGrantEffects(playerUuid, playerName, pkg.id(), outcome, adminName, "PACKAGE");
                        }
                    });
        }

        String today = todayYmd();
        String reasonDay1 = cleanName + " (Ngày 1/" + pkg.totalDays() + ")";
        return CompletableFuture.supplyAsync(() -> {
            try {
                StorageProvider.SubscriptionGrantResult res = coinService.storage().createSubscriptionAndClaimDay1Atomic(
                        playerUuid, playerName, pkg.id(), cleanName, pkg.priceVnd(),
                        pkg.dailyCoins(), today, adminName, reasonDay1, config.maxBalance(), now
                );
                if (!res.success()) {
                    return new PackageGrantOutcome(false, res.errorKey(), cleanName, pkg.priceVnd(), 0L, pkg.totalCoins(), res.newBalance(), pkg.totalDays());
                }
                coinService.storage().findAccountByUuid(playerUuid).ifPresent(coinService::putCacheIfPresent);
                return new PackageGrantOutcome(true, null, cleanName, pkg.priceVnd(), res.day1Coins(), pkg.totalCoins(), res.newBalance(), pkg.totalDays());
            } catch (SQLException ex) {
                plugin.getLogger().log(Level.SEVERE, "Failed to grant daily card " + pkg.id() + " to " + playerName, ex);
                return new PackageGrantOutcome(false, "database-error", cleanName, pkg.priceVnd(), 0L, pkg.totalCoins(), 0L, pkg.totalDays());
            }
        }, coinService.executor()).whenComplete((outcome, ex) -> {
            if (ex == null && outcome != null && outcome.success()) {
                postGrantEffects(playerUuid, playerName, pkg.id(), outcome, adminName, "PACKAGE");
            }
        });
    }

    /**
     * Automatically claims all due daily login cards (Thẻ Tuần / Thẻ Premium) for a player on join or GUI click.
     */
    public CompletableFuture<List<StorageProvider.DailyClaimResult>> claimDueDailyCardsAsync(UUID playerUuid, String playerName) {
        long now = System.currentTimeMillis();
        String today = todayYmd();
        return CompletableFuture.supplyAsync(() -> {
            try {
                List<StorageProvider.DailyClaimResult> claimed = coinService.storage()
                        .claimDueSubscriptionsAtomic(playerUuid, playerName, today, config.maxBalance(), now);
                if (!claimed.isEmpty()) {
                    coinService.storage().findAccountByUuid(playerUuid).ifPresent(coinService::putCacheIfPresent);
                }
                return claimed;
            } catch (SQLException ex) {
                plugin.getLogger().log(Level.WARNING, "Failed to claim due daily cards for " + playerName, ex);
                return List.of();
            }
        }, coinService.executor());
    }

    private void postGrantEffects(
            UUID playerUuid,
            String playerName,
            String packId,
            PackageGrantOutcome outcome,
            String adminName,
            String source
    ) {
        runSync(() -> {
            // 1. Fire official SoraCoinDepositEvent after DB commit so SoraNap (and other plugins) handle it natively
            SoraCoinDepositEvent depositEvent = new SoraCoinDepositEvent(
                    playerUuid,
                    playerName,
                    outcome.totalCoins(),
                    outcome.instantCoins(),
                    outcome.priceVnd(),
                    packId,
                    outcome.packageName(),
                    adminName,
                    source,
                    true,
                    false
            );
            Bukkit.getPluginManager().callEvent(depositEvent);
            boolean externalHandled = depositEvent.isHandledByExternalBroadcast();

            // 2. Trigger configured external console commands (skip legacy "nap admin trigger" if SoraNap already handled the event)
            String safePlayer = sanitizePlayerToken(playerName);
            String safePackId = sanitizeArgToken(packId);
            String safePackName = sanitizeControlChars(outcome.packageName());
            for (String rawCmd : config.onPackageGrantCommands()) {
                if (rawCmd == null || rawCmd.isBlank()) {
                    continue;
                }
                if (rawCmd.contains("%player%") && safePlayer == null) {
                    plugin.getLogger().warning("[SoraCoin] Skipped console grant command due to unsafe player name: " + playerName);
                    continue;
                }
                String cmd = sanitizeControlChars(rawCmd
                        .replace("%player%", safePlayer == null ? "" : safePlayer)
                        .replace("%price_vnd%", Long.toString(outcome.priceVnd()))
                        .replace("%vnd%", Long.toString(outcome.priceVnd()))
                        .replace("%coins%", Long.toString(outcome.totalCoins()))
                        .replace("%coin%", Long.toString(outcome.totalCoins()))
                        .replace("%instant_coin%", Long.toString(outcome.instantCoins()))
                        .replace("%pack_id%", safePackId)
                        .replace("%package_name%", safePackName)
                        .replace("%pack_name%", safePackName))
                        .trim();
                if (cmd.startsWith("/")) {
                    cmd = cmd.substring(1).trim();
                }
                if (externalHandled && isLegacySoraNapTriggerCommand(cmd)) {
                    continue;
                }
                if (!cmd.isBlank()) {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
                }
            }

            // 3. Server-wide broadcast (skipped if SoraNap already broadcast via SoraCoinDepositEvent to avoid duplicates)
            if (!externalHandled && config.broadcastOnPackageGrant()) {
                String bc = config.msg("pack-grant-broadcast")
                        .replace("%player%", playerName)
                        .replace("%pack%", outcome.packageName())
                        .replace("%coin%", TextUtil.formatNumber(outcome.totalCoins()))
                        .replace("%vnd%", TextUtil.formatNumber(outcome.priceVnd()));
                Bukkit.broadcast(TextUtil.color(bc));
            }

            // 3. Notify player directly
            Player online = Bukkit.getPlayer(playerUuid);
            if (online != null && online.isOnline()) {
                online.playSound(online.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
                if (outcome.totalDays() > 1) {
                    online.sendMessage(TextUtil.color(config.msg("pack-grant-daily-target")
                            .replace("%pack%", outcome.packageName())
                            .replace("%day1%", TextUtil.formatNumber(outcome.instantCoins()))
                            .replace("%total%", TextUtil.formatNumber(outcome.totalCoins()))
                            .replace("%days%", String.valueOf(outcome.totalDays()))));
                } else {
                    online.sendMessage(TextUtil.color(config.msg("pack-grant-instant-target")
                            .replace("%pack%", outcome.packageName())
                            .replace("%coin%", TextUtil.formatNumber(outcome.instantCoins()))));
                }
            }
        });

        webhook.send(
                "Cấp Gói Nạp Thành Công",
                "**Admin:** " + adminName
                        + "\n**Người chơi:** " + playerName
                        + "\n**Gói:** " + outcome.packageName()
                        + "\n**Giá:** " + TextUtil.formatNumber(outcome.priceVnd()) + "đ"
                        + "\n**Tổng Coin:** +" + TextUtil.formatNumber(outcome.totalCoins()) + " SC"
                        + (outcome.totalDays() > 1 ? " (Ngày 1: +" + outcome.instantCoins() + " SC, chia " + outcome.totalDays() + " ngày)" : ""),
                0xF1C40F
        );
    }

    private void notifyPlayerNewOffer(Player player, PersonalOffer offer) {
        String remaining = formatRemaining(offer.remainingMillis(System.currentTimeMillis()));
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.25f);
        player.sendMessage(TextUtil.color(config.rawMsg("offer-drop-header")));
        player.sendMessage(TextUtil.color(config.rawMsg("offer-drop-body")
                .replace("%title%", offer.title())
                .replace("%vnd%", TextUtil.formatNumber(offer.priceVnd()))
                .replace("%coin%", TextUtil.formatNumber(offer.coinAmount()))
                .replace("%time%", remaining)));
        player.sendMessage(TextUtil.color(config.rawMsg("offer-drop-footer")));
    }

    public static String formatRemaining(long millis) {
        if (millis <= 0) {
            return "Đã hết hạn";
        }
        long totalMinutes = (millis + 59_999L) / 60_000L;
        long hours = totalMinutes / 60L;
        long mins = totalMinutes % 60L;
        if (hours > 0 && mins > 0) {
            return hours + " giờ " + mins + " phút";
        }
        if (hours > 0) {
            return hours + " giờ";
        }
        return mins + " phút";
    }

    private static boolean isLegacySoraNapTriggerCommand(String cmd) {
        if (cmd == null || cmd.isBlank()) {
            return false;
        }
        String lower = cmd.trim().toLowerCase(java.util.Locale.ROOT);
        int colonIdx = lower.indexOf(':');
        if (colonIdx >= 0 && colonIdx < lower.indexOf(' ')) {
            lower = lower.substring(colonIdx + 1);
        }
        return lower.startsWith("nap admin trigger ")
                || lower.startsWith("nap admin notify ")
                || lower.startsWith("soranap admin trigger ")
                || lower.startsWith("soranap admin notify ");
    }

    public static String sanitizePlayerToken(String name) {
        if (name == null) {
            return null;
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty() || trimmed.length() > 32) {
            return null;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_'
                    || (i == 0 && (c == '.' || c == '*'))
                    || (i > 0 && c == '-');
            if (!ok) {
                return null;
            }
        }
        // Reject single-char prefix-only names like "." or "*"
        if (trimmed.length() == 1 && (trimmed.charAt(0) == '.' || trimmed.charAt(0) == '*')) {
            return null;
        }
        return trimmed;
    }

    public static String sanitizeArgToken(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replaceAll("[^a-zA-Z0-9_.-]", "");
    }

    public static String sanitizeControlChars(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replaceAll("[\r\n\u0000]", " ");
    }

    public record PackageGrantOutcome(
            boolean success,
            String errorKey,
            String packageName,
            long priceVnd,
            long instantCoins,
            long totalCoins,
            long newBalance,
            int totalDays
    ) {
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
}
