package com.dex.gencore.gui;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

/** Routes clicks of every {@link Gui}; nothing can be taken out of or put into a menu. */
public final class GuiListener implements Listener {

    /** Marker of GenTutorial's darkened menu slots (focus on one button). */
    private static final org.bukkit.NamespacedKey TUTORIAL_DIM = new org.bukkit.NamespacedKey("gentutorial", "dim");

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof Gui gui)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player)) return;
        if (event.getClickedInventory() == null) return;
        if (event.getClickedInventory() == event.getView().getTopInventory()) {
            // GenTutorial focus: the darkened slots around the button to press do nothing
            org.bukkit.inventory.ItemStack cur = event.getCurrentItem();
            if (cur != null && cur.hasItemMeta() && cur.getItemMeta().getPersistentDataContainer()
                    .has(TUTORIAL_DIM, org.bukkit.persistence.PersistentDataType.BYTE)) return;
            gui.clickTop(event.getSlot(), event.getClick());
        } else {
            gui.clickBottom(event.getSlot(), event.getCurrentItem(), event.getClick());
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof Gui) event.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof Gui gui) gui.closed();
    }
}
