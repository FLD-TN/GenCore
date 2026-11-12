package com.dex.gencore.gui;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;

/** A chest menu: every click is cancelled and goes to the handler of the slot. */
public abstract class Gui implements InventoryHolder {

    @FunctionalInterface
    public interface Handler {
        void click(ClickType click);
    }

    protected final Player viewer;
    protected Inventory inventory;
    private final Map<Integer, Handler> handlers = new HashMap<>();

    protected Gui(Player viewer) {
        this.viewer = viewer;
    }

    protected abstract int rows();

    /** A special inventory (hopper...) instead of a chest of {@link #rows()} rows. */
    protected org.bukkit.event.inventory.InventoryType type() {
        return null;
    }

    protected abstract String title();

    /** Fills the slots ({@link #set}). */
    protected abstract void draw();

    public void open() {
        inventory = type() != null
                ? Bukkit.createInventory(this, type(), com.dex.gencore.util.Text.color(title()))
                : Bukkit.createInventory(this, rows() * 9, com.dex.gencore.util.Text.color(title()));
        handlers.clear();
        draw();
        viewer.openInventory(inventory);
    }

    /** Draws again in the same inventory (no close / reopen). */
    public void refresh() {
        if (inventory == null) return;
        inventory.clear();
        handlers.clear();
        draw();
    }

    protected void set(int slot, ItemStack item, Handler handler) {
        if (slot < 0 || slot >= inventory.getSize()) return;
        inventory.setItem(slot, item);
        if (handler != null) handlers.put(slot, handler);
        else handlers.remove(slot);
    }

    void clickTop(int slot, ClickType click) {
        Handler h = handlers.get(slot);
        if (h != null) h.click(click);
    }

    /** A click in the player's own inventory while this menu is open. */
    protected void clickBottom(int slot, ItemStack item, ClickType click) {
    }

    protected void closed() {
    }

    public Player viewer() {
        return viewer;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
