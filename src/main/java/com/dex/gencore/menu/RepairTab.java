package com.dex.gencore.menu;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.config.Types;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code repair}: generator items of the inventory that lost durability. Click one (here or in the inventory) to
 * repair it fully; "Sửa tất cả" needs two shift + left clicks within 10 seconds.
 */
public final class RepairTab implements MenuTab {

    private final GenCorePlugin plugin;
    private final Map<UUID, Long> confirmAll = new HashMap<>();

    public RepairTab(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    public String id() {
        return "repair";
    }

    @Override
    public ItemStack icon(Player viewer) {
        return Icons.of(gui(), "tabs.repair", Material.ANVIL,
                "percent", Numbers.format(plugin.settings().repairPercent() * 100));
    }

    @Override
    public String title(Player viewer) {
        return gui().str("tabs.repair.title", "Sửa Generators");
    }

    /** Slots of the storage holding damaged generator items. */
    private List<Integer> damaged(Player p) {
        List<Integer> out = new ArrayList<>();
        ItemStack[] items = p.getInventory().getStorageContents();
        for (int i = 0; i < items.length; i++) if (missing(items[i]) > 0) out.add(i);
        return out;
    }

    /** Durability points an item misses (0 for anything else). */
    private int missing(ItemStack item) {
        if (!plugin.items().is(item, GenItems.Kind.GENERATOR)) return 0;
        Types.Generator g = plugin.types().generator(plugin.items().id(item));
        return g == null ? 0 : Math.max(0, g.durability() - plugin.items().durability(item));
    }

    private double cost(ItemStack item) {
        Types.Generator g = plugin.types().generator(plugin.items().id(item));
        return g == null ? 0 : plugin.genService().repairCost(g, missing(item)) * item.getAmount();
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
        List<Integer> slots = damaged(viewer);
        ItemStack[] items = viewer.getInventory().getStorageContents();
        double total = 0;
        var l = com.dex.gencore.gui.Layout.tab(gui(), "repair");
        int[] cells = l.all('O');
        if (slots.isEmpty()) pane.content(l.middle('O'), Icons.of(gui(), "repair.empty", Material.LIME_DYE), null);
        for (int i = 0; i < slots.size() && i < cells.length; i++) {
            int slot = slots.get(i);
            ItemStack item = items[slot];
            double cost = cost(item);
            total += cost;
            List<String> lore = new ArrayList<>(Text.fill(gui().list("repair.item-lore"),
                    "durability", plugin.items().durability(item), "missing", missing(item),
                    "cost", Numbers.money(cost)));
            pane.content(cells[i], Icons.withLore(item, null, lore), click -> {
                if (click == ClickType.LEFT) repair(viewer, slot, pane);
            });
        }
        for (int i = cells.length; i < slots.size(); i++) total += cost(items[slots.get(i)]);
        double sum = total;
        pane.footer(1, Icons.of(gui(), "repair.all", Material.ANVIL, "cost", Numbers.money(sum),
                "count", slots.size()), click -> {
            if (click != ClickType.SHIFT_LEFT || slots.isEmpty()) return;
            long now = System.currentTimeMillis();
            Long until = confirmAll.get(viewer.getUniqueId());
            if (until == null || until < now) {
                confirmAll.put(viewer.getUniqueId(), now + 10_000);
                plugin.messages().send(viewer, "repair-all-confirm", "cost", Numbers.money(sum));
                return;
            }
            confirmAll.remove(viewer.getUniqueId());
            repairAll(viewer, pane);
        });
    }

    @Override
    public void clickInventory(Player viewer, int slot, ItemStack item, ClickType click, Pane pane) {
        if (click == ClickType.LEFT && missing(item) > 0 && slot < viewer.getInventory().getStorageContents().length) {
            repair(viewer, slot, pane);
        }
    }

    @Override
    public void left(Player viewer) {
        confirmAll.remove(viewer.getUniqueId());
    }

    private void repair(Player p, int slot, Pane pane) {
        if (plugin.denyInCombat(p)) return;
        PlayerInventory inv = p.getInventory();
        ItemStack item = inv.getItem(slot);
        if (missing(item) <= 0) return;
        double cost = cost(item);
        if (!plugin.money().take(p, cost)) {
            plugin.messages().send(p, "not-enough-money", "price", Numbers.money(cost),
                    "balance", Numbers.money(plugin.money().balance(p)));
            plugin.sounds().error(p);
            return;
        }
        inv.setItem(slot, repaired(item));
        plugin.messages().send(p, "repaired", "count", item.getAmount(), "cost", Numbers.money(cost));
        plugin.sounds().success(p);
        pane.redraw();
    }

    private ItemStack repaired(ItemStack item) {
        Types.Generator g = plugin.types().generator(plugin.items().id(item));
        ItemStack fixed = plugin.items().generator(g, g.durability());
        fixed.setAmount(item.getAmount());
        return fixed;
    }

    private void repairAll(Player p, Pane pane) {
        if (plugin.denyInCombat(p)) return;
        List<Integer> slots = damaged(p);
        PlayerInventory inv = p.getInventory();
        double total = 0;
        for (int s : slots) total += cost(inv.getItem(s));
        if (!plugin.money().take(p, total)) {
            plugin.messages().send(p, "not-enough-money", "price", Numbers.money(total),
                    "balance", Numbers.money(plugin.money().balance(p)));
            plugin.sounds().error(p);
            return;
        }
        int count = 0;
        for (int s : slots) {
            ItemStack it = inv.getItem(s);
            count += it.getAmount();
            inv.setItem(s, repaired(it));
        }
        plugin.messages().send(p, "repaired", "count", count, "cost", Numbers.money(total));
        plugin.sounds().success(p);
        pane.redraw();
    }
}
