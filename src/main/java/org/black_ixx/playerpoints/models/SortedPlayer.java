package org.black_ixx.playerpoints.models;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.UUID;

/**
 * Compatibility leaderboard model matching PlayerPoints v3 SortedPlayer.
 */
public class SortedPlayer implements Comparable<SortedPlayer> {
    private final UUID uuid;
    private final String username;
    private final int points;

    public SortedPlayer(UUID uuid, String username, int points) {
        this.uuid = uuid;
        this.username = username == null ? "Unknown" : username;
        this.points = points;
    }

    public UUID getUniqueId() {
        return uuid;
    }

    public String getUsername() {
        return username;
    }

    public int getPoints() {
        return points;
    }

    @Override
    public int compareTo(@NotNull SortedPlayer other) {
        int cmp = Integer.compare(other.points, this.points);
        if (cmp != 0) {
            return cmp;
        }
        return this.username.compareToIgnoreCase(other.username);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SortedPlayer that)) return false;
        return points == that.points && Objects.equals(uuid, that.uuid);
    }

    @Override
    public int hashCode() {
        return Objects.hash(uuid, points);
    }
}
