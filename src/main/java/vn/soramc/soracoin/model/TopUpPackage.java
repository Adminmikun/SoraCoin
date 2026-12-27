package vn.soramc.soracoin.model;

import org.bukkit.Material;

import java.util.List;

public record TopUpPackage(
        String id,
        int slot,
        Material material,
        String displayName,
        long priceVnd,
        long instantCoins,
        List<Long> dailyCoins,
        List<String> lore,
        String playerCommand,
        List<String> chatLines
) {
    public boolean isDailyCard() {
        return dailyCoins != null && !dailyCoins.isEmpty();
    }

    public int totalDays() {
        return isDailyCard() ? dailyCoins.size() : 1;
    }

    public long totalCoins() {
        if (!isDailyCard()) {
            return instantCoins;
        }
        long sum = 0L;
        for (Long c : dailyCoins) {
            if (c == null || c <= 0L) {
                continue;
            }
            if (sum > Long.MAX_VALUE - c) {
                return Long.MAX_VALUE;
            }
            sum += c;
        }
        return sum;
    }
}
