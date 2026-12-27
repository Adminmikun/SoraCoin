package vn.soramc.soracoin.service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public final class RateLimitService {
    private final Map<UUID, Deque<Long>> attempts = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lockouts = new ConcurrentHashMap<>();

    public long getRemainingLockoutSeconds(UUID uuid, long nowMillis) {
        Long until = lockouts.get(uuid);
        if (until == null) {
            return 0L;
        }
        if (nowMillis >= until) {
            lockouts.remove(uuid, until);
            return 0L;
        }
        return Math.max(1L, (until - nowMillis + 999L) / 1000L);
    }

    /**
     * Records a failed attempt atomically per UUID. Returns true if this attempt triggered a new lockout.
     */
    public boolean recordFailure(
            UUID uuid,
            long nowMillis,
            int maxAttempts,
            int windowMinutes,
            int lockoutMinutes
    ) {
        long windowMillis = windowMinutes * 60_000L;
        AtomicBoolean lockedNow = new AtomicBoolean(false);
        attempts.compute(uuid, (k, existing) -> {
            Deque<Long> queue = existing != null ? existing : new ArrayDeque<>();
            while (!queue.isEmpty() && nowMillis - queue.peekFirst() > windowMillis) {
                queue.pollFirst();
            }
            queue.addLast(nowMillis);
            if (queue.size() >= maxAttempts) {
                lockouts.put(uuid, nowMillis + lockoutMinutes * 60_000L);
                lockedNow.set(true);
                return null;
            }
            return queue;
        });
        return lockedNow.get();
    }

    public void pruneExpired(long nowMillis, int windowMinutes) {
        lockouts.entrySet().removeIf(entry -> nowMillis >= entry.getValue());
        long windowMillis = windowMinutes * 60_000L;
        for (UUID uuid : attempts.keySet()) {
            attempts.computeIfPresent(uuid, (k, queue) -> {
                while (!queue.isEmpty() && nowMillis - queue.peekFirst() > windowMillis) {
                    queue.pollFirst();
                }
                return queue.isEmpty() ? null : queue;
            });
        }
    }

    public void clear(UUID uuid) {
        attempts.remove(uuid);
        lockouts.remove(uuid);
    }
}
