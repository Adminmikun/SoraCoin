package vn.soramc.soracoin.model;

import java.util.UUID;

public record AccountData(
        UUID uuid,
        String username,
        long balance,
        long totalDeposited,
        long totalSpent,
        long updatedAtEpochMillis
) {
    public static AccountData empty(UUID uuid, String username) {
        return new AccountData(uuid, username, 0L, 0L, 0L, System.currentTimeMillis());
    }
}
