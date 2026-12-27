package vn.soramc.soracoin.hook;

import vn.soramc.soracoin.SoraCoinPlugin;
import vn.soramc.soracoin.config.ConfigManager;
import vn.soramc.soracoin.service.CoinService;
import vn.soramc.soracoin.util.TimeUtil;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Atomic, idempotent, read-only migrator from plugins/PlayerPoints/playerpoints.db (SQLite)
 * into SoraCoin. Uses a single SQL transaction per account so partial crashes can never double-credit.
 */
public final class PlayerPointsMigrator {
    private static final String SOURCE_KEY = "PLAYERPOINTS_SQLITE";

    private final SoraCoinPlugin plugin;
    private final ConfigManager config;
    private final CoinService coinService;

    public PlayerPointsMigrator(SoraCoinPlugin plugin, ConfigManager config, CoinService coinService) {
        this.plugin = plugin;
        this.config = config;
        this.coinService = coinService;
    }

    public CompletableFuture<MigrationResult> migrateAsync(String actor, boolean countAsDeposit) {
        return CompletableFuture.supplyAsync(() -> {
            File pluginsDir = plugin.getDataFolder().getParentFile();
            File ppDb = new File(new File(pluginsDir, "PlayerPoints"), "playerpoints.db");
            if (!ppDb.exists()) {
                return new MigrationResult(false, 0, 0, 0L);
            }

            int imported = 0;
            int skipped = 0;
            long totalPoints = 0L;
            long now = System.currentTimeMillis();
            String reason = TimeUtil.expandTimePlaceholders("Chuyển từ PlayerPoints ngày {date} ({time})", now, config.zoneId());

            Properties props = new Properties();
            props.setProperty("open_mode", "1"); // SQLITE_OPEN_READONLY

            try (Connection ppConn = DriverManager.getConnection("jdbc:sqlite:" + ppDb.getAbsolutePath(), props)) {
                String table = detectPointsTable(ppConn);
                if (table == null) {
                    return new MigrationResult(false, 0, 0, 0L);
                }

                boolean hasUsernameCache = tableExists(ppConn, "playerpoints_username_cache");
                String query = hasUsernameCache
                        ? "SELECT p.uuid, p.points, COALESCE(u.username, '') AS username " +
                          "FROM " + table + " p LEFT JOIN playerpoints_username_cache u ON p.uuid = u.uuid WHERE p.points > 0"
                        : "SELECT uuid, points, '' AS username FROM " + table + " WHERE points > 0";

                try (PreparedStatement ps = ppConn.prepareStatement(query);
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String rawUuid = rs.getString("uuid");
                        long points = rs.getLong("points");
                        String name = rs.getString("username");
                        if (rawUuid == null || points <= 0) {
                            continue;
                        }
                        UUID uuid = parseFlexibleUuid(rawUuid);
                        if (uuid == null) {
                            plugin.getLogger().warning("Skipped invalid PlayerPoints UUID: " + rawUuid);
                            skipped++;
                            continue;
                        }
                        String safeName = (name == null || name.isBlank()) ? uuid.toString().substring(0, 8) : name;
                        try {
                            boolean migrated = coinService.storage().migrateAccountAtomic(
                                    SOURCE_KEY, uuid, safeName, points, countAsDeposit,
                                    actor, reason, config.maxBalance(), now
                            );
                            if (migrated) {
                                coinService.storage().findAccountByUuid(uuid).ifPresent(coinService::putCacheIfPresent);
                                imported++;
                                totalPoints = (totalPoints > Long.MAX_VALUE - points) ? Long.MAX_VALUE : totalPoints + points;
                            } else {
                                skipped++;
                            }
                        } catch (SQLException accEx) {
                            plugin.getLogger().warning("Skipped PlayerPoints migration for " + safeName + " (" + uuid + "): " + accEx.getMessage());
                            skipped++;
                        }
                    }
                }
                coinService.refreshLeaderboardsAsync();
                return new MigrationResult(true, imported, skipped, totalPoints);
            } catch (SQLException ex) {
                plugin.getLogger().severe("PlayerPoints migration error: " + ex.getMessage());
                return new MigrationResult(false, imported, skipped, totalPoints);
            }
        }, coinService.executor());
    }

    private static UUID parseFlexibleUuid(String raw) {
        String trimmed = raw.trim();
        try {
            if (trimmed.length() == 32 && trimmed.indexOf('-') < 0) {
                String dashed = trimmed.substring(0, 8) + "-"
                        + trimmed.substring(8, 12) + "-"
                        + trimmed.substring(12, 16) + "-"
                        + trimmed.substring(16, 20) + "-"
                        + trimmed.substring(20, 32);
                return UUID.fromString(dashed);
            }
            return UUID.fromString(trimmed);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String detectPointsTable(Connection c) throws SQLException {
        if (tableExists(c, "playerpoints_points")) {
            return "playerpoints_points";
        }
        if (tableExists(c, "playerpoints")) {
            return "playerpoints";
        }
        return null;
    }

    private static boolean tableExists(Connection c, String tableName) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?")) {
            ps.setString(1, tableName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public record MigrationResult(boolean foundDatabase, int importedCount, int skippedCount, long totalMigrated) {
    }
}
