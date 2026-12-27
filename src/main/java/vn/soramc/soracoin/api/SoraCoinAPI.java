package vn.soramc.soracoin.api;

import vn.soramc.soracoin.model.AccountData;
import vn.soramc.soracoin.model.TransactionType;
import vn.soramc.soracoin.service.CoinService;
import vn.soramc.soracoin.storage.StorageProvider;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Public Java API for other SoraMC plugins (SoraNap, SoraPass, SoraEvent, etc.)
 * to integrate directly with SoraCoin without running console commands.
 */
public final class SoraCoinAPI {
    private final CoinService coinService;

    public SoraCoinAPI(CoinService coinService) {
        this.coinService = coinService;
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
