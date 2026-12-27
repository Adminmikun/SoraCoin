package vn.soramc.soracoin.model;

import org.bukkit.Material;

import java.util.List;

public record TopUpPackage(
        String id,
        int slot,
        Material material,
        String displayName,
        List<String> lore,
        String playerCommand,
        List<String> chatLines
) {
}
