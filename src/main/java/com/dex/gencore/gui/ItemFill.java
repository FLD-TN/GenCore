package com.dex.gencore.gui;

import org.bukkit.inventory.ItemStack;

/** Fills every slot of a menu with a filler first. */
final class ItemFill {

    private ItemFill() {
    }

    static void fill(Gui gui, ItemStack filler, int rows) {
        for (int i = 0; i < rows * 9; i++) gui.set(i, filler, null);
    }
}
