package vn.soramc.soracoin.model;

import java.util.UUID;

public record PersonalOffer(
        long id,
        UUID playerUuid,
        String playerName,
        String templateId,
        String title,
        long priceVnd,
        long coinAmount,
        long createdAtEpochMillis,
        long expiresAtEpochMillis,
        String status,
        String grantedBy,
        Long claimedAtEpochMillis
) {
    public boolean isActiveAt(long nowMillis) {
        return "ACTIVE".equalsIgnoreCase(status) && nowMillis < expiresAtEpochMillis;
    }

    public long remainingMillis(long nowMillis) {
        return Math.max(0L, expiresAtEpochMillis - nowMillis);
    }
}
