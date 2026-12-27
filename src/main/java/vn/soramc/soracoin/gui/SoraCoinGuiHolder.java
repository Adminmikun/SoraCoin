package vn.soramc.soracoin.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public final class SoraCoinGuiHolder implements InventoryHolder {
    public enum ViewType {
        MAIN,
        DEPOSIT_HISTORY,
        SPEND_HISTORY,
        TOP_BALANCE,
        TOP_DEPOSIT,
        TOPUP_PACKAGES,
        PROMO_DEALS,
        CONFIRM_DEAL,
        ADMIN_PLAYER_LIST,
        ADMIN_PLAYER_DETAIL,
        ADMIN_CONFIRM_GRANT
    }

    public record TargetRef(UUID uuid, String name) {
    }

    public record GrantContext(String type, String itemId, UUID targetUuid, String targetName) {
    }

    private final ViewType viewType;
    private final int page;
    private final String contextId;
    private final TargetRef targetRef;
    private final GrantContext grantContext;
    private final Map<Integer, TargetRef> slotTargets;
    private final Map<Integer, String> slotPackages;
    private final AtomicBoolean consumed = new AtomicBoolean(false);
    private Inventory inventory;

    public SoraCoinGuiHolder(ViewType viewType, int page, String contextId) {
        this(viewType, page, contextId, null, null, Collections.emptyMap(), Collections.emptyMap());
    }

    public SoraCoinGuiHolder(
            ViewType viewType,
            int page,
            String contextId,
            TargetRef targetRef,
            GrantContext grantContext,
            Map<Integer, TargetRef> slotTargets,
            Map<Integer, String> slotPackages
    ) {
        this.viewType = viewType;
        this.page = page;
        this.contextId = contextId;
        this.targetRef = targetRef;
        this.grantContext = grantContext;
        this.slotTargets = slotTargets == null ? Collections.emptyMap() : Map.copyOf(slotTargets);
        this.slotPackages = slotPackages == null ? Collections.emptyMap() : Map.copyOf(slotPackages);
    }

    public ViewType viewType() {
        return viewType;
    }

    public int page() {
        return page;
    }

    public String contextId() {
        return contextId;
    }

    public TargetRef targetRef() {
        return targetRef;
    }

    public GrantContext grantContext() {
        return grantContext;
    }

    public TargetRef targetAtSlot(int slot) {
        return slotTargets.get(slot);
    }

    public String packageAtSlot(int slot) {
        return slotPackages.get(slot);
    }

    /**
     * One-shot guard for confirmation GUIs so a confirm window can only execute once.
     */
    public boolean tryConsume() {
        return consumed.compareAndSet(false, true);
    }

    public void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }
}
