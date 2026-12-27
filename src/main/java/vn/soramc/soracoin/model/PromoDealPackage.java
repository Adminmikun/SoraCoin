package vn.soramc.soracoin.model;

import org.bukkit.Material;

import java.util.List;

public record PromoDealPackage(
        String id,
        int slot,
        Material material,
        String displayName,
        long price,
        int maxPerPlayer,
        int globalStock,
        Long startAtEpochMillis,
        Long endAtEpochMillis,
        List<String> lore,
        List<String> consoleCommands
) {
    public boolean isActiveAt(long nowMillis) {
        if (startAtEpochMillis != null && nowMillis < startAtEpochMillis) {
            return false;
        }
        return endAtEpochMillis == null || nowMillis <= endAtEpochMillis;
    }
}
