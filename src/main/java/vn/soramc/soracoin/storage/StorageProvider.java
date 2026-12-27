package vn.soramc.soracoin.storage;

import vn.soramc.soracoin.model.AccountData;
import vn.soramc.soracoin.model.DailySubscription;
import vn.soramc.soracoin.model.PersonalOffer;
import vn.soramc.soracoin.model.TopEntry;
import vn.soramc.soracoin.model.TransactionRecord;
import vn.soramc.soracoin.model.TransactionType;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StorageProvider {

    void init() throws SQLException;

    void close();

    AccountData getOrCreateAccount(UUID uuid, String username) throws SQLException;

    Optional<AccountData> findAccountByUuid(UUID uuid) throws SQLException;

    Optional<AccountData> findAccountByName(String username) throws SQLException;

    void updateUsername(UUID uuid, String username) throws SQLException;

    /**
     * Atomically marks a migration source+uuid, credits balance, and logs a MIGRATE transaction
     * inside a single SQL transaction. Returns true if newly migrated, false if already migrated.
     */
    boolean migrateAccountAtomic(
            String source,
            UUID uuid,
            String username,
            long amount,
            boolean countsAsDeposit,
            String actor,
            String reason,
            long maxBalance,
            long nowMillis
    ) throws SQLException;

    BalanceMutationResult give(
            UUID uuid,
            String username,
            long amount,
            boolean countsAsDeposit,
            TransactionType type,
            String actor,
            String reason,
            long maxBalance,
            long nowMillis
    ) throws SQLException;

    BalanceMutationResult take(
            UUID uuid,
            String username,
            long amount,
            TransactionType type,
            String actor,
            String reason,
            long nowMillis
    ) throws SQLException;

    BalanceMutationResult setBalance(
            UUID uuid,
            String username,
            long newBalance,
            TransactionType type,
            String actor,
            String reason,
            long nowMillis
    ) throws SQLException;

    PayResult pay(
            UUID fromUuid,
            String fromName,
            UUID toUuid,
            String toName,
            long grossAmount,
            long netAmount,
            long taxAmount,
            String reasonOut,
            String reasonIn,
            long maxBalance,
            long nowMillis
    ) throws SQLException;

    List<TransactionRecord> getTransactions(UUID uuid, boolean incoming, int limit, int offset) throws SQLException;

    int countTransactions(UUID uuid, boolean incoming) throws SQLException;

    List<TopEntry> getTopBalance(int limit) throws SQLException;

    List<TopEntry> getTopDeposited(int limit) throws SQLException;

    int getRankByBalance(UUID uuid) throws SQLException;

    int getRankByDeposited(UUID uuid) throws SQLException;

    // Promo Deals (coin-bought)
    int getPlayerDealPurchases(String dealId, UUID playerUuid) throws SQLException;

    int getGlobalDealPurchases(String dealId) throws SQLException;

    DealPurchaseResult purchaseDeal(
            String dealId,
            UUID playerUuid,
            String playerName,
            long price,
            int maxPerPlayer,
            int globalStock,
            String reason,
            long nowMillis
    ) throws SQLException;

    // Personal Flash Offers ("Thính Ưu Đãi Riêng")
    PersonalOffer createPersonalOffer(
            UUID playerUuid,
            String playerName,
            String templateId,
            String title,
            long priceVnd,
            long coinAmount,
            long createdAt,
            long expiresAt
    ) throws SQLException;

    Optional<PersonalOffer> getActivePersonalOffer(UUID playerUuid, long nowMillis) throws SQLException;

    Optional<PersonalOffer> getPersonalOfferById(long offerId) throws SQLException;

    Long getLastPersonalOfferTime(UUID playerUuid) throws SQLException;

    OfferGrantResult claimPersonalOfferAtomic(
            long offerId,
            UUID playerUuid,
            String playerName,
            String actor,
            String reason,
            long maxBalance,
            long nowMillis
    ) throws SQLException;

    // Daily Login Cards (Thẻ Tuần / Thẻ Premium)
    SubscriptionGrantResult createSubscriptionAndClaimDay1Atomic(
            UUID playerUuid,
            String playerName,
            String packageId,
            String packageName,
            long priceVnd,
            List<Long> dailyCoins,
            String todayYmd,
            String actor,
            String reasonDay1,
            long maxBalance,
            long nowMillis
    ) throws SQLException;

    List<DailySubscription> getActiveSubscriptions(UUID playerUuid) throws SQLException;

    List<DailyClaimResult> claimDueSubscriptionsAtomic(
            UUID playerUuid,
            String playerName,
            String todayYmd,
            long maxBalance,
            long nowMillis
    ) throws SQLException;

    // Result records
    record BalanceMutationResult(boolean success, long newBalance, String errorKey) {
    }

    record PayResult(
            boolean success,
            long senderBalanceAfter,
            long receiverBalanceAfter,
            long taxAmount,
            long netAmount,
            String errorKey
    ) {
    }

    enum DealOutcome {
        SUCCESS,
        NOT_ENOUGH_COIN,
        PLAYER_LIMIT_REACHED,
        OUT_OF_STOCK,
        DATABASE_ERROR
    }

    record DealPurchaseResult(DealOutcome outcome, long newBalance) {
    }

    record OfferGrantResult(boolean success, PersonalOffer offer, long newBalance, String errorKey) {
    }

    record SubscriptionGrantResult(boolean success, DailySubscription subscription, long day1Coins, long newBalance, String errorKey) {
    }

    record DailyClaimResult(String packageName, int dayNumber, int totalDays, long coinsReceived, long newBalance, boolean completed) {
    }
}
