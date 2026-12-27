package vn.soramc.soracoin.config;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import vn.soramc.soracoin.SoraCoinPlugin;

import java.io.File;
import java.time.ZoneId;
import java.util.List;

public final class ConfigManager {
    private final SoraCoinPlugin plugin;
    private volatile FileConfiguration messages;
    private volatile ZoneId zoneId;

    public ConfigManager(SoraCoinPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        plugin.saveDefaultConfig();
        plugin.reloadConfig();

        File msgFile = new File(plugin.getDataFolder(), "messages.yml");
        if (!msgFile.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        this.messages = YamlConfiguration.loadConfiguration(msgFile);

        String tz = plugin.getConfig().getString("general.timezone", "Asia/Ho_Chi_Minh");
        try {
            this.zoneId = ZoneId.of(tz);
        } catch (Exception ex) {
            plugin.getLogger().warning("Invalid timezone '" + tz + "', falling back to Asia/Ho_Chi_Minh.");
            this.zoneId = ZoneId.of("Asia/Ho_Chi_Minh");
        }
    }

    public FileConfiguration config() {
        return plugin.getConfig();
    }

    public ZoneId zoneId() {
        return zoneId;
    }

    public String prefix() {
        return messages.getString("prefix", "&6&l[SoraCoin] &r");
    }

    public String msg(String key) {
        return prefix() + messages.getString(key, "&cMissing message: " + key);
    }

    public String rawMsg(String key) {
        return messages.getString(key, "");
    }

    public String currencyName() {
        return config().getString("general.currency-name", "Sora Coin");
    }

    public String currencyShort() {
        return config().getString("general.currency-short", "SC");
    }

    public String defaultDepositReason() {
        return config().getString("general.default-deposit-reason", "Nạp ngày {date} ({time})");
    }

    public String defaultGiveReason() {
        return config().getString("general.default-give-reason", "Admin cộng ngày {date} ({time})");
    }

    public String defaultTakeReason() {
        return config().getString("general.default-take-reason", "Tiêu dùng ngày {date} ({time})");
    }

    public double payTaxRate() {
        double rate = config().getDouble("general.pay-tax-rate", 0.0);
        return Math.max(0.0, Math.min(rate, 0.5));
    }

    public long minPayAmount() {
        return Math.max(1L, config().getLong("general.min-pay-amount", 1L));
    }

    public long maxBalance() {
        return Math.max(1_000L, config().getLong("general.max-balance", 1_000_000_000L));
    }

    public String sqliteFileName() {
        return config().getString("storage.sqlite-file", "soracoin.db");
    }

    public int historyPageSize() {
        return Math.max(9, Math.min(36, config().getInt("storage.history-page-size", 36)));
    }

    public int leaderboardRefreshSeconds() {
        return Math.max(10, config().getInt("storage.leaderboard-refresh-seconds", 60));
    }

    public boolean broadcastOnPackageGrant() {
        return config().getBoolean("package-grant.broadcast-on-grant", true);
    }

    public List<String> onPackageGrantCommands() {
        return config().getStringList("package-grant.on-package-grant-commands");
    }

    public boolean flashOffersEnabled() {
        return config().getBoolean("flash-offers.enabled", true);
    }

    public int flashOfferCheckIntervalMinutes() {
        return Math.max(5, config().getInt("flash-offers.check-interval-minutes", 30));
    }

    public double flashOfferDropChancePercent() {
        double v = config().getDouble("flash-offers.drop-chance-percent", 25.0);
        return Math.max(0.0, Math.min(100.0, v));
    }

    public int flashOfferMinDurationHours() {
        return Math.max(1, Math.min(24 * 365, config().getInt("flash-offers.min-duration-hours", 12)));
    }

    public int flashOfferMaxDurationHours() {
        int min = flashOfferMinDurationHours();
        return Math.max(min, Math.min(24 * 365, config().getInt("flash-offers.max-duration-hours", 24)));
    }

    public int flashOfferCooldownHours() {
        return Math.max(1, Math.min(24 * 365, config().getInt("flash-offers.cooldown-hours", 48)));
    }

    public long externalGuiDelayTicks() {
        return Math.max(1L, config().getLong("gui.external-gui-delay-ticks", 3L));
    }

    public String guiTitle(String key, String fallback) {
        return config().getString("gui." + key, fallback);
    }

    public boolean webhookEnabled() {
        return config().getBoolean("discord-webhook.enabled", false)
                && !webhookUrl().isBlank();
    }

    public String webhookUrl() {
        return config().getString("discord-webhook.url", "").trim();
    }

    public boolean webhookLogAdminBalance() {
        return config().getBoolean("discord-webhook.log-admin-balance-changes", true);
    }

    public long largeTransactionThreshold() {
        return Math.max(1L, config().getLong("discord-webhook.large-transaction-alert-threshold", 1000L));
    }
}
