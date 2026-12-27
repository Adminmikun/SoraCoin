package vn.soramc.soracoin.storage;

import vn.soramc.soracoin.model.AccountData;
import vn.soramc.soracoin.model.CodeStatus;
import vn.soramc.soracoin.model.RedeemCode;
import vn.soramc.soracoin.model.TopEntry;
import vn.soramc.soracoin.model.TransactionRecord;
import vn.soramc.soracoin.model.TransactionType;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class SqliteStorageProvider implements StorageProvider {
    private final File dbFile;
    private final Object lock = new Object();
    private Connection connection;

    public SqliteStorageProvider(File dbFile) {
        this.dbFile = dbFile;
    }

    @Override
    public void init() throws SQLException {
        synchronized (lock) {
            File parent = dbFile.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new SQLException("Could not create database directory: " + parent.getAbsolutePath());
            }
            String jdbcUrl = "jdbc:sqlite:" + dbFile.getAbsolutePath();
            connection = DriverManager.getConnection(jdbcUrl);
            connection.setAutoCommit(true);
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL;");
                st.execute("PRAGMA synchronous=NORMAL;");
                st.execute("PRAGMA foreign_keys=ON;");
                st.execute("PRAGMA busy_timeout=5000;");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS sc_accounts (
                            uuid TEXT PRIMARY KEY,
                            username TEXT NOT NULL,
                            balance INTEGER NOT NULL DEFAULT 0 CHECK (balance >= 0),
                            total_deposited INTEGER NOT NULL DEFAULT 0 CHECK (total_deposited >= 0),
                            total_spent INTEGER NOT NULL DEFAULT 0 CHECK (total_spent >= 0),
                            updated_at INTEGER NOT NULL
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_sc_accounts_name ON sc_accounts(username COLLATE NOCASE);");
                st.execute("CREATE INDEX IF NOT EXISTS idx_sc_accounts_balance ON sc_accounts(balance DESC);");
                st.execute("CREATE INDEX IF NOT EXISTS idx_sc_accounts_deposited ON sc_accounts(total_deposited DESC);");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS sc_transactions (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            uuid TEXT NOT NULL,
                            username TEXT NOT NULL,
                            type TEXT NOT NULL,
                            is_incoming INTEGER NOT NULL,
                            amount INTEGER NOT NULL,
                            balance_after INTEGER NOT NULL,
                            actor TEXT NOT NULL,
                            reason TEXT NOT NULL,
                            created_at INTEGER NOT NULL
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_sc_tx_user_dir_time ON sc_transactions(uuid, is_incoming, created_at DESC);");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS sc_codes (
                            code TEXT PRIMARY KEY,
                            amount INTEGER NOT NULL CHECK (amount > 0),
                            counts_as_deposit INTEGER NOT NULL DEFAULT 1,
                            target_player TEXT,
                            note TEXT NOT NULL,
                            created_by TEXT NOT NULL,
                            created_at INTEGER NOT NULL,
                            expires_at INTEGER,
                            status TEXT NOT NULL DEFAULT 'ACTIVE',
                            used_by_uuid TEXT,
                            used_by_name TEXT,
                            used_at INTEGER
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_sc_codes_status_created ON sc_codes(status, created_at DESC);");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS sc_deal_purchases (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            deal_id TEXT NOT NULL,
                            player_uuid TEXT NOT NULL,
                            player_name TEXT NOT NULL,
                            price INTEGER NOT NULL,
                            purchased_at INTEGER NOT NULL
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_sc_deals_player ON sc_deal_purchases(deal_id, player_uuid);");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS sc_migrations (
                            source TEXT NOT NULL,
                            uuid TEXT NOT NULL,
                            migrated_at INTEGER NOT NULL,
                            PRIMARY KEY (source, uuid)
                        );
                        """);
            }
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            if (connection != null) {
                try {
                    connection.close();
                } catch (SQLException ignored) {
                }
                connection = null;
            }
        }
    }

    private Connection conn() throws SQLException {
        if (connection == null || connection.isClosed()) {
            init();
        }
        return connection;
    }

    @Override
    public AccountData getOrCreateAccount(UUID uuid, String username) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            Optional<AccountData> existing = findAccountByUuidLocked(c, uuid);
            if (existing.isPresent()) {
                AccountData data = existing.get();
                if (username != null && !username.isBlank() && !username.equals(data.username())) {
                    updateUsernameLocked(c, uuid, username, System.currentTimeMillis());
                    return new AccountData(data.uuid(), username, data.balance(), data.totalDeposited(), data.totalSpent(), System.currentTimeMillis());
                }
                return data;
            }
            long now = System.currentTimeMillis();
            String safeName = (username == null || username.isBlank()) ? uuid.toString().substring(0, 8) : username;
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT OR IGNORE INTO sc_accounts(uuid, username, balance, total_deposited, total_spent, updated_at) VALUES(?, ?, 0, 0, 0, ?)")) {
                ps.setString(1, uuid.toString());
                ps.setString(2, safeName);
                ps.setLong(3, now);
                ps.executeUpdate();
            }
            return findAccountByUuidLocked(c, uuid).orElse(AccountData.empty(uuid, safeName));
        }
    }

    @Override
    public Optional<AccountData> findAccountByUuid(UUID uuid) throws SQLException {
        synchronized (lock) {
            return findAccountByUuidLocked(conn(), uuid);
        }
    }

    @Override
    public Optional<AccountData> findAccountByName(String username) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT uuid, username, balance, total_deposited, total_spent, updated_at FROM sc_accounts WHERE username = ? COLLATE NOCASE LIMIT 1")) {
                ps.setString(1, username);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(mapAccount(rs));
                    }
                }
            }
            return Optional.empty();
        }
    }

    @Override
    public void updateUsername(UUID uuid, String username) throws SQLException {
        synchronized (lock) {
            updateUsernameLocked(conn(), uuid, username, System.currentTimeMillis());
        }
    }

    @Override
    public boolean migrateAccountAtomic(
            String source,
            UUID uuid,
            String username,
            long amount,
            boolean countsAsDeposit,
            String actor,
            String reason,
            long maxBalance,
            long nowMillis
    ) throws SQLException {
        if (amount <= 0) {
            return false;
        }
        synchronized (lock) {
            Connection c = conn();
            return inTransaction(c, () -> {
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT OR IGNORE INTO sc_migrations(source, uuid, migrated_at) VALUES(?, ?, ?)")) {
                    ps.setString(1, source);
                    ps.setString(2, uuid.toString());
                    ps.setLong(3, nowMillis);
                    if (ps.executeUpdate() != 1) {
                        return false;
                    }
                }
                AccountData acc = ensureAccountLocked(c, uuid, username, nowMillis);
                if (amount > maxBalance - acc.balance()) {
                    throw new SQLException("Migration exceeds maxBalance for " + uuid);
                }
                long targetBalance = acc.balance() + amount;
                long depositDelta = countsAsDeposit ? amount : 0L;
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = balance + ?, total_deposited = total_deposited + ?, updated_at = ? WHERE uuid = ?")) {
                    ps.setString(1, acc.username());
                    ps.setLong(2, amount);
                    ps.setLong(3, depositDelta);
                    ps.setLong(4, nowMillis);
                    ps.setString(5, uuid.toString());
                    ps.executeUpdate();
                }
                insertTransactionLocked(c, uuid, acc.username(), TransactionType.MIGRATE, amount, targetBalance, actor, reason, nowMillis);
                return true;
            });
        }
    }

    @Override
    public BalanceMutationResult give(
            UUID uuid,
            String username,
            long amount,
            boolean countsAsDeposit,
            TransactionType type,
            String actor,
            String reason,
            long maxBalance,
            long nowMillis
    ) throws SQLException {
        if (amount <= 0) {
            return new BalanceMutationResult(false, 0L, "invalid-amount");
        }
        synchronized (lock) {
            Connection c = conn();
            return inTransaction(c, () -> {
                AccountData acc = ensureAccountLocked(c, uuid, username, nowMillis);
                if (amount > maxBalance - acc.balance()) {
                    return new BalanceMutationResult(false, acc.balance(), "max-balance-exceeded");
                }
                long targetBalance = acc.balance() + amount;
                long depositDelta = countsAsDeposit ? amount : 0L;
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = balance + ?, total_deposited = total_deposited + ?, updated_at = ? WHERE uuid = ?")) {
                    ps.setString(1, acc.username());
                    ps.setLong(2, amount);
                    ps.setLong(3, depositDelta);
                    ps.setLong(4, nowMillis);
                    ps.setString(5, uuid.toString());
                    ps.executeUpdate();
                }
                insertTransactionLocked(c, uuid, acc.username(), type, amount, targetBalance, actor, reason, nowMillis);
                return new BalanceMutationResult(true, targetBalance, null);
            });
        }
    }

    @Override
    public BalanceMutationResult take(
            UUID uuid,
            String username,
            long amount,
            TransactionType type,
            String actor,
            String reason,
            long nowMillis
    ) throws SQLException {
        if (amount <= 0) {
            return new BalanceMutationResult(false, 0L, "invalid-amount");
        }
        synchronized (lock) {
            Connection c = conn();
            return inTransaction(c, () -> {
                AccountData acc = ensureAccountLocked(c, uuid, username, nowMillis);
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = balance - ?, total_spent = total_spent + ?, updated_at = ? WHERE uuid = ? AND balance >= ?")) {
                    ps.setString(1, acc.username());
                    ps.setLong(2, amount);
                    ps.setLong(3, amount);
                    ps.setLong(4, nowMillis);
                    ps.setString(5, uuid.toString());
                    ps.setLong(6, amount);
                    int rows = ps.executeUpdate();
                    if (rows != 1) {
                        return new BalanceMutationResult(false, acc.balance(), "not-enough-coin");
                    }
                }
                long newBal = acc.balance() - amount;
                insertTransactionLocked(c, uuid, acc.username(), type, amount, newBal, actor, reason, nowMillis);
                return new BalanceMutationResult(true, newBal, null);
            });
        }
    }

    @Override
    public BalanceMutationResult setBalance(
            UUID uuid,
            String username,
            long newBalance,
            TransactionType type,
            String actor,
            String reason,
            long nowMillis
    ) throws SQLException {
        if (newBalance < 0) {
            return new BalanceMutationResult(false, 0L, "invalid-amount");
        }
        synchronized (lock) {
            Connection c = conn();
            return inTransaction(c, () -> {
                AccountData acc = ensureAccountLocked(c, uuid, username, nowMillis);
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = ?, updated_at = ? WHERE uuid = ?")) {
                    ps.setString(1, acc.username());
                    ps.setLong(2, newBalance);
                    ps.setLong(3, nowMillis);
                    ps.setString(4, uuid.toString());
                    ps.executeUpdate();
                }
                long delta = Math.abs(newBalance - acc.balance());
                boolean isIncoming = newBalance >= acc.balance();
                insertTransactionLocked(c, uuid, acc.username(), type, isIncoming, delta, newBalance, actor, reason, nowMillis);
                return new BalanceMutationResult(true, newBalance, null);
            });
        }
    }

    @Override
    public PayResult pay(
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
    ) throws SQLException {
        if (grossAmount <= 0 || netAmount <= 0) {
            return new PayResult(false, 0L, 0L, taxAmount, netAmount, "invalid-amount");
        }
        if (fromUuid.equals(toUuid)) {
            return new PayResult(false, 0L, 0L, taxAmount, netAmount, "pay-self");
        }
        synchronized (lock) {
            Connection c = conn();
            return inTransaction(c, () -> {
                AccountData sender = ensureAccountLocked(c, fromUuid, fromName, nowMillis);
                AccountData receiver = ensureAccountLocked(c, toUuid, toName, nowMillis);
                if (netAmount > maxBalance - receiver.balance()) {
                    return new PayResult(false, sender.balance(), receiver.balance(), taxAmount, netAmount, "max-balance-exceeded");
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = balance - ?, total_spent = total_spent + ?, updated_at = ? WHERE uuid = ? AND balance >= ?")) {
                    ps.setString(1, sender.username());
                    ps.setLong(2, grossAmount);
                    ps.setLong(3, grossAmount);
                    ps.setLong(4, nowMillis);
                    ps.setString(5, fromUuid.toString());
                    ps.setLong(6, grossAmount);
                    if (ps.executeUpdate() != 1) {
                        return new PayResult(false, sender.balance(), receiver.balance(), taxAmount, netAmount, "not-enough-coin");
                    }
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = balance + ?, updated_at = ? WHERE uuid = ?")) {
                    ps.setString(1, receiver.username());
                    ps.setLong(2, netAmount);
                    ps.setLong(3, nowMillis);
                    ps.setString(4, toUuid.toString());
                    ps.executeUpdate();
                }
                long senderAfter = sender.balance() - grossAmount;
                long receiverAfter = receiver.balance() + netAmount;
                insertTransactionLocked(c, fromUuid, sender.username(), TransactionType.PAY_SEND, grossAmount, senderAfter, fromName, reasonOut, nowMillis);
                insertTransactionLocked(c, toUuid, receiver.username(), TransactionType.PAY_RECEIVE, netAmount, receiverAfter, fromName, reasonIn, nowMillis);
                return new PayResult(true, senderAfter, receiverAfter, taxAmount, netAmount, null);
            });
        }
    }

    @Override
    public List<TransactionRecord> getTransactions(UUID uuid, boolean incoming, int limit, int offset) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            List<TransactionRecord> result = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT id, uuid, username, type, amount, balance_after, actor, reason, created_at " +
                            "FROM sc_transactions WHERE uuid = ? AND is_incoming = ? ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?")) {
                ps.setString(1, uuid.toString());
                ps.setInt(2, incoming ? 1 : 0);
                ps.setInt(3, limit);
                ps.setInt(4, offset);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        result.add(new TransactionRecord(
                                rs.getLong("id"),
                                UUID.fromString(rs.getString("uuid")),
                                rs.getString("username"),
                                TransactionType.fromString(rs.getString("type")),
                                rs.getLong("amount"),
                                rs.getLong("balance_after"),
                                rs.getString("actor"),
                                rs.getString("reason"),
                                rs.getLong("created_at")
                        ));
                    }
                }
            }
            return result;
        }
    }

    @Override
    public int countTransactions(UUID uuid, boolean incoming) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT COUNT(*) FROM sc_transactions WHERE uuid = ? AND is_incoming = ?")) {
                ps.setString(1, uuid.toString());
                ps.setInt(2, incoming ? 1 : 0);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            }
        }
    }

    @Override
    public List<TopEntry> getTopBalance(int limit) throws SQLException {
        synchronized (lock) {
            return queryTopLocked(conn(), "balance", limit);
        }
    }

    @Override
    public List<TopEntry> getTopDeposited(int limit) throws SQLException {
        synchronized (lock) {
            return queryTopLocked(conn(), "total_deposited", limit);
        }
    }

    @Override
    public int getRankByBalance(UUID uuid) throws SQLException {
        synchronized (lock) {
            return queryRankLocked(conn(), "balance", uuid);
        }
    }

    @Override
    public int getRankByDeposited(UUID uuid) throws SQLException {
        synchronized (lock) {
            return queryRankLocked(conn(), "total_deposited", uuid);
        }
    }

    @Override
    public void createCode(RedeemCode code) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO sc_codes(code, amount, counts_as_deposit, target_player, note, created_by, created_at, expires_at, status) " +
                            "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, code.code());
                ps.setLong(2, code.amount());
                ps.setInt(3, code.countsAsDeposit() ? 1 : 0);
                if (code.targetPlayerName() == null || code.targetPlayerName().isBlank()) {
                    ps.setNull(4, Types.VARCHAR);
                } else {
                    ps.setString(4, code.targetPlayerName());
                }
                ps.setString(5, code.note());
                ps.setString(6, code.createdBy());
                ps.setLong(7, code.createdAtEpochMillis());
                if (code.expiresAtEpochMillis() == null) {
                    ps.setNull(8, Types.BIGINT);
                } else {
                    ps.setLong(8, code.expiresAtEpochMillis());
                }
                ps.setString(9, CodeStatus.ACTIVE.name());
                ps.executeUpdate();
            }
        }
    }

    @Override
    public Optional<RedeemCode> getCode(String normalizedCode) throws SQLException {
        synchronized (lock) {
            return getCodeLocked(conn(), normalizedCode);
        }
    }

    @Override
    public List<RedeemCode> listCodes(CodeStatus filterStatus, long nowMillis, int limit) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            List<RedeemCode> list = new ArrayList<>();
            String sql;
            if (filterStatus == null) {
                sql = "SELECT * FROM sc_codes ORDER BY created_at DESC LIMIT ?";
            } else if (filterStatus == CodeStatus.ACTIVE) {
                sql = "SELECT * FROM sc_codes WHERE status = 'ACTIVE' AND (expires_at IS NULL OR expires_at > ?) ORDER BY created_at DESC LIMIT ?";
            } else if (filterStatus == CodeStatus.EXPIRED) {
                sql = "SELECT * FROM sc_codes WHERE status = 'EXPIRED' OR (status = 'ACTIVE' AND expires_at IS NOT NULL AND expires_at <= ?) ORDER BY created_at DESC LIMIT ?";
            } else {
                sql = "SELECT * FROM sc_codes WHERE status = ? ORDER BY created_at DESC LIMIT ?";
            }
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                if (filterStatus == null) {
                    ps.setInt(1, limit);
                } else if (filterStatus == CodeStatus.ACTIVE || filterStatus == CodeStatus.EXPIRED) {
                    ps.setLong(1, nowMillis);
                    ps.setInt(2, limit);
                } else {
                    ps.setString(1, filterStatus.name());
                    ps.setInt(2, limit);
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        list.add(mapCode(rs));
                    }
                }
            }
            return list;
        }
    }

    @Override
    public boolean revokeCode(String normalizedCode) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE sc_codes SET status = 'REVOKED' WHERE code = ? AND status = 'ACTIVE'")) {
                ps.setString(1, normalizedCode);
                return ps.executeUpdate() == 1;
            }
        }
    }

    @Override
    public CodeRedeemResult redeemCode(
            String normalizedCode,
            UUID playerUuid,
            String playerName,
            long maxBalance,
            long nowMillis,
            String reason
    ) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            return inTransaction(c, () -> {
                Optional<RedeemCode> opt = getCodeLocked(c, normalizedCode);
                if (opt.isEmpty()) {
                    return new CodeRedeemResult(RedeemOutcome.NOT_FOUND, null, 0L);
                }
                RedeemCode code = opt.get();
                if (code.status() == CodeStatus.USED) {
                    return new CodeRedeemResult(RedeemOutcome.ALREADY_USED, code, 0L);
                }
                if (code.status() == CodeStatus.REVOKED) {
                    return new CodeRedeemResult(RedeemOutcome.REVOKED, code, 0L);
                }
                if (code.isExpired(nowMillis) || code.status() == CodeStatus.EXPIRED) {
                    return new CodeRedeemResult(RedeemOutcome.EXPIRED, code, 0L);
                }
                if (code.targetPlayerName() != null && !code.targetPlayerName().isBlank()
                        && !code.targetPlayerName().equalsIgnoreCase(playerName)) {
                    return new CodeRedeemResult(RedeemOutcome.WRONG_TARGET, code, 0L);
                }

                AccountData acc = ensureAccountLocked(c, playerUuid, playerName, nowMillis);
                if (code.amount() > maxBalance - acc.balance()) {
                    return new CodeRedeemResult(RedeemOutcome.MAX_BALANCE_EXCEEDED, code, acc.balance());
                }
                long newBalance = acc.balance() + code.amount();

                // Atomic single-use claim guard
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_codes SET status = 'USED', used_by_uuid = ?, used_by_name = ?, used_at = ? " +
                                "WHERE code = ? AND status = 'ACTIVE' AND (expires_at IS NULL OR expires_at > ?)")) {
                    ps.setString(1, playerUuid.toString());
                    ps.setString(2, playerName);
                    ps.setLong(3, nowMillis);
                    ps.setString(4, normalizedCode);
                    ps.setLong(5, nowMillis);
                    if (ps.executeUpdate() != 1) {
                        return new CodeRedeemResult(RedeemOutcome.ALREADY_USED, code, acc.balance());
                    }
                }

                long depositDelta = code.countsAsDeposit() ? code.amount() : 0L;
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = balance + ?, total_deposited = total_deposited + ?, updated_at = ? WHERE uuid = ?")) {
                    ps.setString(1, acc.username());
                    ps.setLong(2, code.amount());
                    ps.setLong(3, depositDelta);
                    ps.setLong(4, nowMillis);
                    ps.setString(5, playerUuid.toString());
                    ps.executeUpdate();
                }

                TransactionType txType = code.countsAsDeposit() ? TransactionType.CODE_DEPOSIT : TransactionType.CODE_BONUS;
                insertTransactionLocked(c, playerUuid, acc.username(), txType, code.amount(), newBalance, code.createdBy(), reason, nowMillis);
                RedeemCode claimed = new RedeemCode(
                        code.code(), code.amount(), code.countsAsDeposit(), code.targetPlayerName(),
                        code.note(), code.createdBy(), code.createdAtEpochMillis(), code.expiresAtEpochMillis(),
                        CodeStatus.USED, playerUuid, playerName, nowMillis
                );
                return new CodeRedeemResult(RedeemOutcome.SUCCESS, claimed, newBalance);
            });
        }
    }

    @Override
    public int getPlayerDealPurchases(String dealId, UUID playerUuid) throws SQLException {
        synchronized (lock) {
            return countPlayerDealsLocked(conn(), dealId, playerUuid);
        }
    }

    @Override
    public int getGlobalDealPurchases(String dealId) throws SQLException {
        synchronized (lock) {
            return countGlobalDealsLocked(conn(), dealId);
        }
    }

    @Override
    public DealPurchaseResult purchaseDeal(
            String dealId,
            UUID playerUuid,
            String playerName,
            long price,
            int maxPerPlayer,
            int globalStock,
            String reason,
            long nowMillis
    ) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            return inTransaction(c, () -> {
                AccountData acc = ensureAccountLocked(c, playerUuid, playerName, nowMillis);
                if (maxPerPlayer > 0 && countPlayerDealsLocked(c, dealId, playerUuid) >= maxPerPlayer) {
                    return new DealPurchaseResult(DealOutcome.PLAYER_LIMIT_REACHED, acc.balance());
                }
                if (globalStock > 0 && countGlobalDealsLocked(c, dealId) >= globalStock) {
                    return new DealPurchaseResult(DealOutcome.OUT_OF_STOCK, acc.balance());
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = balance - ?, total_spent = total_spent + ?, updated_at = ? WHERE uuid = ? AND balance >= ?")) {
                    ps.setString(1, acc.username());
                    ps.setLong(2, price);
                    ps.setLong(3, price);
                    ps.setLong(4, nowMillis);
                    ps.setString(5, playerUuid.toString());
                    ps.setLong(6, price);
                    if (ps.executeUpdate() != 1) {
                        return new DealPurchaseResult(DealOutcome.NOT_ENOUGH_COIN, acc.balance());
                    }
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO sc_deal_purchases(deal_id, player_uuid, player_name, price, purchased_at) VALUES(?, ?, ?, ?, ?)")) {
                    ps.setString(1, dealId);
                    ps.setString(2, playerUuid.toString());
                    ps.setString(3, acc.username());
                    ps.setLong(4, price);
                    ps.setLong(5, nowMillis);
                    ps.executeUpdate();
                }
                long newBal = acc.balance() - price;
                insertTransactionLocked(c, playerUuid, acc.username(), TransactionType.DEAL_BUY, price, newBal, playerName, reason, nowMillis);
                return new DealPurchaseResult(DealOutcome.SUCCESS, newBal);
            });
        }
    }

    // --- Internal Helpers (caller must hold `lock`) ---

    @FunctionalInterface
    private interface SqlWork<T> {
        T run() throws SQLException;
    }

    /**
     * Uses explicit SQLite transaction control (autoCommit stays true) so BEGIN IMMEDIATE / COMMIT / ROLLBACK
     * never conflicts with sqlite-jdbc's implicit transaction handling.
     */
    private <T> T inTransaction(Connection c, SqlWork<T> work) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute("BEGIN IMMEDIATE;");
        }
        try {
            T result = work.run();
            try (Statement st = c.createStatement()) {
                st.execute("COMMIT;");
            }
            return result;
        } catch (SQLException | RuntimeException ex) {
            try (Statement st = c.createStatement()) {
                st.execute("ROLLBACK;");
            } catch (SQLException ignored) {
            }
            throw ex;
        }
    }

    private Optional<AccountData> findAccountByUuidLocked(Connection c, UUID uuid) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT uuid, username, balance, total_deposited, total_spent, updated_at FROM sc_accounts WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapAccount(rs));
                }
            }
        }
        return Optional.empty();
    }

    private AccountData ensureAccountLocked(Connection c, UUID uuid, String username, long nowMillis) throws SQLException {
        Optional<AccountData> existing = findAccountByUuidLocked(c, uuid);
        if (existing.isPresent()) {
            AccountData data = existing.get();
            String finalName = (username != null && !username.isBlank()) ? username : data.username();
            return new AccountData(data.uuid(), finalName, data.balance(), data.totalDeposited(), data.totalSpent(), data.updatedAtEpochMillis());
        }
        String safeName = (username == null || username.isBlank()) ? uuid.toString().substring(0, 8) : username;
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT OR IGNORE INTO sc_accounts(uuid, username, balance, total_deposited, total_spent, updated_at) VALUES(?, ?, 0, 0, 0, ?)")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, safeName);
            ps.setLong(3, nowMillis);
            ps.executeUpdate();
        }
        return findAccountByUuidLocked(c, uuid).orElse(AccountData.empty(uuid, safeName));
    }

    private void updateUsernameLocked(Connection c, UUID uuid, String username, long nowMillis) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE sc_accounts SET username = ?, updated_at = ? WHERE uuid = ?")) {
            ps.setString(1, username);
            ps.setLong(2, nowMillis);
            ps.setString(3, uuid.toString());
            ps.executeUpdate();
        }
    }

    private void insertTransactionLocked(
            Connection c,
            UUID uuid,
            String username,
            TransactionType type,
            long amount,
            long balanceAfter,
            String actor,
            String reason,
            long createdAt
    ) throws SQLException {
        insertTransactionLocked(c, uuid, username, type, type.isIncoming(), amount, balanceAfter, actor, reason, createdAt);
    }

    private void insertTransactionLocked(
            Connection c,
            UUID uuid,
            String username,
            TransactionType type,
            boolean isIncoming,
            long amount,
            long balanceAfter,
            String actor,
            String reason,
            long createdAt
    ) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO sc_transactions(uuid, username, type, is_incoming, amount, balance_after, actor, reason, created_at) " +
                        "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, username);
            ps.setString(3, type.name());
            ps.setInt(4, isIncoming ? 1 : 0);
            ps.setLong(5, amount);
            ps.setLong(6, balanceAfter);
            ps.setString(7, actor == null ? "SYSTEM" : actor);
            ps.setString(8, reason == null ? "" : reason);
            ps.setLong(9, createdAt);
            ps.executeUpdate();
        }
    }

    private List<TopEntry> queryTopLocked(Connection c, String column, int limit) throws SQLException {
        String safeColumn = column.equals("total_deposited") ? "total_deposited" : "balance";
        List<TopEntry> list = new ArrayList<>();
        String sql = "SELECT uuid, username, " + safeColumn + " AS val FROM sc_accounts WHERE " + safeColumn + " > 0 ORDER BY " + safeColumn + " DESC, updated_at ASC LIMIT ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                int rank = 1;
                while (rs.next()) {
                    list.add(new TopEntry(
                            rank++,
                            UUID.fromString(rs.getString("uuid")),
                            rs.getString("username"),
                            rs.getLong("val")
                    ));
                }
            }
        }
        return list;
    }

    private int queryRankLocked(Connection c, String column, UUID uuid) throws SQLException {
        String safeColumn = column.equals("total_deposited") ? "total_deposited" : "balance";
        Optional<AccountData> acc = findAccountByUuidLocked(c, uuid);
        if (acc.isEmpty()) {
            return -1;
        }
        long val = safeColumn.equals("total_deposited") ? acc.get().totalDeposited() : acc.get().balance();
        if (val <= 0) {
            return -1;
        }
        String sql = "SELECT COUNT(*) + 1 FROM sc_accounts WHERE " + safeColumn + " > ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, val);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        }
    }

    private Optional<RedeemCode> getCodeLocked(Connection c, String normalizedCode) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM sc_codes WHERE code = ?")) {
            ps.setString(1, normalizedCode);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapCode(rs));
                }
            }
        }
        return Optional.empty();
    }

    private int countPlayerDealsLocked(Connection c, String dealId, UUID playerUuid) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM sc_deal_purchases WHERE deal_id = ? AND player_uuid = ?")) {
            ps.setString(1, dealId);
            ps.setString(2, playerUuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private int countGlobalDealsLocked(Connection c, String dealId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM sc_deal_purchases WHERE deal_id = ?")) {
            ps.setString(1, dealId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private static AccountData mapAccount(ResultSet rs) throws SQLException {
        return new AccountData(
                UUID.fromString(rs.getString("uuid")),
                rs.getString("username"),
                rs.getLong("balance"),
                rs.getLong("total_deposited"),
                rs.getLong("total_spent"),
                rs.getLong("updated_at")
        );
    }

    private static RedeemCode mapCode(ResultSet rs) throws SQLException {
        long expVal = rs.getLong("expires_at");
        Long expiresAt = rs.wasNull() ? null : expVal;
        String usedUuidStr = rs.getString("used_by_uuid");
        UUID usedUuid = (usedUuidStr == null || usedUuidStr.isBlank()) ? null : UUID.fromString(usedUuidStr);
        long usedAtVal = rs.getLong("used_at");
        Long usedAt = rs.wasNull() ? null : usedAtVal;

        return new RedeemCode(
                rs.getString("code"),
                rs.getLong("amount"),
                rs.getInt("counts_as_deposit") == 1,
                rs.getString("target_player"),
                rs.getString("note"),
                rs.getString("created_by"),
                rs.getLong("created_at"),
                expiresAt,
                CodeStatus.fromString(rs.getString("status")),
                usedUuid,
                rs.getString("used_by_name"),
                usedAt
        );
    }
}
