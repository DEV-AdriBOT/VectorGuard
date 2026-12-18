package dev.vectorguard.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.Map;

/** Marks a VectorGuard menu and remembers what each clickable slot stands for. */
public final class VectorGuardGuiHolder implements InventoryHolder {
    private final GuiType type;
    private final Map<Integer, String> slotMap;
    private final String context;
    private final int page;
    private Inventory inventory;

    public VectorGuardGuiHolder(GuiType type, Map<Integer, String> slotMap, String context) {
        this(type, slotMap, context, 0);
    }

    public VectorGuardGuiHolder(GuiType type, Map<Integer, String> slotMap, String context, int page) {
        this.type = type;
        this.slotMap = slotMap;
        this.context = context;
        this.page = page;
    }

    public GuiType getType() {
        return type;
    }

    public Map<Integer, String> getSlotMap() {
        return slotMap;
    }

    public String getContext() {
        return context;
    }

    public int getPage() {
        return page;
    }

    public void bindInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
