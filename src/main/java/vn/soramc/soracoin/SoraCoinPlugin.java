package vn.soramc.soracoin;

import org.black_ixx.playerpoints.PlayerPoints;
import org.black_ixx.playerpoints.PlayerPointsAPI;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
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
import vn.soramc.soracoin.hook.PlayerPointsPlaceholderCompat;
import vn.soramc.soracoin.hook.SoraCoinPlaceholderExpansion;
import vn.soramc.soracoin.service.CoinService;
import vn.soramc.soracoin.service.OfferAndPackageService;
import vn.soramc.soracoin.storage.SqliteStorageProvider;
import vn.soramc.soracoin.storage.StorageProvider;

import java.io.File;
import java.io.IOException;
import java.sql.SQLException;

public final class SoraCoinPlugin extends PlayerPoints {
    private static SoraCoinPlugin instance;

    private ConfigManager configManager;
    private PackageManager packageManager;
    private StorageProvider storageProvider;
    private DiscordWebhookLogger webhookLogger;
    private CoinService coinService;
    private OfferAndPackageService offerService;
    private SoraCoinAPI soraCoinApi;
    private BukkitTask maintenanceTask;
    private BukkitTask flashOfferTask;
    private SoraCoinPlaceholderExpansion placeholderExpansion;
    private PlayerPointsPlaceholderCompat playerPointsPlaceholderCompat;

    public static SoraCoinPlugin getInstance() {
        return instance;
    }

    public SoraCoinAPI getSoraCoinAPI() {
        return soraCoinApi;
    }

    @Override
    public void onEnable() {
        instance = this;
        PlayerPoints.setInstance(this);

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
        this.coinService = new CoinService(this, configManager, storageProvider, webhookLogger);
        this.offerService = new OfferAndPackageService(this, configManager, packageManager, coinService, webhookLogger);
        this.soraCoinApi = new SoraCoinAPI(coinService);
        setApi(new PlayerPointsAPI(this, coinService));

        GuiManager guiManager = new GuiManager(this, configManager, packageManager, coinService, offerService);
        PlayerPointsMigrator migrator = new PlayerPointsMigrator(this, configManager, coinService);
        CoinCommand coinCommand = new CoinCommand(
                this, configManager, packageManager, coinService, offerService, guiManager, migrator
        );

        PluginCommand cmd = getCommand("coin");
        if (cmd != null) {
            cmd.setExecutor(coinCommand);
            cmd.setTabCompleter(coinCommand);
        }

        getServer().getPluginManager().registerEvents(new CommandVisibilityListener(), this);
        getServer().getPluginManager().registerEvents(
                new GuiListener(this, configManager, packageManager, coinService, offerService, guiManager),
                this
        );

        for (Player p : Bukkit.getOnlinePlayers()) {
            coinService.loadAccountAsync(p.getUniqueId(), p.getName());
        }

        rescheduleTasks();

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            this.placeholderExpansion = new SoraCoinPlaceholderExpansion(this, coinService);
            this.placeholderExpansion.register();
            this.playerPointsPlaceholderCompat = new PlayerPointsPlaceholderCompat(this, coinService);
            this.playerPointsPlaceholderCompat.register();
            getLogger().info("Hooked into PlaceholderAPI (%soracoin_*% & %playerpoints_*% compat).");
        }

        getLogger().info("SoraCoin v" + getPluginMeta().getVersion() + " enabled (Timezone: " + configManager.zoneId() + ").");
    }

    public void rescheduleTasks() {
        if (maintenanceTask != null) {
            maintenanceTask.cancel();
            maintenanceTask = null;
        }
        if (flashOfferTask != null) {
            flashOfferTask.cancel();
            flashOfferTask = null;
        }
        long refreshTicks = Math.max(200L, configManager.leaderboardRefreshSeconds() * 20L);
        this.maintenanceTask = Bukkit.getScheduler().runTaskTimerAsynchronously(this,
                coinService::refreshLeaderboardsAsync, 20L, refreshTicks);

        long offerTicks = Math.max(1200L, configManager.flashOfferCheckIntervalMinutes() * 60L * 20L);
        this.flashOfferTask = Bukkit.getScheduler().runTaskTimer(this,
                offerService::tickAutoDropOffers, offerTicks, offerTicks);
    }

    @Override
    public void onDisable() {
        if (maintenanceTask != null) {
            maintenanceTask.cancel();
            maintenanceTask = null;
        }
        if (flashOfferTask != null) {
            flashOfferTask.cancel();
            flashOfferTask = null;
        }
        if (placeholderExpansion != null) {
            placeholderExpansion.unregister();
            placeholderExpansion = null;
        }
        if (playerPointsPlaceholderCompat != null) {
            playerPointsPlaceholderCompat.unregister();
            playerPointsPlaceholderCompat = null;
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
        PlayerPoints.setInstance(null);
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
