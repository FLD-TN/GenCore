package com.dex.gencore.menu;

import com.dex.gencore.gui.Gui;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

/**
 * A tab of the main menu. It draws into the content area (35 slots: 5 rows x 7 columns) and up to 4 footer slots,
 * in the same open inventory: switching tabs or pages never closes the menu. Other plugins add tabs with
 * {@link com.dex.gencore.api.GenMenuApi}.
 */
public interface MenuTab {

    /**
     * Where a tab draws. {@code index} 0-34 = content (left to right, top to bottom), footer 0-3 (slots 47, 48, 50,
     * 52). {@link #slot} takes a slot of the 54-slot menu (content columns 2-8 of rows 0-4, or a footer slot).
     */
    interface Pane {
        void slot(int slot, ItemStack item, Gui.Handler handler);

        /**
         * "Are you sure?" before {@code action} ({@code type}: buy, upgrade, remove... = texts of gui.yml confirm),
         * then back to this tab. Runs at once when the player turned prompts off in /settings.
         */
        void confirm(String type, String itemName, String cost, Runnable action);

        void content(int index, ItemStack item, Gui.Handler handler);

        void footer(int index, ItemStack item, Gui.Handler handler);

        /** Draws the tab again (after a purchase...). */
        void redraw();

        /** Switches to another tab of the menu by id (e.g. "shop:generators"). */
        void openTab(String tabId);

        /** Shows another page of this tab (tabs drawing their own arrows, see {@link MenuTab#framePaging}). */
        default void page(int page) {
        }

        /** Menus of the tab's own outside the frame (Pika "Remove an enchantment..."). */
        default SubMenus sub() {
            throw new UnsupportedOperationException("no sub menus here");
        }
    }

    /**
     * Leaving the main frame for menus of a tab: {@link #open} shows one (the tab is not left), {@link #back} opens
     * the frame again on this tab, {@link #abandoned} = the player closed them (the tab is left, like closing the frame).
     */
    interface SubMenus {
        void open(Gui gui);

        void back();

        void abandoned();
    }

    int CONTENT = 35;

    String id();

    /** Icon in the left column. */
    ItemStack icon(Player viewer);

    /** Title shown while the tab is open ({@code &} codes; the page is added when there are several). */
    String title(Player viewer);

    /** A title used instead of the configured one (a preview inside the tab); null = normal title. */
    default String overrideTitle(Player viewer) {
        return null;
    }

    /** Pages of content (at least 1). */
    default int pages(Player viewer) {
        return 1;
    }

    void render(Player viewer, int page, Pane pane);

    /**
     * {@code false}: the tab draws its own page arrows inside the content (Pika Team Top: arrow at 26) and turns
     * pages with {@link Pane#page}; the menu still shows "(Page x/y)" in the title.
     */
    default boolean framePaging(Player viewer) {
        return true;
    }

    /**
     * Instead of opening, run something when the tab icon is clicked (commands of other plugins).
     * {@code null} = a normal tab.
     */
    default Runnable direct(Player viewer) {
        return null;
    }

    /**
     * The viewer left this tab (another tab, another group or the menu was closed): give back anything the tab
     * holds (the enchanting item).
     */
    default void left(Player viewer) {
    }

    /** A click on an item of the player's own inventory while this tab is open (enchanting, phase 2). */
    default void clickInventory(Player viewer, int slot, ItemStack item, ClickType click, Pane pane) {
    }
}
