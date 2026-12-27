package org.black_ixx.playerpoints.event;

import org.bukkit.Bukkit;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

/**
 * Compatibility event fired when points are modified via PlayerPointsAPI.
 */
public class PlayerPointsChangeEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID playerId;
    private int change;
    private boolean cancelled;

    public PlayerPointsChangeEvent(UUID playerId, int change) {
        super(!Bukkit.isPrimaryThread());
        this.playerId = playerId;
        this.change = change;
    }

    public UUID getPlayerId() {
        return playerId;
    }

    public int getChange() {
        return change;
    }

    public void setChange(int change) {
        this.change = change;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLERS;
    }

    public static @NotNull HandlerList getHandlerList() {
        return HANDLERS;
    }
}
