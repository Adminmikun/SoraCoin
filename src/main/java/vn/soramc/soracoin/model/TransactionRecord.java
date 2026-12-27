package vn.soramc.soracoin.model;

import java.util.UUID;

public record TransactionRecord(
        long id,
        UUID uuid,
        String username,
        TransactionType type,
        long amount,
        long balanceAfter,
        String actor,
        String reason,
        long createdAtEpochMillis
) {
}
