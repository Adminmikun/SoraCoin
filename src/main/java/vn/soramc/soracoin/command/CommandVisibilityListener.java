package vn.soramc.soracoin.command;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandSendEvent;

import java.util.Locale;

/**
 * Layer 1 command hiding: removes /coin and /soracoin (and namespaced variants)
 * from the client's Brigadier command tree if the player lacks soracoin.use.
 */
public final class CommandVisibilityListener implements Listener {

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCommandSend(PlayerCommandSendEvent event) {
        Player player = event.getPlayer();
        if (!player.hasPermission("soracoin.use")) {
            event.getCommands().removeIf(cmd -> {
                String lower = cmd.toLowerCase(Locale.ROOT);
                return lower.equals("coin")
                        || lower.equals("soracoin")
                        || lower.equals("points")
                        || lower.equals("playerpoints")
                        || lower.equals("soracoin:coin")
                        || lower.equals("soracoin:soracoin")
                        || lower.equals("soracoin:points")
                        || lower.equals("soracoin:playerpoints");
            });
        }
    }
}
