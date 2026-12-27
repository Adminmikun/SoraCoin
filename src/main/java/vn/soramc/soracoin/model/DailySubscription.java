package vn.soramc.soracoin.model;

import java.util.List;
import java.util.UUID;

public record DailySubscription(
        long id,
        UUID playerUuid,
        String playerName,
        String packageId,
        String packageName,
        long priceVnd,
        List<Long> dailyCoins,
        int claimedDays,
        String lastClaimDate,
        String status,
        String grantedBy,
        long createdAtEpochMillis
) {
    public int totalDays() {
        return dailyCoins.size();
    }

    public long totalCoins() {
        long sum = 0L;
        for (Long c : dailyCoins) {
            if (c == null || c <= 0L) {
                continue;
            }
            sum = (sum > Long.MAX_VALUE - c) ? Long.MAX_VALUE : sum + c;
        }
        return sum;
    }

    public long nextDayCoin() {
        if (claimedDays < 0 || claimedDays >= dailyCoins.size()) {
            return 0L;
        }
        return dailyCoins.get(claimedDays);
    }

    public boolean canClaimToday(String todayYmd) {
        if (!"ACTIVE".equalsIgnoreCase(status) || claimedDays >= dailyCoins.size() || todayYmd == null || todayYmd.isEmpty()) {
            return false;
        }
        return lastClaimDate == null || lastClaimDate.isEmpty() || todayYmd.compareTo(lastClaimDate) > 0;
    }
}
