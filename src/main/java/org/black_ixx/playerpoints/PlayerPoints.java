package org.black_ixx.playerpoints;

import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

/**
 * Compatibility base class for third-party plugins depending on PlayerPoints
 * via {@code PlayerPoints.getInstance().getAPI()} or
 * {@code (PlayerPoints) Bukkit.getPluginManager().getPlugin("PlayerPoints")}.
 */
public abstract class PlayerPoints extends JavaPlugin {
    private static volatile PlayerPoints instance;
    private volatile PlayerPointsAPI api;

    public static PlayerPoints getInstance() {
        return instance;
    }

    protected static void setInstance(PlayerPoints plugin) {
        instance = plugin;
    }

    protected void setApi(PlayerPointsAPI api) {
        this.api = api;
    }

    public @NotNull PlayerPointsAPI getAPI() {
        return this.api;
    }
}
