package com.dex.gencore.menu;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.config.Types;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import com.dex.gencore.world.Generators;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code my-gens}: the generators a player placed, where they are and whether they work. The footer button
 * switches to the repair view (repairing generators of the inventory) and back.
 */
public final class MyGensTab implements MenuTab {

    private final GenCorePlugin plugin;
    private final RepairTab repair;
    private final java.util.Set<java.util.UUID> repairing = new java.util.HashSet<>();

    public MyGensTab(GenCorePlugin plugin) {
        this.plugin = plugin;
        this.repair = new RepairTab(plugin);
    }

    @Override
    public void clickInventory(Player viewer, int slot, ItemStack item, org.bukkit.event.inventory.ClickType click,
                               Pane pane) {
        if (repairing.contains(viewer.getUniqueId())) repair.clickInventory(viewer, slot, item, click, pane);
    }

    private void toggle(Player viewer, Pane pane) {
        if (!repairing.remove(viewer.getUniqueId())) repairing.add(viewer.getUniqueId());
        pane.redraw();
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    public String id() {
        return "my-gens";
    }

    @Override
    public ItemStack icon(Player viewer) {
        return Icons.of(gui(), "tabs.my-gens", Material.FURNACE,
                "count", plugin.gens().countOwnedBy(viewer.getUniqueId()), "limit", plugin.genLimit(viewer));
    }

    @Override
    public String title(Player viewer) {
        if (repairing.contains(viewer.getUniqueId())) return repair.title(viewer);
        return gui().str("tabs.my-gens.title", "Generators của tôi");
    }

    @Override
    public int pages(Player viewer) {
        if (repairing.contains(viewer.getUniqueId())) return repair.pages(viewer);
        int n = plugin.gens().countOwnedBy(viewer.getUniqueId());
        int per = Math.max(1, com.dex.gencore.gui.Layout.tab(gui(), "my-gens").count('O'));
        return Math.max(1, (n + per - 1) / per);
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
        if (repairing.contains(viewer.getUniqueId())) {
            repair.render(viewer, page, pane);
            pane.footer(0, Icons.of(gui(), "my-gens.back", Material.ARROW), click -> toggle(viewer, pane));
            return;
        }
        pane.footer(0, Icons.of(gui(), "my-gens.repair", Material.ANVIL), click -> toggle(viewer, pane));
        List<Generators.Placed> mine = plugin.gens().ownedBy(viewer.getUniqueId());
        var l = com.dex.gencore.gui.Layout.tab(gui(), "my-gens");
        int[] cells = l.all('O');
        if (mine.isEmpty()) {
            pane.content(l.middle('O'), Icons.of(gui(), "my-gens.empty", Material.BARRIER), null);
        }
        for (int i = 0; i < cells.length; i++) {
            int index = page * cells.length + i;
            if (index >= mine.size()) break;
            Generators.Placed g = mine.get(index);
            Types.Generator type = plugin.types().generator(g.type());
            if (type == null) continue;
            boolean active = plugin.rules().active(g.pos(), g.clan());
            List<String> lore = new ArrayList<>(Text.fill(gui().list("my-gens.lore"),
                    "income", Numbers.money(type.income()), "durability", g.durability(),
                    "max_durability", type.durability(), "x", g.pos().x(), "y", g.pos().y(), "z", g.pos().z()));
            lore.add(active ? gui().str("my-gens.working", "&#7CFC9A✔ Đang chạy")
                    : gui().str("my-gens.stopped", "&#FF6B6B✘ Không chạy &7(cube mất lõi)"));
            pane.content(cells[i], Icons.of(type.block(), type.name(), lore), null);
        }
        pane.footer(1, Icons.of(gui(), "my-gens.summary", Material.PAPER,
                "count", mine.size(), "limit", plugin.genLimit(viewer),
                "income", Numbers.money(income(mine))), null);
    }

    private double income(List<Generators.Placed> gens) {
        double sum = 0;
        for (Generators.Placed g : gens) {
            Types.Generator t = plugin.types().generator(g.type());
            if (t != null && plugin.rules().active(g.pos(), g.clan())) sum += t.income();
        }
        return sum;
    }
}
