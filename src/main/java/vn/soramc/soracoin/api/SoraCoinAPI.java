package vn.soramc.soracoin.api;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import vn.soramc.soracoin.config.ConfigManager;
import vn.soramc.soracoin.model.AccountData;
import vn.soramc.soracoin.model.TransactionType;
import vn.soramc.soracoin.service.CoinService;
import vn.soramc.soracoin.storage.StorageProvider;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Public Java API for other SoraMC plugins (SoraNap, SoraPass, SoraEvent, etc.)
 * to integrate directly with SoraCoin without running console commands.
 */
public final class SoraCoinAPI {
    private final CoinService coinService;
    private final ConfigManager config;

    public SoraCoinAPI(CoinService coinService, ConfigManager config) {
        this.coinService = coinService;
        this.config = config;
    }

    public long getMaxBalance() {
        return config.maxBalance();
    }

    public long getCachedBalance(UUID uuid) {
        return coinService.getCachedAccount(uuid).balance();
    }

    public long getCachedTotalDeposited(UUID uuid) {
        return coinService.getCachedAccount(uuid).totalDeposited();
    }

    public long getCachedTotalSpent(UUID uuid) {
        return coinService.getCachedAccount(uuid).totalSpent();
    }

    public CompletableFuture<AccountData> getAccount(UUID uuid, String username) {
        return coinService.loadAccountAsync(uuid, username);
    }

    public CompletableFuture<Optional<AccountData>> findAccountByName(String username) {
        return coinService.findAccountByNameAsync(username);
    }

    public CompletableFuture<StorageProvider.BalanceMutationResult> give(
            UUID uuid,
            String username,
            long amount,
            boolean countsAsDeposit,
            String actor,
            String reason
    ) {
        return coinService.giveAsync(uuid, username, amount, countsAsDeposit, actor, reason);
    }

    /**
     * Resolves a player by exact online name, cached offline profile, or existing SoraCoin DB account
     * and atomically credits Sora Coin. Must be called from the Bukkit main thread so online/cached
     * lookups stay thread-safe; DB work executes asynchronously on the SoraCoin-DB executor.
     */
    public CompletableFuture<StorageProvider.BalanceMutationResult> giveByName(
            String rawPlayerName,
            long amount,
            boolean countsAsDeposit,
            String actor,
            String reason
    ) {
        if (rawPlayerName == null || rawPlayerName.isBlank()) {
            return CompletableFuture.completedFuture(
                    new StorageProvider.BalanceMutationResult(false, 0L, "player-not-found")
            );
        }
        if (amount <= 0L) {
            return CompletableFuture.completedFuture(
                    new StorageProvider.BalanceMutationResult(false, 0L, "invalid-amount")
            );
        }
        String trimmed = rawPlayerName.trim();
        Player online = Bukkit.getPlayerExact(trimmed);
        if (online != null) {
            return coinService.giveAsync(online.getUniqueId(), online.getName(), amount, countsAsDeposit, actor, reason);
        }
        OfflinePlayer cachedOffline = Bukkit.getOfflinePlayerIfCached(trimmed);
        final UUID cachedUuid = cachedOffline != null ? cachedOffline.getUniqueId() : null;
        final String cachedName = (cachedOffline != null && cachedOffline.getName() != null)
                ? cachedOffline.getName()
                : trimmed;

        return coinService.findAccountByNameAsync(trimmed).thenCompose(opt -> {
            if (opt.isPresent()) {
                AccountData acc = opt.get();
                return coinService.giveAsync(acc.uuid(), acc.username(), amount, countsAsDeposit, actor, reason);
            }
            if (cachedUuid != null) {
                return coinService.giveAsync(cachedUuid, cachedName, amount, countsAsDeposit, actor, reason);
            }
            return CompletableFuture.completedFuture(
                    new StorageProvider.BalanceMutationResult(false, 0L, "player-not-found")
            );
        });
    }

    public CompletableFuture<StorageProvider.BalanceMutationResult> take(
            UUID uuid,
            String username,
            long amount,
            String actor,
            String reason
    ) {
        return coinService.takeAsync(uuid, username, amount, TransactionType.SPEND, actor, reason);
    }
}
