package vn.soramc.soracoin.model;

import java.util.UUID;

public record RedeemCode(
        String code,
        long amount,
        boolean countsAsDeposit,
        String targetPlayerName,
        String note,
        String createdBy,
        long createdAtEpochMillis,
        Long expiresAtEpochMillis,
        CodeStatus status,
        UUID usedByUuid,
        String usedByName,
        Long usedAtEpochMillis
) {
    public boolean isExpired(long nowMillis) {
        return expiresAtEpochMillis != null && nowMillis >= expiresAtEpochMillis;
    }

    public CodeStatus effectiveStatus(long nowMillis) {
        if (status == CodeStatus.ACTIVE && isExpired(nowMillis)) {
            return CodeStatus.EXPIRED;
        }
        return status;
    }
}
