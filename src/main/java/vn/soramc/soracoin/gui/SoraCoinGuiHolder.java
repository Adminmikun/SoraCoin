package vn.soramc.soracoin.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

public final class SoraCoinGuiHolder implements InventoryHolder {
    public enum ViewType {
        MAIN,
        DEPOSIT_HISTORY,
        SPEND_HISTORY,
        TOP_BALANCE,
        TOP_DEPOSIT,
        TOPUP_PACKAGES,
        PROMO_DEALS,
        CONFIRM_DEAL
    }

    private final ViewType viewType;
    private final int page;
    private final String contextId;
    private Inventory inventory;

    public SoraCoinGuiHolder(ViewType viewType, int page, String contextId) {
        this.viewType = viewType;
        this.page = page;
        this.contextId = contextId;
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

    public void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }
}
