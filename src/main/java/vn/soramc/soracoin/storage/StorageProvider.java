package vn.soramc.soracoin.storage;

import vn.soramc.soracoin.model.AccountData;
import vn.soramc.soracoin.model.CodeStatus;
import vn.soramc.soracoin.model.RedeemCode;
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

    // Single-use Redeem Codes
    void createCode(RedeemCode code) throws SQLException;

    Optional<RedeemCode> getCode(String normalizedCode) throws SQLException;

    List<RedeemCode> listCodes(CodeStatus filterStatus, long nowMillis, int limit) throws SQLException;

    boolean revokeCode(String normalizedCode) throws SQLException;

    CodeRedeemResult redeemCode(
            String normalizedCode,
            UUID playerUuid,
            String playerName,
            long maxBalance,
            long nowMillis,
            String reason
    ) throws SQLException;

    // Promo Deals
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

    enum RedeemOutcome {
        SUCCESS,
        NOT_FOUND,
        ALREADY_USED,
        REVOKED,
        EXPIRED,
        WRONG_TARGET,
        MAX_BALANCE_EXCEEDED
    }

    record CodeRedeemResult(RedeemOutcome outcome, RedeemCode code, long newBalance) {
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
}
