package vn.soramc.soracoin;

import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import vn.soramc.soracoin.api.SoraCoinAPI;
import vn.soramc.soracoin.command.CoinCommand;
import vn.soramc.soracoin.command.CommandVisibilityListener;
import vn.soramc.soracoin.config.ConfigManager;
import vn.soramc.soracoin.config.PackageManager;
import vn.soramc.soracoin.gui.GuiListener;
import vn.soramc.soracoin.gui.GuiManager;
import vn.soramc.soracoin.hook.DiscordWebhookLogger;
import vn.soramc.soracoin.hook.PlayerPointsMigrator;
import vn.soramc.soracoin.hook.SoraCoinPlaceholderExpansion;
import vn.soramc.soracoin.service.CodeService;
import vn.soramc.soracoin.service.CoinService;
import vn.soramc.soracoin.service.RateLimitService;
import vn.soramc.soracoin.storage.SqliteStorageProvider;
import vn.soramc.soracoin.storage.StorageProvider;

import java.io.File;
import java.io.IOException;
import java.sql.SQLException;

public final class SoraCoinPlugin extends JavaPlugin {
    private static SoraCoinPlugin instance;

    private ConfigManager configManager;
    private PackageManager packageManager;
    private StorageProvider storageProvider;
    private DiscordWebhookLogger webhookLogger;
    private CoinService coinService;
    private CodeService codeService;
    private RateLimitService rateLimitService;
    private SoraCoinAPI api;
    private BukkitTask maintenanceTask;
    private SoraCoinPlaceholderExpansion placeholderExpansion;

    public static SoraCoinPlugin getInstance() {
        return instance;
    }

    public SoraCoinAPI getAPI() {
        return api;
    }

    @Override
    public void onEnable() {
        instance = this;

        this.configManager = new ConfigManager(this);
        this.packageManager = new PackageManager(this, configManager);

        File dbFile = resolveSafeDatabaseFile(configManager.sqliteFileName());
        this.storageProvider = new SqliteStorageProvider(dbFile);
        try {
            this.storageProvider.init();
        } catch (SQLException ex) {
            getLogger().severe("Failed to initialize SoraCoin SQLite database: " + ex.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        this.webhookLogger = new DiscordWebhookLogger(this, configManager);
        this.rateLimitService = new RateLimitService();
        this.coinService = new CoinService(this, configManager, storageProvider, webhookLogger);
        this.codeService = new CodeService(this, configManager, coinService, rateLimitService, webhookLogger);
        this.api = new SoraCoinAPI(coinService);

        GuiManager guiManager = new GuiManager(this, configManager, packageManager, coinService);
        PlayerPointsMigrator migrator = new PlayerPointsMigrator(this, configManager, coinService);
        CoinCommand coinCommand = new CoinCommand(
                this, configManager, packageManager, coinService, codeService, guiManager, migrator
        );

        PluginCommand cmd = getCommand("coin");
        if (cmd != null) {
            cmd.setExecutor(coinCommand);
            cmd.setTabCompleter(coinCommand);
        }

        getServer().getPluginManager().registerEvents(new CommandVisibilityListener(), this);
        getServer().getPluginManager().registerEvents(
                new GuiListener(this, configManager, packageManager, coinService, guiManager, coinCommand),
                this
        );

        for (Player p : Bukkit.getOnlinePlayers()) {
            coinService.loadAccountAsync(p.getUniqueId(), p.getName());
        }

        long refreshTicks = configManager.leaderboardRefreshSeconds() * 20L;
        this.maintenanceTask = Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> {
            coinService.refreshLeaderboardsAsync();
            rateLimitService.pruneExpired(System.currentTimeMillis(), configManager.failedCodeWindowMinutes());
        }, 20L, refreshTicks);

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            this.placeholderExpansion = new SoraCoinPlaceholderExpansion(this, coinService);
            this.placeholderExpansion.register();
            getLogger().info("Hooked into PlaceholderAPI (%soracoin_*%).");
        }

        getLogger().info("SoraCoin v" + getPluginMeta().getVersion() + " enabled (Timezone: " + configManager.zoneId() + ").");
    }

    @Override
    public void onDisable() {
        if (maintenanceTask != null) {
            maintenanceTask.cancel();
            maintenanceTask = null;
        }
        if (placeholderExpansion != null) {
            placeholderExpansion.unregister();
            placeholderExpansion = null;
        }
        if (coinService != null) {
            coinService.shutdown();
        }
        if (storageProvider != null) {
            storageProvider.close();
        }
        if (webhookLogger != null) {
            webhookLogger.close();
            webhookLogger = null;
        }
        instance = null;
    }

    private File resolveSafeDatabaseFile(String configuredName) {
        File dataFolder = getDataFolder();
        if (configuredName == null || configuredName.isBlank()) {
            return new File(dataFolder, "soracoin.db");
        }
        File candidate = new File(dataFolder, configuredName.trim());
        try {
            String baseCanonical = dataFolder.getCanonicalPath();
            String targetCanonical = candidate.getCanonicalPath();
            if (!targetCanonical.startsWith(baseCanonical + File.separator)) {
                getLogger().warning("Rejected invalid/out-of-folder sqlite-file '" + configuredName + "', falling back to soracoin.db.");
                return new File(dataFolder, "soracoin.db");
            }
        } catch (IOException ex) {
            return new File(dataFolder, "soracoin.db");
        }
        return candidate;
    }
}
