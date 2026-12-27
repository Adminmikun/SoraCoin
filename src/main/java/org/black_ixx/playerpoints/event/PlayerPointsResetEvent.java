package org.black_ixx.playerpoints.event;

import java.util.UUID;

/**
 * Compatibility event fired when a player's points are reset via PlayerPointsAPI.
 */
public class PlayerPointsResetEvent extends PlayerPointsChangeEvent {
    public PlayerPointsResetEvent(UUID playerId) {
        super(playerId, 0);
    }
}
