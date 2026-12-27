package vn.soramc.soracoin.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import vn.soramc.soracoin.SoraCoinPlugin;
import vn.soramc.soracoin.model.AccountData;
import vn.soramc.soracoin.model.TopEntry;
import vn.soramc.soracoin.service.CoinService;
import vn.soramc.soracoin.util.TextUtil;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Drop-in PlaceholderAPI compatibility expansion for legacy %playerpoints_*% placeholders
 * so existing menus, scoreboards, and crates keep working after removing PlayerPoints.
 */
public final class PlayerPointsPlaceholderCompat extends PlaceholderExpansion {
    private final SoraCoinPlugin plugin;
    private final CoinService coinService;

    public PlayerPointsPlaceholderCompat(SoraCoinPlugin plugin, CoinService coinService) {
        this.plugin = plugin;
        this.coinService = coinService;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "playerpoints";
    }

    @Override
    public @NotNull String getAuthor() {
        return "SoraMC (SoraCoin Compat)";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onRequest(OfflinePlayer player, @NotNull String params) {
        String key = params.toLowerCase(Locale.ROOT);

        // %playerpoints_leaderboard_<#>...%
        if (key.startsWith("leaderboard_")) {
            String rest = key.substring("leaderboard_".length());
            if (rest.equals("position") || rest.equals("position_formatted")) {
                if (player == null || player.getUniqueId() == null) {
                    return "0";
                }
                int pos = findCachedPosition(player.getUniqueId());
                return rest.equals("position_formatted") ? TextUtil.formatNumber(pos) : Integer.toString(pos);
            }
            return resolveLeaderboard(rest);
        }

        // %playerpoints_points_for_<player>% / _formatted_for_ / _shorthand_for_
        if (key.startsWith("points_for_")) {
            long bal = lookupOnlineBalanceByName(params.substring("points_for_".length()));
            return Long.toString(bal);
        }
        if (key.startsWith("points_formatted_for_")) {
            long bal = lookupOnlineBalanceByName(params.substring("points_formatted_for_".length()));
            return TextUtil.formatNumber(bal);
        }
        if (key.startsWith("points_shorthand_for_")) {
            long bal = lookupOnlineBalanceByName(params.substring("points_shorthand_for_".length()));
            return TextUtil.formatShorthand(bal);
        }

        if (player == null) {
            return "0";
        }
        UUID uuid = player.getUniqueId();
        if (uuid == null) {
            return "0";
        }
        AccountData acc = coinService.getCachedAccount(uuid);
        return switch (key) {
            case "points" -> Long.toString(acc.balance());
            case "points_formatted" -> TextUtil.formatNumber(acc.balance());
            case "points_shorthand" -> TextUtil.formatShorthand(acc.balance());
            default -> null;
        };
    }

    private String resolveLeaderboard(String rest) {
        String[] parts = rest.split("_", 2);
        int rank;
        try {
            rank = Integer.parseInt(parts[0]);
        } catch (NumberFormatException ex) {
            return "";
        }
        List<TopEntry> top = coinService.getCachedTopBalance();
        if (rank < 1 || rank > top.size()) {
            return parts.length == 1 ? "---" : "0";
        }
        TopEntry entry = top.get(rank - 1);
        if (parts.length == 1) {
            return entry.username();
        }
        return switch (parts[1]) {
            case "amount" -> Long.toString(entry.amount());
            case "amount_formatted" -> TextUtil.formatNumber(entry.amount());
            case "amount_shorthand" -> TextUtil.formatShorthand(entry.amount());
            default -> "";
        };
    }

    private int findCachedPosition(UUID uuid) {
        List<TopEntry> top = coinService.getCachedTopBalance();
        for (int i = 0; i < top.size(); i++) {
            if (uuid.equals(top.get(i).uuid())) {
                return i + 1;
            }
        }
        return 0;
    }

    private long lookupOnlineBalanceByName(String name) {
        if (name == null || name.isBlank()) {
            return 0L;
        }
        Player target = Bukkit.getPlayerExact(name);
        if (target == null) {
            return 0L;
        }
        return coinService.getCachedAccount(target.getUniqueId()).balance();
    }
}
