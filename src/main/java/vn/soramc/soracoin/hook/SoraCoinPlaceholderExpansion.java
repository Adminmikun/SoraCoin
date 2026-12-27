package vn.soramc.soracoin.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import vn.soramc.soracoin.SoraCoinPlugin;
import vn.soramc.soracoin.model.AccountData;
import vn.soramc.soracoin.model.TopEntry;
import vn.soramc.soracoin.service.CoinService;
import vn.soramc.soracoin.util.TextUtil;

import java.util.List;
import java.util.Locale;

public final class SoraCoinPlaceholderExpansion extends PlaceholderExpansion {
    private final SoraCoinPlugin plugin;
    private final CoinService coinService;

    public SoraCoinPlaceholderExpansion(SoraCoinPlugin plugin, CoinService coinService) {
        this.plugin = plugin;
        this.coinService = coinService;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "soracoin";
    }

    @Override
    public @NotNull String getAuthor() {
        return "SoraMC";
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

        // Check top_deposit_ BEFORE top_ so it is never shadowed
        if (key.startsWith("top_deposit_")) {
            return resolveTopPlaceholder(key.substring("top_deposit_".length()), coinService.getCachedTopDeposited());
        }
        if (key.startsWith("top_")) {
            return resolveTopPlaceholder(key.substring("top_".length()), coinService.getCachedTopBalance());
        }

        if (player == null) {
            return "0";
        }
        java.util.UUID uuid = player.getUniqueId();
        if (uuid == null) {
            return "0";
        }
        AccountData acc = coinService.getCachedAccount(uuid);
        return switch (key) {
            case "balance", "points", "coin" -> Long.toString(acc.balance());
            case "balance_formatted", "formatted" -> TextUtil.formatNumber(acc.balance());
            case "balance_shorthand", "shorthand" -> TextUtil.formatShorthand(acc.balance());
            case "deposited", "total_deposited" -> Long.toString(acc.totalDeposited());
            case "deposited_formatted" -> TextUtil.formatNumber(acc.totalDeposited());
            case "spent", "total_spent" -> Long.toString(acc.totalSpent());
            case "spent_formatted" -> TextUtil.formatNumber(acc.totalSpent());
            default -> null;
        };
    }

    private static String resolveTopPlaceholder(String suffix, List<TopEntry> entries) {
        int underscore = suffix.indexOf('_');
        if (underscore <= 0) {
            return "";
        }
        int rank;
        try {
            rank = Integer.parseInt(suffix.substring(0, underscore));
        } catch (NumberFormatException ex) {
            return "";
        }
        if (rank < 1 || rank > entries.size()) {
            return suffix.endsWith("_name") ? "---" : "0";
        }
        TopEntry entry = entries.get(rank - 1);
        String field = suffix.substring(underscore + 1);
        return switch (field) {
            case "name" -> entry.username();
            case "amount" -> Long.toString(entry.amount());
            case "formatted" -> TextUtil.formatNumber(entry.amount());
            default -> "";
        };
    }
}
