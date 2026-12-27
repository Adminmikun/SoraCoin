package org.black_ixx.playerpoints;

import org.black_ixx.playerpoints.event.PlayerPointsChangeEvent;
import org.black_ixx.playerpoints.event.PlayerPointsResetEvent;
import org.black_ixx.playerpoints.models.SortedPlayer;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import vn.soramc.soracoin.SoraCoinPlugin;
import vn.soramc.soracoin.model.AccountData;
import vn.soramc.soracoin.model.TopEntry;
import vn.soramc.soracoin.model.TransactionType;
import vn.soramc.soracoin.service.CoinService;
import vn.soramc.soracoin.storage.StorageProvider;
import vn.soramc.soracoin.util.TextUtil;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Full PlayerPoints v2/v3 Java API implementation backed atomically by SoraCoin's CoinService & SQLite storage.
 */
public class PlayerPointsAPI {
    private static final long SYNC_TIMEOUT_SECONDS = 3L;
    private static final String API_ACTOR = "PlayerPointsAPI";

    private final SoraCoinPlugin plugin;
    private final CoinService coinService;

    public PlayerPointsAPI(@NotNull SoraCoinPlugin plugin, @NotNull CoinService coinService) {
        this.plugin = plugin;
        this.coinService = coinService;
    }

    public boolean give(@Nullable UUID playerId, int amount) {
        if (playerId == null || amount == 0 || amount == Integer.MIN_VALUE) {
            return false;
        }
        PlayerPointsChangeEvent event = new PlayerPointsChangeEvent(playerId, amount);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return false;
        }
        int change = event.getChange();
        if (change == 0 || change == Integer.MIN_VALUE) {
            return false;
        }
        if (change < 0) {
            return executeTake(playerId, -change);
        }
        return executeGive(playerId, change);
    }

    @Deprecated
    public boolean give(@Nullable String playerName, int amount) {
        UUID uuid = resolveUuid(playerName);
        return uuid != null && give(uuid, amount);
    }

    public boolean giveAll(@Nullable Collection<UUID> playerIds, int amount) {
        if (playerIds == null || playerIds.isEmpty() || amount <= 0) {
            return false;
        }
        boolean any = false;
        for (UUID uuid : playerIds) {
            if (give(uuid, amount)) {
                any = true;
            }
        }
        return any;
    }

    public boolean take(@Nullable UUID playerId, int amount) {
        if (playerId == null || amount == 0 || amount == Integer.MIN_VALUE) {
            return false;
        }
        int delta = amount > 0 ? -amount : amount;
        PlayerPointsChangeEvent event = new PlayerPointsChangeEvent(playerId, delta);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return false;
        }
        int change = event.getChange();
        if (change == 0 || change == Integer.MIN_VALUE) {
            return false;
        }
        if (change > 0) {
            return executeGive(playerId, change);
        }
        return executeTake(playerId, -change);
    }

    @Deprecated
    public boolean take(@Nullable String playerName, int amount) {
        UUID uuid = resolveUuid(playerName);
        return uuid != null && take(uuid, amount);
    }

    public int look(@Nullable UUID playerId) {
        if (playerId == null) {
            return 0;
        }
        long bal = lookupBalanceLong(playerId);
        if (bal <= 0L) {
            return 0;
        }
        return bal > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) bal;
    }

    @Deprecated
    public int look(@Nullable String playerName) {
        UUID uuid = resolveUuid(playerName);
        return uuid != null ? look(uuid) : 0;
    }

    public @NotNull String lookFormatted(@Nullable UUID playerId) {
        return TextUtil.formatNumber(lookupBalanceLong(playerId));
    }

    public @NotNull String lookShorthand(@Nullable UUID playerId) {
        return TextUtil.formatShorthand(lookupBalanceLong(playerId));
    }

    public boolean pay(@Nullable UUID source, @Nullable UUID target, int amount) {
        if (source == null || target == null || source.equals(target) || amount <= 0) {
            return false;
        }
        PlayerPointsChangeEvent takeEvent = new PlayerPointsChangeEvent(source, -amount);
        Bukkit.getPluginManager().callEvent(takeEvent);
        if (takeEvent.isCancelled()) {
            return false;
        }
        PlayerPointsChangeEvent giveEvent = new PlayerPointsChangeEvent(target, amount);
        Bukkit.getPluginManager().callEvent(giveEvent);
        if (giveEvent.isCancelled()) {
            return false;
        }
        try {
            StorageProvider.PayResult res = coinService.payAsync(
                    source, resolveName(source),
                    target, resolveName(target),
                    amount
            ).get(SYNC_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return res != null && res.success();
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "[SoraCoin] PlayerPointsAPI.pay failed for " + source + " -> " + target, ex);
            return false;
        }
    }

    @Deprecated
    public boolean pay(@Nullable String sourceName, @Nullable String targetName, int amount) {
        UUID s = resolveUuid(sourceName);
        UUID t = resolveUuid(targetName);
        return s != null && t != null && pay(s, t, amount);
    }

    public boolean set(@Nullable UUID playerId, int amount) {
        if (playerId == null || amount < 0) {
            return false;
        }
        int current = look(playerId);
        int diff = amount - current;
        PlayerPointsChangeEvent event = new PlayerPointsChangeEvent(playerId, diff);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return false;
        }
        long targetAmount = Math.max(0L, (long) current + (long) event.getChange());
        try {
            StorageProvider.BalanceMutationResult res = coinService.setAsync(
                    playerId, resolveName(playerId), targetAmount, false, API_ACTOR
            ).get(SYNC_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return res != null && res.success();
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "[SoraCoin] PlayerPointsAPI.set failed for " + playerId, ex);
            return false;
        }
    }

    @Deprecated
    public boolean set(@Nullable String playerName, int amount) {
        UUID uuid = resolveUuid(playerName);
        return uuid != null && set(uuid, amount);
    }

    public boolean reset(@Nullable UUID playerId) {
        if (playerId == null) {
            return false;
        }
        PlayerPointsResetEvent event = new PlayerPointsResetEvent(playerId);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return false;
        }
        long target = Math.max(0L, event.getChange());
        try {
            StorageProvider.BalanceMutationResult res = coinService.setAsync(
                    playerId, resolveName(playerId), target, true, API_ACTOR
            ).get(SYNC_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return res != null && res.success();
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "[SoraCoin] PlayerPointsAPI.reset failed for " + playerId, ex);
            return false;
        }
    }

    @Deprecated
    public boolean reset(@Nullable String playerName) {
        UUID uuid = resolveUuid(playerName);
        return uuid != null && reset(uuid);
    }

    @Deprecated
    public boolean reset(@Nullable String playerName, int amount) {
        return reset(playerName);
    }

    public @NotNull Map<UUID, Integer> getAllLook() {
        List<TopEntry> top = coinService.getCachedTopBalance();
        if (top.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<UUID, Integer> map = new HashMap<>(top.size());
        for (TopEntry e : top) {
            int val = e.amount() > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) Math.max(0L, e.amount());
            map.put(e.uuid(), val);
        }
        return map;
    }

    public @NotNull List<SortedPlayer> getTopSortedPoints() {
        return getTopSortedPoints(50);
    }

    public @NotNull List<SortedPlayer> getTopSortedPoints(int limit) {
        List<TopEntry> top = coinService.getCachedTopBalance();
        int cap = limit <= 0 ? top.size() : Math.min(limit, top.size());
        List<SortedPlayer> out = new ArrayList<>(cap);
        for (int i = 0; i < cap; i++) {
            TopEntry e = top.get(i);
            int val = e.amount() > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) Math.max(0L, e.amount());
            out.add(new SortedPlayer(e.uuid(), e.username(), val));
        }
        return out;
    }

    // --- Internal Helpers ---

    private boolean executeGive(UUID playerId, int positiveAmount) {
        try {
            StorageProvider.BalanceMutationResult res = coinService.giveAsync(
                    playerId, resolveName(playerId), positiveAmount, false, API_ACTOR, "PlayerPointsAPI give"
            ).get(SYNC_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return res != null && res.success();
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "[SoraCoin] PlayerPointsAPI.give failed for " + playerId, ex);
            return false;
        }
    }

    private boolean executeTake(UUID playerId, int positiveAmount) {
        try {
            StorageProvider.BalanceMutationResult res = coinService.takeAsync(
                    playerId, resolveName(playerId), positiveAmount, TransactionType.SPEND, API_ACTOR, "PlayerPointsAPI take"
            ).get(SYNC_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return res != null && res.success();
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "[SoraCoin] PlayerPointsAPI.take failed for " + playerId, ex);
            return false;
        }
    }

    private long lookupBalanceLong(@Nullable UUID playerId) {
        if (playerId == null) {
            return 0L;
        }
        if (coinService.isCached(playerId)) {
            return coinService.getCachedAccount(playerId).balance();
        }
        try {
            Optional<AccountData> opt = coinService.findAccountByUuidAsync(playerId)
                    .get(SYNC_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return opt.map(AccountData::balance).orElse(0L);
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "[SoraCoin] PlayerPointsAPI.look failed for " + playerId, ex);
            return coinService.getCachedAccount(playerId).balance();
        }
    }

    private String resolveName(UUID uuid) {
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            return online.getName();
        }
        AccountData cached = coinService.getCachedAccount(uuid);
        if (cached != null && cached.username() != null && !cached.username().isBlank()) {
            return cached.username();
        }
        OfflinePlayer off = Bukkit.getOfflinePlayer(uuid);
        return (off.getName() != null && !off.getName().isBlank()) ? off.getName() : uuid.toString().substring(0, 8);
    }

    private @Nullable UUID resolveUuid(@Nullable String playerName) {
        if (playerName == null || playerName.isBlank()) {
            return null;
        }
        Player online = Bukkit.getPlayerExact(playerName);
        if (online != null) {
            return online.getUniqueId();
        }
        try {
            Optional<AccountData> opt = coinService.findAccountByNameAsync(playerName)
                    .get(SYNC_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (opt.isPresent()) {
                return opt.get().uuid();
            }
        } catch (Exception ignored) {
        }
        if (Bukkit.isPrimaryThread()) {
            OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(playerName);
            return cached != null ? cached.getUniqueId() : null;
        }
        return null;
    }
}
