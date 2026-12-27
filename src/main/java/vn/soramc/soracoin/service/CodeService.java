package vn.soramc.soracoin.service;

import vn.soramc.soracoin.SoraCoinPlugin;
import vn.soramc.soracoin.config.ConfigManager;
import vn.soramc.soracoin.hook.DiscordWebhookLogger;
import vn.soramc.soracoin.model.CodeStatus;
import vn.soramc.soracoin.model.RedeemCode;
import vn.soramc.soracoin.storage.StorageProvider;
import vn.soramc.soracoin.util.CodeGenerator;
import vn.soramc.soracoin.util.TextUtil;
import vn.soramc.soracoin.util.TimeUtil;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.SQLException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class CodeService {
    private static final DateTimeFormatter EXPORT_TS_FMT = DateTimeFormatter.ofPattern("ddMMyyyy_HHmmss");

    private final SoraCoinPlugin plugin;
    private final ConfigManager config;
    private final CoinService coinService;
    private final RateLimitService rateLimit;
    private final DiscordWebhookLogger webhook;

    public CodeService(
            SoraCoinPlugin plugin,
            ConfigManager config,
            CoinService coinService,
            RateLimitService rateLimit,
            DiscordWebhookLogger webhook
    ) {
        this.plugin = plugin;
        this.config = config;
        this.coinService = coinService;
        this.rateLimit = rateLimit;
        this.webhook = webhook;
    }

    public CompletableFuture<RedeemCode> createSingleCodeAsync(
            long amount,
            boolean countsAsDeposit,
            String targetPlayerName,
            Long expiresAtEpochMillis,
            String note,
            String createdBy
    ) {
        return CompletableFuture.supplyAsync(() -> {
            long now = System.currentTimeMillis();
            String safeNote = (note == null || note.isBlank())
                    ? TimeUtil.expandTimePlaceholders("Tạo ngày {date} ({time})", now, config.zoneId())
                    : note.trim();

            for (int attempt = 0; attempt < 10; attempt++) {
                String generated = CodeGenerator.generate(
                        config.codePrefix(), config.codeSegments(), config.codeSegmentLength()
                );
                RedeemCode code = new RedeemCode(
                        generated, amount, countsAsDeposit,
                        (targetPlayerName == null || targetPlayerName.isBlank()) ? null : targetPlayerName.trim(),
                        safeNote, createdBy, now, expiresAtEpochMillis,
                        CodeStatus.ACTIVE, null, null, null
                );
                try {
                    coinService.storage().createCode(code);
                    if (config.webhookLogCodeCreate()) {
                        String expiryText = expiresAtEpochMillis == null
                                ? "Vĩnh viễn (Không HSD)"
                                : TimeUtil.formatDateTime(expiresAtEpochMillis, config.zoneId());
                        webhook.send(
                                "Tạo Code Nạp 1 Lượt",
                                "**Mã:** `" + generated + "`\n**Mệnh giá:** " + TextUtil.formatNumber(amount)
                                        + " SC\n**Loại:** " + (countsAsDeposit ? "Code Nạp (Tính Top Nạp)" : "Code Tặng (Bonus)")
                                        + "\n**Khóa tên:** " + (code.targetPlayerName() == null ? "Tự do" : code.targetPlayerName())
                                        + "\n**HSD:** " + expiryText
                                        + "\n**Ghi chú:** " + safeNote
                                        + "\n**Tạo bởi:** " + createdBy,
                                0x9B59B6
                        );
                    }
                    return code;
                } catch (SQLException ex) {
                    if (attempt == 9) {
                        throw new RuntimeException("Không thể sinh mã nạp duy nhất: " + ex.getMessage(), ex);
                    }
                }
            }
            throw new IllegalStateException("Unexpected code generation exit");
        }, coinService.executor());
    }

    public CompletableFuture<BatchGenResult> generateBatchCodesAsync(
            int count,
            long amount,
            boolean countsAsDeposit,
            Long expiresAtEpochMillis,
            String note,
            String createdBy
    ) {
        return CompletableFuture.supplyAsync(() -> {
            int safeCount = Math.max(1, Math.min(count, 200));
            long now = System.currentTimeMillis();
            String safeNote = (note == null || note.isBlank())
                    ? TimeUtil.expandTimePlaceholders("Lô mã tạo ngày {date} ({time})", now, config.zoneId())
                    : note.trim();

            List<RedeemCode> created = new ArrayList<>(safeCount);
            for (int i = 0; i < safeCount; i++) {
                for (int attempt = 0; attempt < 10; attempt++) {
                    String generated = CodeGenerator.generate(
                            config.codePrefix(), config.codeSegments(), config.codeSegmentLength()
                    );
                    RedeemCode code = new RedeemCode(
                            generated, amount, countsAsDeposit, null,
                            safeNote, createdBy, now, expiresAtEpochMillis,
                            CodeStatus.ACTIVE, null, null, null
                    );
                    try {
                        coinService.storage().createCode(code);
                        created.add(code);
                        break;
                    } catch (SQLException ex) {
                        if (attempt == 9) {
                            throw new RuntimeException("Lỗi tạo lô mã: " + ex.getMessage(), ex);
                        }
                    }
                }
            }

            File exportDir = new File(plugin.getDataFolder(), "exports");
            if (!exportDir.exists()) {
                exportDir.mkdirs();
            }
            String ts = Instant.ofEpochMilli(now).atZone(config.zoneId()).format(EXPORT_TS_FMT);
            String uniqueSuffix = UUID.randomUUID().toString().substring(0, 4);
            String fileName = "codes_" + ts + "_" + uniqueSuffix + ".txt";
            File exportFile = new File(exportDir, fileName);

            StringBuilder sb = new StringBuilder();
            sb.append("# SoraCoin Batch Export | Created by: ").append(createdBy)
                    .append(" | Amount: ").append(amount).append(" SC")
                    .append(" | Type: ").append(countsAsDeposit ? "DEPOSIT" : "BONUS")
                    .append(" | Expiry: ").append(expiresAtEpochMillis == null ? "NONE" : TimeUtil.formatDateTime(expiresAtEpochMillis, config.zoneId()))
                    .append("\n");
            for (RedeemCode c : created) {
                sb.append(c.code()).append('\n');
            }
            try {
                Files.writeString(exportFile.toPath(), sb.toString(), StandardCharsets.UTF_8);
            } catch (IOException ex) {
                plugin.getLogger().warning("Could not write batch code export file: " + ex.getMessage());
            }

            if (config.webhookLogCodeCreate()) {
                webhook.send(
                        "Tạo Hàng Loạt Code Nạp",
                        "**Số lượng:** " + created.size() + " mã\n**Mệnh giá:** " + TextUtil.formatNumber(amount)
                                + " SC/mã\n**Tạo bởi:** " + createdBy + "\n**File xuất:** `exports/" + fileName + "`",
                        0x9B59B6
                );
            }
            return new BatchGenResult(created, "exports/" + fileName);
        }, coinService.executor());
    }

    public CompletableFuture<RedeemAttemptResult> redeemAsync(UUID playerUuid, String playerName, String rawCode) {
        String normalized = CodeGenerator.normalize(rawCode);
        return CompletableFuture.supplyAsync(() -> {
            long execNow = System.currentTimeMillis();
            // Serialized check inside dbExecutor eliminates TOCTOU burst bypass
            long remainingLock = rateLimit.getRemainingLockoutSeconds(playerUuid, execNow);
            if (remainingLock > 0) {
                return new RedeemAttemptResult(true, remainingLock, null);
            }

            String reason = TimeUtil.expandTimePlaceholders(
                    "Nhập code " + normalized + " ngày {date} ({time})", execNow, config.zoneId()
            );
            try {
                StorageProvider.CodeRedeemResult res = coinService.storage().redeemCode(
                        normalized, playerUuid, playerName, config.maxBalance(), execNow, reason
                );
                if (res.outcome() == StorageProvider.RedeemOutcome.SUCCESS) {
                    rateLimit.clear(playerUuid);
                    coinService.storage().findAccountByUuid(playerUuid).ifPresent(coinService::putCache);
                    if (config.webhookLogCodeRedeem()) {
                        RedeemCode c = res.code();
                        webhook.send(
                                "Nhập Code Nạp Thành Công",
                                "**Người nhập:** " + playerName
                                        + "\n**Mã:** `" + c.code() + "`"
                                        + "\n**Mệnh giá:** +" + TextUtil.formatNumber(c.amount()) + " SC"
                                        + "\n**Số dư mới:** " + TextUtil.formatNumber(res.newBalance()) + " SC"
                                        + "\n**Ghi chú mã:** " + c.note(),
                                0x2ECC71
                        );
                    }
                } else if (res.outcome() == StorageProvider.RedeemOutcome.NOT_FOUND
                        || res.outcome() == StorageProvider.RedeemOutcome.WRONG_TARGET) {
                    boolean newlyLocked = rateLimit.recordFailure(
                            playerUuid,
                            execNow,
                            config.maxFailedCodeAttempts(),
                            config.failedCodeWindowMinutes(),
                            config.codeLockoutMinutes()
                    );
                    if (newlyLocked && config.webhookLogRateLimit()) {
                        webhook.send(
                                "Cảnh Báo Dò Mã Nạp (Brute-Force)",
                                "**Người chơi:** " + playerName + " (`" + playerUuid + "`)\n"
                                        + "Đã nhập sai mã nạp quá " + config.maxFailedCodeAttempts()
                                        + " lần trong " + config.failedCodeWindowMinutes() + " phút. Đã khóa nhập mã "
                                        + config.codeLockoutMinutes() + " phút.",
                                0xE74C3C
                        );
                    }
                }
                return new RedeemAttemptResult(false, 0L, res);
            } catch (SQLException ex) {
                plugin.getLogger().severe("redeemAsync failed: " + ex.getMessage());
                return new RedeemAttemptResult(false, 0L, null);
            }
        }, coinService.executor());
    }

    public CompletableFuture<Optional<RedeemCode>> getCodeInfoAsync(String rawCode) {
        String normalized = CodeGenerator.normalize(rawCode);
        return CompletableFuture.supplyAsync(() -> {
            try {
                return coinService.storage().getCode(normalized);
            } catch (SQLException ex) {
                return Optional.empty();
            }
        }, coinService.executor());
    }

    public CompletableFuture<List<RedeemCode>> listCodesAsync(CodeStatus filter, int limit) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return coinService.storage().listCodes(filter, System.currentTimeMillis(), limit);
            } catch (SQLException ex) {
                return Collections.emptyList();
            }
        }, coinService.executor());
    }

    public CompletableFuture<Boolean> revokeCodeAsync(String rawCode, String actor) {
        String normalized = CodeGenerator.normalize(rawCode);
        return CompletableFuture.supplyAsync(() -> {
            try {
                boolean revoked = coinService.storage().revokeCode(normalized);
                if (revoked && config.webhookLogCodeRevoke()) {
                    webhook.send(
                            "Thu Hồi Code Nạp",
                            "**Mã:** `" + normalized + "`\n**Thu hồi bởi:** " + actor,
                            0xE67E22
                    );
                }
                return revoked;
            } catch (SQLException ex) {
                return false;
            }
        }, coinService.executor());
    }

    public record BatchGenResult(List<RedeemCode> codes, String exportPath) {
    }

    public record RedeemAttemptResult(
            boolean rateLimited,
            long remainingLockSeconds,
            StorageProvider.CodeRedeemResult result
    ) {
    }
}
