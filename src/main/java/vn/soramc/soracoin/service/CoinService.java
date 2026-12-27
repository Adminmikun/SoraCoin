package vn.soramc.soracoin.service;

import vn.soramc.soracoin.SoraCoinPlugin;
import vn.soramc.soracoin.config.ConfigManager;
import vn.soramc.soracoin.hook.DiscordWebhookLogger;
import vn.soramc.soracoin.model.AccountData;
import vn.soramc.soracoin.model.TopEntry;
import vn.soramc.soracoin.model.TransactionRecord;
import vn.soramc.soracoin.model.TransactionType;
import vn.soramc.soracoin.storage.StorageProvider;
import vn.soramc.soracoin.util.TextUtil;
import vn.soramc.soracoin.util.TimeUtil;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class CoinService {
    private final SoraCoinPlugin plugin;
    private final ConfigManager config;
    private final StorageProvider storage;
    private final DiscordWebhookLogger webhook;
    private final ExecutorService dbExecutor;

    private final Object cacheLock = new Object();
    private final Map<UUID, AccountData> cache = new ConcurrentHashMap<>();
    private final Set<UUID> onlineUsers = ConcurrentHashMap.newKeySet();
    private volatile List<TopEntry> topBalanceCache = Collections.emptyList();
    private volatile List<TopEntry> topDepositedCache = Collections.emptyList();

    public CoinService(
            SoraCoinPlugin plugin,
            ConfigManager config,
            StorageProvider storage,
            DiscordWebhookLogger webhook
    ) {
        this.plugin = plugin;
        this.config = config;
        this.storage = storage;
        this.webhook = webhook;
        this.dbExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "SoraCoin-DB");
            t.setDaemon(true);
            return t;
        });
    }

    public ExecutorService executor() {
        return dbExecutor;
    }

    public StorageProvider storage() {
        return storage;
    }

    public void shutdown() {
        dbExecutor.shutdown();
        try {
            if (!dbExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                dbExecutor.shutdownNow();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            dbExecutor.shutdownNow();
        }
    }

    public AccountData getCachedAccount(UUID uuid) {
        return cache.getOrDefault(uuid, AccountData.empty(uuid, ""));
    }

    public void putCache(AccountData data) {
        if (data != null) {
            synchronized (cacheLock) {
                cache.put(data.uuid(), data);
            }
        }
    }

    public void putCacheIfPresent(AccountData data) {
        if (data != null) {
            synchronized (cacheLock) {
                if (onlineUsers.contains(data.uuid())) {
                    cache.put(data.uuid(), data);
                }
            }
        }
    }

    public void markOnline(UUID uuid) {
        if (uuid != null) {
            synchronized (cacheLock) {
                onlineUsers.add(uuid);
            }
        }
    }

    public void evictCache(UUID uuid) {
        if (uuid != null) {
            synchronized (cacheLock) {
                onlineUsers.remove(uuid);
                cache.remove(uuid);
            }
        }
    }

    public List<TopEntry> getCachedTopBalance() {
        return topBalanceCache;
    }

    public List<TopEntry> getCachedTopDeposited() {
        return topDepositedCache;
    }

    public CompletableFuture<Void> refreshLeaderboardsAsync() {
        return CompletableFuture.runAsync(() -> {
            try {
                topBalanceCache = List.copyOf(storage.getTopBalance(50));
                topDepositedCache = List.copyOf(storage.getTopDeposited(50));
            } catch (SQLException ex) {
                plugin.getLogger().warning("Failed to refresh leaderboards: " + ex.getMessage());
            }
        }, dbExecutor);
    }

    public CompletableFuture<AccountData> loadAccountAsync(UUID uuid, String username) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                AccountData data = storage.getOrCreateAccount(uuid, username);
                synchronized (cacheLock) {
                    if (onlineUsers.contains(uuid)) {
                        cache.put(uuid, data);
                    }
                }
                return data;
            } catch (SQLException ex) {
                plugin.getLogger().severe("Failed to load account " + uuid + ": " + ex.getMessage());
                return AccountData.empty(uuid, username);
            }
        }, dbExecutor);
    }

    public CompletableFuture<AccountData> fetchAccountAsync(UUID uuid, String username) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                AccountData data = storage.getOrCreateAccount(uuid, username);
                synchronized (cacheLock) {
                    if (onlineUsers.contains(uuid)) {
                        cache.put(uuid, data);
                    }
                }
                return data;
            } catch (SQLException ex) {
                plugin.getLogger().severe("Failed to fetch account " + uuid + ": " + ex.getMessage());
                return AccountData.empty(uuid, username);
            }
        }, dbExecutor);
    }

    public CompletableFuture<Optional<AccountData>> findAccountByNameAsync(String username) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return storage.findAccountByName(username);
            } catch (SQLException ex) {
                plugin.getLogger().warning("Failed to lookup account " + username + ": " + ex.getMessage());
                return Optional.empty();
            }
        }, dbExecutor);
    }

    public CompletableFuture<StorageProvider.BalanceMutationResult> giveAsync(
            UUID uuid,
            String username,
            long amount,
            boolean countsAsDeposit,
            String actor,
            String rawReason
    ) {
        return CompletableFuture.supplyAsync(() -> {
            long now = System.currentTimeMillis();
            String template = (rawReason != null && !rawReason.isBlank())
                    ? rawReason
                    : (countsAsDeposit ? config.defaultDepositReason() : config.defaultGiveReason());
            String reason = TimeUtil.expandTimePlaceholders(template, now, config.zoneId());
            TransactionType type = countsAsDeposit ? TransactionType.DEPOSIT : TransactionType.ADMIN_GIVE;

            try {
                StorageProvider.BalanceMutationResult res = storage.give(
                        uuid, username, amount, countsAsDeposit, type, actor, reason, config.maxBalance(), now
                );
                if (res.success()) {
                    storage.findAccountByUuid(uuid).ifPresent(this::putCacheIfPresent);
                    if (config.webhookLogAdminBalance() || amount >= config.largeTransactionThreshold()) {
                        webhook.send(
                                countsAsDeposit ? "Nạp Sora Coin (+Deposit)" : "Admin Cộng Sora Coin",
                                "**Người nhận:** " + username + "\n**Số lượng:** +" + TextUtil.formatNumber(amount)
                                        + " SC\n**Số dư mới:** " + TextUtil.formatNumber(res.newBalance())
                                        + " SC\n**Thực hiện:** " + actor + "\n**Lý do:** " + reason,
                                0x2ECC71
                        );
                    }
                }
                return res;
            } catch (SQLException ex) {
                plugin.getLogger().severe("giveAsync failed: " + ex.getMessage());
                return new StorageProvider.BalanceMutationResult(false, 0L, "database-error");
            }
        }, dbExecutor);
    }

    public CompletableFuture<StorageProvider.BalanceMutationResult> takeAsync(
            UUID uuid,
            String username,
            long amount,
            TransactionType type,
            String actor,
            String rawReason
    ) {
        return CompletableFuture.supplyAsync(() -> {
            long now = System.currentTimeMillis();
            String template = (rawReason != null && !rawReason.isBlank()) ? rawReason : config.defaultTakeReason();
            String reason = TimeUtil.expandTimePlaceholders(template, now, config.zoneId());

            try {
                StorageProvider.BalanceMutationResult res = storage.take(uuid, username, amount, type, actor, reason, now);
                if (res.success()) {
                    storage.findAccountByUuid(uuid).ifPresent(this::putCacheIfPresent);
                    if (config.webhookLogAdminBalance() && type == TransactionType.ADMIN_TAKE) {
                        webhook.send(
                                "Trừ Sora Coin",
                                "**Người chơi:** " + username + "\n**Số lượng:** -" + TextUtil.formatNumber(amount)
                                        + " SC\n**Số dư mới:** " + TextUtil.formatNumber(res.newBalance())
                                        + " SC\n**Thực hiện:** " + actor + "\n**Lý do:** " + reason,
                                0xE74C3C
                        );
                    }
                }
                return res;
            } catch (SQLException ex) {
                plugin.getLogger().severe("takeAsync failed: " + ex.getMessage());
                return new StorageProvider.BalanceMutationResult(false, 0L, "database-error");
            }
        }, dbExecutor);
    }

    public CompletableFuture<StorageProvider.BalanceMutationResult> setAsync(
            UUID uuid,
            String username,
            long newBalance,
            boolean isReset,
            String actor
    ) {
        return CompletableFuture.supplyAsync(() -> {
            long now = System.currentTimeMillis();
            TransactionType type = isReset ? TransactionType.ADMIN_RESET : TransactionType.ADMIN_SET;
            String reason = TimeUtil.expandTimePlaceholders(
                    isReset ? "Admin đặt lại số dư ngày {date} ({time})" : "Admin đặt số dư ngày {date} ({time})",
                    now,
                    config.zoneId()
            );
            try {
                StorageProvider.BalanceMutationResult res = storage.setBalance(uuid, username, newBalance, type, actor, reason, now);
                if (res.success()) {
                    storage.findAccountByUuid(uuid).ifPresent(this::putCacheIfPresent);
                    if (config.webhookLogAdminBalance()) {
                        webhook.send(
                                isReset ? "Reset Sora Coin" : "Đặt Số Dư Sora Coin",
                                "**Người chơi:** " + username + "\n**Số dư mới:** " + TextUtil.formatNumber(res.newBalance())
                                        + " SC\n**Thực hiện:** " + actor,
                                0xF39C12
                        );
                    }
                }
                return res;
            } catch (SQLException ex) {
                plugin.getLogger().severe("setAsync failed: " + ex.getMessage());
                return new StorageProvider.BalanceMutationResult(false, 0L, "database-error");
            }
        }, dbExecutor);
    }

    public CompletableFuture<StorageProvider.PayResult> payAsync(
            UUID fromUuid,
            String fromName,
            UUID toUuid,
            String toName,
            long grossAmount
    ) {
        return CompletableFuture.supplyAsync(() -> {
            long now = System.currentTimeMillis();
            long tax = BigDecimal.valueOf(grossAmount)
                    .multiply(BigDecimal.valueOf(config.payTaxRate()))
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValue();
            long netAmount = grossAmount - tax;
            if (netAmount <= 0) {
                return new StorageProvider.PayResult(false, 0L, 0L, tax, netAmount, "invalid-amount");
            }
            String timeStr = TimeUtil.formatDateTime(now, config.zoneId());
            String reasonOut = "Chuyển cho " + toName + " (" + timeStr + ")";
            String reasonIn = "Nhận từ " + fromName + " (" + timeStr + ")";
            try {
                StorageProvider.PayResult res = storage.pay(
                        fromUuid, fromName, toUuid, toName, grossAmount, netAmount, tax, reasonOut, reasonIn, config.maxBalance(), now
                );
                if (res.success()) {
                    storage.findAccountByUuid(fromUuid).ifPresent(this::putCacheIfPresent);
                    storage.findAccountByUuid(toUuid).ifPresent(this::putCacheIfPresent);
                    if (grossAmount >= config.largeTransactionThreshold()) {
                        webhook.send(
                                "Chuyển Khoản Sora Coin Lớn",
                                "**Người gửi:** " + fromName + "\n**Người nhận:** " + toName
                                        + "\n**Số lượng:** " + TextUtil.formatNumber(grossAmount) + " SC (Thuế: " + tax + " SC)",
                                0x3498DB
                        );
                    }
                }
                return res;
            } catch (SQLException ex) {
                plugin.getLogger().severe("payAsync failed: " + ex.getMessage());
                return new StorageProvider.PayResult(false, 0L, 0L, tax, netAmount, "database-error");
            }
        }, dbExecutor);
    }

    public CompletableFuture<HistoryPage> getHistoryPageAsync(UUID uuid, boolean incoming, int page, int pageSize) {
        int safePageSize = Math.max(1, Math.min(36, pageSize));
        return CompletableFuture.supplyAsync(() -> {
            try {
                int total = storage.countTransactions(uuid, incoming);
                int maxPage = Math.max(1, (int) Math.ceil((double) total / safePageSize));
                int safePage = Math.max(1, Math.min(page, maxPage));
                int offset = (safePage - 1) * safePageSize;
                List<TransactionRecord> records = storage.getTransactions(uuid, incoming, safePageSize, offset);
                return new HistoryPage(records, safePage, maxPage, total);
            } catch (SQLException ex) {
                plugin.getLogger().warning("getHistoryPageAsync failed: " + ex.getMessage());
                return new HistoryPage(Collections.emptyList(), 1, 1, 0);
            }
        }, dbExecutor);
    }

    public CompletableFuture<RankSnapshot> getRankSnapshotAsync(UUID uuid) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                int balRank = storage.getRankByBalance(uuid);
                int depRank = storage.getRankByDeposited(uuid);
                return new RankSnapshot(balRank, depRank);
            } catch (SQLException ex) {
                return new RankSnapshot(-1, -1);
            }
        }, dbExecutor);
    }

    public CompletableFuture<DealCounts> getDealCountsAsync(String dealId, UUID playerUuid) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                int playerCount = storage.getPlayerDealPurchases(dealId, playerUuid);
                int globalCount = storage.getGlobalDealPurchases(dealId);
                return new DealCounts(playerCount, globalCount);
            } catch (SQLException ex) {
                return new DealCounts(0, 0);
            }
        }, dbExecutor);
    }

    public CompletableFuture<StorageProvider.DealPurchaseResult> purchaseDealAsync(
            String dealId,
            String dealDisplayName,
            UUID playerUuid,
            String playerName,
            long price,
            int maxPerPlayer,
            int globalStock
    ) {
        return CompletableFuture.supplyAsync(() -> {
            long now = System.currentTimeMillis();
            String reason = "Mua ưu đãi: " + TextUtil.stripColor(dealDisplayName) + " (" + TimeUtil.formatDateTime(now, config.zoneId()) + ")";
            try {
                StorageProvider.DealPurchaseResult res = storage.purchaseDeal(
                        dealId, playerUuid, playerName, price, maxPerPlayer, globalStock, reason, now
                );
                if (res.outcome() == StorageProvider.DealOutcome.SUCCESS) {
                    storage.findAccountByUuid(playerUuid).ifPresent(this::putCacheIfPresent);
                }
                return res;
            } catch (SQLException ex) {
                plugin.getLogger().severe("purchaseDealAsync failed: " + ex.getMessage());
                return new StorageProvider.DealPurchaseResult(StorageProvider.DealOutcome.DATABASE_ERROR, 0L);
            }
        }, dbExecutor);
    }

    public record HistoryPage(List<TransactionRecord> records, int page, int maxPage, int totalRecords) {
    }

    public record RankSnapshot(int balanceRank, int depositRank) {
    }

    public record DealCounts(int playerBought, int globalBought) {
    }
}
