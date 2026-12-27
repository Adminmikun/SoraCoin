package vn.soramc.soracoin.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

/**
 * Fired synchronously on the Bukkit main thread ONLY AFTER a SoraCoin deposit,
 * package grant, or personal flash offer claim has been committed atomically to SQLite.
 *
 * <p>External plugins such as SoraNap listen to this event to trigger server-wide buffs,
 * lucky money, and donation broadcasts with guaranteed accuracy and zero false-positives.</p>
 */
public final class SoraCoinDepositEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID playerUuid;
    private final String playerName;
    private final long coinsAdded;
    private final long instantCoins;
    private final long priceVnd;
    private final String packageId;
    private final String packageName;
    private final String actor;
    private final String source;
    private final boolean countsAsDeposit;
    private final boolean silent;
    private boolean handledByExternalBroadcast;

    public SoraCoinDepositEvent(
            UUID playerUuid,
            String playerName,
            long coinsAdded,
            long instantCoins,
            long priceVnd,
            String packageId,
            String packageName,
            String actor,
            String source,
            boolean countsAsDeposit,
            boolean silent
    ) {
        super(false);
        this.playerUuid = playerUuid;
        this.playerName = playerName == null ? "" : playerName;
        this.coinsAdded = Math.max(0L, coinsAdded);
        this.instantCoins = Math.max(0L, instantCoins);
        this.priceVnd = Math.max(0L, priceVnd);
        this.packageId = packageId == null ? "" : packageId;
        this.packageName = packageName == null ? "" : packageName;
        this.actor = actor == null ? "CONSOLE" : actor;
        this.source = source == null ? "UNKNOWN" : source;
        this.countsAsDeposit = countsAsDeposit;
        this.silent = silent;
        this.handledByExternalBroadcast = false;
    }

    public UUID getPlayerUuid() {
        return playerUuid;
    }

    public String getPlayerName() {
        return playerName;
    }

    /**
     * Total coins represented by this deposit/package (e.g., 100 SC for Weekly Card,
     * 30 SC for Starter Pack, or the amount given via /coin give).
     */
    public long getCoinsAdded() {
        return coinsAdded;
    }

    /**
     * Coins credited immediately right now (e.g., Day 1 coins for a multi-day login card).
     */
    public long getInstantCoins() {
        return instantCoins;
    }

    /**
     * Real VND price if known (from Top-Up Package or Personal Offer), or 0 if not provided.
     */
    public long getPriceVnd() {
        return priceVnd;
    }

    public String getPackageId() {
        return packageId;
    }

    public String getPackageName() {
        return packageName;
    }

    public String getActor() {
        return actor;
    }

    /**
     * Origin of the transaction: "GIVE", "PACKAGE", "PERSONAL_OFFER", or "API".
     */
    public String getSource() {
        return source;
    }

    public boolean isCountsAsDeposit() {
        return countsAsDeposit;
    }

    public boolean isSilent() {
        return silent;
    }

    /**
     * Returns true if a companion plugin (e.g., SoraNap) already handled the server-wide
     * donation broadcast so SoraCoin should skip its own duplicate broadcast.
     */
    public boolean isHandledByExternalBroadcast() {
        return handledByExternalBroadcast;
    }

    public void setHandledByExternalBroadcast(boolean handledByExternalBroadcast) {
        this.handledByExternalBroadcast = handledByExternalBroadcast;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
