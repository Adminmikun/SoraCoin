package vn.soramc.soracoin.model;

import org.bukkit.Material;

import java.util.List;

public record FlashOfferTemplate(
        String id,
        Material material,
        String displayName,
        long priceVnd,
        long coinAmount,
        int weight,
        List<String> lore
) {
}
