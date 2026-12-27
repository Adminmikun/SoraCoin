package vn.soramc.soracoin.model;

import java.util.UUID;

public record TopEntry(
        int rank,
        UUID uuid,
        String username,
        long amount
) {
}
