package com.dex.gencore.menu;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Types;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import com.dex.gencore.world.GenStorage;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** {@code gen-storage}: generators returned by the weekly map reset; click to take one out. */
public final class StorageTab implements MenuTab {

    private final GenCorePlugin plugin;

    public StorageTab(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return "gen-storage";
    }

    @Override
    public ItemStack icon(Player viewer) {
        return Icons.of(plugin.gui(), "tabs.gen-storage", Material.BARREL,
                "count", plugin.genStorage().count(viewer.getUniqueId()));
    }

    @Override
    public String title(Player viewer) {
        return plugin.gui().str("tabs.gen-storage.title", "Kho Generators");
    }

    @Override
    public int pages(Player viewer) {
        int per = Math.max(1, com.dex.gencore.gui.Layout.tab(plugin.gui(), "gen-storage").count('O'));
        return Math.max(1, (plugin.genStorage().of(viewer.getUniqueId()).size() + per - 1) / per);
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
        List<GenStorage.Entry> all = plugin.genStorage().of(viewer.getUniqueId());
        var l = com.dex.gencore.gui.Layout.tab(plugin.gui(), "gen-storage");
        int[] cells = l.all('O');
        if (all.isEmpty()) pane.content(l.middle('O'), Icons.of(plugin.gui(), "gen-storage.empty", Material.BARRIER), null);
        for (int i = 0; i < cells.length; i++) {
            int index = page * cells.length + i;
            if (index >= all.size()) break;
            GenStorage.Entry e = all.get(index);
            Types.Generator type = plugin.types().generator(e.type());
            if (type == null) continue;
            List<String> lore = new ArrayList<>(Text.fill(plugin.gui().list("gen-storage.lore"),
                    "income", Numbers.money(type.income()), "durability", e.durability(),
                    "max_durability", type.durability(), "count", e.count()));
            ItemStack icon = Icons.of(type.block(), type.name(), lore);
            icon.setAmount(Math.min(64, Math.max(1, e.count())));
            pane.content(cells[i], icon, click -> {
                if (click != ClickType.LEFT) return;
                if (viewer.getInventory().firstEmpty() < 0) {
                    plugin.messages().send(viewer, "inventory-full");
                    return;
                }
                if (!plugin.genStorage().takeOne(viewer.getUniqueId(), e.type(), e.durability())) return;
                viewer.getInventory().addItem(plugin.items().generator(type, e.durability()));
                plugin.sounds().click(viewer);
                pane.redraw();
            });
        }
    }
}
