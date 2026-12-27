package vn.soramc.soracoin.storage;

import vn.soramc.soracoin.model.AccountData;
import vn.soramc.soracoin.model.DailySubscription;
import vn.soramc.soracoin.model.PersonalOffer;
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
            try {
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

                st.execute("""
                        CREATE TABLE IF NOT EXISTS sc_personal_offers (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            player_uuid TEXT NOT NULL,
                            player_name TEXT NOT NULL,
                            template_id TEXT NOT NULL,
                            title TEXT NOT NULL,
                            price_vnd INTEGER NOT NULL,
                            coin_amount INTEGER NOT NULL,
                            created_at INTEGER NOT NULL,
                            expires_at INTEGER NOT NULL,
                            status TEXT NOT NULL DEFAULT 'ACTIVE',
                            granted_by TEXT,
                            claimed_at INTEGER
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_sc_offers_player_status ON sc_personal_offers(player_uuid, status, expires_at DESC);");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS sc_subscriptions (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            player_uuid TEXT NOT NULL,
                            player_name TEXT NOT NULL,
                            package_id TEXT NOT NULL,
                            package_name TEXT NOT NULL,
                            price_vnd INTEGER NOT NULL,
                            daily_coins TEXT NOT NULL,
                            claimed_days INTEGER NOT NULL DEFAULT 0,
                            last_claim_date TEXT NOT NULL DEFAULT '',
                            status TEXT NOT NULL DEFAULT 'ACTIVE',
                            granted_by TEXT NOT NULL,
                            created_at INTEGER NOT NULL
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_sc_subs_player_status ON sc_subscriptions(player_uuid, status);");
                }
            } catch (SQLException ex) {
                resetBrokenConnection();
                throw ex;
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
                long newDeposited = countsAsDeposit ? saturatingAdd(acc.totalDeposited(), amount) : acc.totalDeposited();
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = balance + ?, total_deposited = ?, updated_at = ? WHERE uuid = ?")) {
                    ps.setString(1, acc.username());
                    ps.setLong(2, amount);
                    ps.setLong(3, newDeposited);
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
                long newDeposited = countsAsDeposit ? saturatingAdd(acc.totalDeposited(), amount) : acc.totalDeposited();
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = balance + ?, total_deposited = ?, updated_at = ? WHERE uuid = ?")) {
                    ps.setString(1, acc.username());
                    ps.setLong(2, amount);
                    ps.setLong(3, newDeposited);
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
                long newSpent = saturatingAdd(acc.totalSpent(), amount);
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = balance - ?, total_spent = ?, updated_at = ? WHERE uuid = ? AND balance >= ?")) {
                    ps.setString(1, acc.username());
                    ps.setLong(2, amount);
                    ps.setLong(3, newSpent);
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
                long newSenderSpent = saturatingAdd(sender.totalSpent(), grossAmount);
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = balance - ?, total_spent = ?, updated_at = ? WHERE uuid = ? AND balance >= ?")) {
                    ps.setString(1, sender.username());
                    ps.setLong(2, grossAmount);
                    ps.setLong(3, newSenderSpent);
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
        if (price <= 0L) {
            return new DealPurchaseResult(DealOutcome.DATABASE_ERROR, 0L);
        }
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
                long newSpent = saturatingAdd(acc.totalSpent(), price);
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = balance - ?, total_spent = ?, updated_at = ? WHERE uuid = ? AND balance >= ?")) {
                    ps.setString(1, acc.username());
                    ps.setLong(2, price);
                    ps.setLong(3, newSpent);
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

    // --- Personal Flash Offers ("Thính Ưu Đãi Riêng") ---

    @Override
    public PersonalOffer createPersonalOffer(
            UUID playerUuid,
            String playerName,
            String templateId,
            String title,
            long priceVnd,
            long coinAmount,
            long createdAt,
            long expiresAt
    ) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            return inTransaction(c, () -> {
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_personal_offers SET status = 'EXPIRED' WHERE player_uuid = ? AND status = 'ACTIVE'")) {
                    ps.setString(1, playerUuid.toString());
                    ps.executeUpdate();
                }
                long newId;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO sc_personal_offers(player_uuid, player_name, template_id, title, price_vnd, coin_amount, created_at, expires_at, status) " +
                                "VALUES(?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE')",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, playerUuid.toString());
                    ps.setString(2, playerName);
                    ps.setString(3, templateId);
                    ps.setString(4, title);
                    ps.setLong(5, priceVnd);
                    ps.setLong(6, coinAmount);
                    ps.setLong(7, createdAt);
                    ps.setLong(8, expiresAt);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        newId = keys.next() ? keys.getLong(1) : 0L;
                    }
                }
                return new PersonalOffer(newId, playerUuid, playerName, templateId, title, priceVnd, coinAmount,
                        createdAt, expiresAt, "ACTIVE", null, null);
            });
        }
    }

    @Override
    public Optional<PersonalOffer> getActivePersonalOffer(UUID playerUuid, long nowMillis) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT * FROM sc_personal_offers WHERE player_uuid = ? AND status = 'ACTIVE' AND expires_at > ? ORDER BY id DESC LIMIT 1")) {
                ps.setString(1, playerUuid.toString());
                ps.setLong(2, nowMillis);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(mapOffer(rs));
                    }
                }
            }
            return Optional.empty();
        }
    }

    @Override
    public Optional<PersonalOffer> getPersonalOfferById(long offerId) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM sc_personal_offers WHERE id = ?")) {
                ps.setLong(1, offerId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(mapOffer(rs));
                    }
                }
            }
            return Optional.empty();
        }
    }

    @Override
    public Long getLastPersonalOfferTime(UUID playerUuid) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT MAX(created_at) FROM sc_personal_offers WHERE player_uuid = ?")) {
                ps.setString(1, playerUuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        long val = rs.getLong(1);
                        return rs.wasNull() ? null : val;
                    }
                }
            }
            return null;
        }
    }

    @Override
    public OfferGrantResult claimPersonalOfferAtomic(
            long offerId,
            UUID playerUuid,
            String playerName,
            String actor,
            String reason,
            long maxBalance,
            long nowMillis
    ) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            return inTransaction(c, () -> {
                PersonalOffer offer = null;
                try (PreparedStatement ps = c.prepareStatement("SELECT * FROM sc_personal_offers WHERE id = ? AND player_uuid = ?")) {
                    ps.setLong(1, offerId);
                    ps.setString(2, playerUuid.toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            offer = mapOffer(rs);
                        }
                    }
                }
                if (offer == null) {
                    return new OfferGrantResult(false, null, 0L, "offer-not-found");
                }
                if ("EXPIRED".equalsIgnoreCase(offer.status())) {
                    return new OfferGrantResult(false, offer, 0L, "offer-expired");
                }
                if (!"ACTIVE".equalsIgnoreCase(offer.status())) {
                    return new OfferGrantResult(false, offer, 0L, "offer-already-claimed");
                }
                if (nowMillis >= offer.expiresAtEpochMillis()) {
                    try (PreparedStatement ps = c.prepareStatement("UPDATE sc_personal_offers SET status = 'EXPIRED' WHERE id = ?")) {
                        ps.setLong(1, offerId);
                        ps.executeUpdate();
                    }
                    return new OfferGrantResult(false, offer, 0L, "offer-expired");
                }
                if (offer.coinAmount() <= 0L) {
                    return new OfferGrantResult(false, offer, 0L, "invalid-amount");
                }

                AccountData acc = ensureAccountLocked(c, playerUuid, playerName, nowMillis);
                if (offer.coinAmount() > maxBalance - acc.balance()) {
                    return new OfferGrantResult(false, offer, acc.balance(), "max-balance-exceeded");
                }

                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_personal_offers SET status = 'CLAIMED', granted_by = ?, claimed_at = ? WHERE id = ? AND status = 'ACTIVE'")) {
                    ps.setString(1, actor);
                    ps.setLong(2, nowMillis);
                    ps.setLong(3, offerId);
                    if (ps.executeUpdate() != 1) {
                        return new OfferGrantResult(false, offer, acc.balance(), "offer-already-claimed");
                    }
                }

                long newBal = acc.balance() + offer.coinAmount();
                long newDeposited = saturatingAdd(acc.totalDeposited(), offer.coinAmount());
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = balance + ?, total_deposited = ?, updated_at = ? WHERE uuid = ?")) {
                    ps.setString(1, acc.username());
                    ps.setLong(2, offer.coinAmount());
                    ps.setLong(3, newDeposited);
                    ps.setLong(4, nowMillis);
                    ps.setString(5, playerUuid.toString());
                    ps.executeUpdate();
                }
                insertTransactionLocked(c, playerUuid, acc.username(), TransactionType.DEPOSIT, offer.coinAmount(), newBal, actor, reason, nowMillis);

                PersonalOffer claimed = new PersonalOffer(
                        offer.id(), offer.playerUuid(), acc.username(), offer.templateId(), offer.title(),
                        offer.priceVnd(), offer.coinAmount(), offer.createdAtEpochMillis(), offer.expiresAtEpochMillis(),
                        "CLAIMED", actor, nowMillis
                );
                return new OfferGrantResult(true, claimed, newBal, null);
            });
        }
    }

    // --- Daily Login Cards (Thẻ Tuần / Thẻ Premium) ---

    @Override
    public SubscriptionGrantResult createSubscriptionAndClaimDay1Atomic(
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
    ) throws SQLException {
        if (dailyCoins == null || dailyCoins.isEmpty()) {
            return new SubscriptionGrantResult(false, null, 0L, 0L, "invalid-amount");
        }
        synchronized (lock) {
            Connection c = conn();
            return inTransaction(c, () -> {
                AccountData acc = ensureAccountLocked(c, playerUuid, playerName, nowMillis);
                long day1 = dailyCoins.get(0);
                if (day1 <= 0L) {
                    return new SubscriptionGrantResult(false, null, 0L, acc.balance(), "invalid-amount");
                }
                if (day1 > maxBalance - acc.balance()) {
                    return new SubscriptionGrantResult(false, null, 0L, acc.balance(), "max-balance-exceeded");
                }
                String serialized = serializeDailyCoins(dailyCoins);
                String status = dailyCoins.size() <= 1 ? "COMPLETED" : "ACTIVE";
                long subId;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO sc_subscriptions(player_uuid, player_name, package_id, package_name, price_vnd, daily_coins, claimed_days, last_claim_date, status, granted_by, created_at) " +
                                "VALUES(?, ?, ?, ?, ?, ?, 1, ?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, playerUuid.toString());
                    ps.setString(2, acc.username());
                    ps.setString(3, packageId);
                    ps.setString(4, packageName);
                    ps.setLong(5, priceVnd);
                    ps.setString(6, serialized);
                    ps.setString(7, todayYmd);
                    ps.setString(8, status);
                    ps.setString(9, actor);
                    ps.setLong(10, nowMillis);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        subId = keys.next() ? keys.getLong(1) : 0L;
                    }
                }
                long newBal = acc.balance() + day1;
                long newDeposited = saturatingAdd(acc.totalDeposited(), day1);
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sc_accounts SET username = ?, balance = balance + ?, total_deposited = ?, updated_at = ? WHERE uuid = ?")) {
                    ps.setString(1, acc.username());
                    ps.setLong(2, day1);
                    ps.setLong(3, newDeposited);
                    ps.setLong(4, nowMillis);
                    ps.setString(5, playerUuid.toString());
                    ps.executeUpdate();
                }
                insertTransactionLocked(c, playerUuid, acc.username(), TransactionType.DEPOSIT, day1, newBal, actor, reasonDay1, nowMillis);

                DailySubscription sub = new DailySubscription(
                        subId, playerUuid, acc.username(), packageId, packageName, priceVnd,
                        List.copyOf(dailyCoins), 1, todayYmd, status, actor, nowMillis
                );
                return new SubscriptionGrantResult(true, sub, day1, newBal, null);
            });
        }
    }

    @Override
    public List<DailySubscription> getActiveSubscriptions(UUID playerUuid) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            List<DailySubscription> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT * FROM sc_subscriptions WHERE player_uuid = ? AND status = 'ACTIVE' ORDER BY created_at DESC")) {
                ps.setString(1, playerUuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(mapSubscription(rs));
                    }
                }
            }
            return out;
        }
    }

    @Override
    public List<DailyClaimResult> claimDueSubscriptionsAtomic(
            UUID playerUuid,
            String playerName,
            String todayYmd,
            long maxBalance,
            long nowMillis
    ) throws SQLException {
        synchronized (lock) {
            Connection c = conn();
            return inTransaction(c, () -> {
                List<DailySubscription> active = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT * FROM sc_subscriptions WHERE player_uuid = ? AND status = 'ACTIVE' ORDER BY id ASC")) {
                    ps.setString(1, playerUuid.toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            active.add(mapSubscription(rs));
                        }
                    }
                }
                if (active.isEmpty()) {
                    return List.of();
                }
                AccountData acc = ensureAccountLocked(c, playerUuid, playerName, nowMillis);
                long runningBal = acc.balance();
                List<DailyClaimResult> claimed = new ArrayList<>();

                for (DailySubscription sub : active) {
                    if (!sub.canClaimToday(todayYmd)) {
                        continue;
                    }
                    long coin = sub.nextDayCoin();
                    if (coin <= 0 || coin > maxBalance - runningBal) {
                        continue;
                    }
                    int nextDayNum = sub.claimedDays() + 1;
                    boolean completed = nextDayNum >= sub.totalDays();
                    String newStatus = completed ? "COMPLETED" : "ACTIVE";
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE sc_subscriptions SET player_name = ?, claimed_days = ?, last_claim_date = ?, status = ? WHERE id = ? AND status = 'ACTIVE'")) {
                        ps.setString(1, acc.username());
                        ps.setInt(2, nextDayNum);
                        ps.setString(3, todayYmd);
                        ps.setString(4, newStatus);
                        ps.setLong(5, sub.id());
                        if (ps.executeUpdate() != 1) {
                            continue;
                        }
                    }
                    long addedSoFar = (runningBal - acc.balance()) + coin;
                    long newDeposited = saturatingAdd(acc.totalDeposited(), addedSoFar);
                    runningBal += coin;
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE sc_accounts SET username = ?, balance = balance + ?, total_deposited = ?, updated_at = ? WHERE uuid = ?")) {
                        ps.setString(1, acc.username());
                        ps.setLong(2, coin);
                        ps.setLong(3, newDeposited);
                        ps.setLong(4, nowMillis);
                        ps.setString(5, playerUuid.toString());
                        ps.executeUpdate();
                    }
                    String reason = sub.packageName() + " (Ngày " + nextDayNum + "/" + sub.totalDays() + ")";
                    insertTransactionLocked(c, playerUuid, acc.username(), TransactionType.DEPOSIT, coin, runningBal, "SYSTEM", reason, nowMillis);
                    claimed.add(new DailyClaimResult(sub.packageName(), nextDayNum, sub.totalDays(), coin, runningBal, completed));
                }
                return claimed;
            });
        }
    }

    // --- Internal Helpers (caller must hold `lock`) ---

    @FunctionalInterface
    private interface SqlWork<T> {
        T run() throws SQLException;
    }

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
            } catch (SQLException rbEx) {
                ex.addSuppressed(rbEx);
                resetBrokenConnection();
            }
            throw ex;
        }
    }

    private void resetBrokenConnection() {
        if (this.connection != null) {
            try {
                this.connection.close();
            } catch (SQLException ignored) {
            }
            this.connection = null;
        }
    }

    public static long saturatingAdd(long a, long b) {
        if (b <= 0L) {
            return a;
        }
        return (a > Long.MAX_VALUE - b) ? Long.MAX_VALUE : a + b;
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

    private static PersonalOffer mapOffer(ResultSet rs) throws SQLException {
        long claimedVal = rs.getLong("claimed_at");
        Long claimedAt = rs.wasNull() ? null : claimedVal;
        return new PersonalOffer(
                rs.getLong("id"),
                UUID.fromString(rs.getString("player_uuid")),
                rs.getString("player_name"),
                rs.getString("template_id"),
                rs.getString("title"),
                rs.getLong("price_vnd"),
                rs.getLong("coin_amount"),
                rs.getLong("created_at"),
                rs.getLong("expires_at"),
                rs.getString("status"),
                rs.getString("granted_by"),
                claimedAt
        );
    }

    private static DailySubscription mapSubscription(ResultSet rs) throws SQLException {
        return new DailySubscription(
                rs.getLong("id"),
                UUID.fromString(rs.getString("player_uuid")),
                rs.getString("player_name"),
                rs.getString("package_id"),
                rs.getString("package_name"),
                rs.getLong("price_vnd"),
                parseDailyCoins(rs.getString("daily_coins")),
                rs.getInt("claimed_days"),
                rs.getString("last_claim_date"),
                rs.getString("status"),
                rs.getString("granted_by"),
                rs.getLong("created_at")
        );
    }

    private static String serializeDailyCoins(List<Long> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    private static List<Long> parseDailyCoins(String raw) {
        List<Long> out = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return out;
        }
        for (String part : raw.split(",")) {
            try {
                long v = Long.parseLong(part.trim());
                if (v > 0) out.add(v);
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }
}
