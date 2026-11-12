package com.dex.gencore.menu;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Material;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code enchant}: click an item of your inventory, then buy its enchantments here. The highest level depends on
 * the rank ({@code gencore.enchant.tier.<n>} -> {@code enchant.tier-max-level} in config.yml); vanilla maximums and
 * conflicts are respected.
 */
public final class EnchantTab implements MenuTab {

    private final GenCorePlugin plugin;
    private final Map<UUID, Integer> selected = new HashMap<>();

    public EnchantTab(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    public String id() {
        return "enchant";
    }

    @Override
    public ItemStack icon(Player viewer) {
        return Icons.of(gui(), "tabs.enchant", Material.ENCHANTED_BOOK, "max", maxLevel(viewer));
    }

    @Override
    public String title(Player viewer) {
        return gui().str("tabs.enchant.title", "Phù phép");
    }

    private int tier(Player p) {
        int tier = 0;
        for (PermissionAttachmentInfo i : p.getEffectivePermissions()) {
            if (!i.getValue() || !i.getPermission().startsWith("gencore.enchant.tier.")) continue;
            try {
                tier = Math.max(tier, Integer.parseInt(i.getPermission().substring("gencore.enchant.tier.".length())));
            } catch (NumberFormatException ignored) {
                // not a number
            }
        }
        return tier;
    }

    private int maxLevel(Player p) {
        return plugin.more().maxEnchantLevel(tier(p));
    }

    private ItemStack item(Player p) {
        Integer slot = selected.get(p.getUniqueId());
        if (slot == null) return null;
        ItemStack it = p.getInventory().getItem(slot);
        return it == null || it.getType().isAir() ? null : it;
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
        ItemStack item = item(viewer);
        if (item == null) {
            pane.content(17, Icons.of(gui(), "enchant.pick", Material.BOOK, "max", maxLevel(viewer)), null);
            return;
        }
        pane.content(3, Icons.withLore(item, null, gui().list("enchant.selected-lore")), null);
        List<Enchantment> list = new ArrayList<>();
        for (Enchantment e : Registry.ENCHANTMENT) {
            if (e.isCursed() || !e.canEnchantItem(item)) continue;
            list.add(e);
        }
        list.sort((a, b) -> a.getKey().getKey().compareTo(b.getKey().getKey()));
        int cap = maxLevel(viewer);
        int row = 1;
        for (Enchantment e : list) {
            if (row > 4) break;
            int max = Math.min(e.getMaxLevel(), cap);
            int current = item.getEnchantmentLevel(e);
            boolean conflict = false;
            for (Enchantment has : item.getEnchantments().keySet()) {
                if (!has.equals(e) && has.conflictsWith(e)) conflict = true;
            }
            for (int level = 1; level <= Math.min(max, 6); level++) {
                int index = row * 7 + level;
                if (level > 6) break;
                double price = plugin.more().enchantPrice(e.getKey().getKey(), level);
                String state = level <= current ? "have" : conflict ? "conflict" : "buy";
                int lv = level;
                pane.content(index, Icons.of(gui(), "enchant.level-" + state, Material.ENCHANTED_BOOK,
                        "enchant", name(e), "level", roman(level), "price", Numbers.money(price)), click -> {
                    if (click != ClickType.LEFT || lv <= current) return;
                    buy(viewer, e, lv, price, pane);
                });
            }
            pane.content(row * 7, Icons.of(gui(), "enchant.name", Material.BOOK, "enchant", name(e),
                    "current", current == 0 ? "-" : roman(current), "max", roman(max)), null);
            row++;
        }
    }

    private void buy(Player p, Enchantment e, int level, double price, Pane pane) {
        ItemStack item = item(p);
        if (item == null) return;
        for (Enchantment has : item.getEnchantments().keySet()) {
            if (!has.equals(e) && has.conflictsWith(e)) {
                plugin.messages().send(p, "enchant-conflict", "enchant", name(has));
                plugin.sounds().error(p);
                return;
            }
        }
        if (!plugin.money().take(p, price)) {
            plugin.messages().send(p, "not-enough-money", "price", Numbers.money(price),
                    "balance", Numbers.money(plugin.money().balance(p)));
            plugin.sounds().error(p);
            return;
        }
        item.addUnsafeEnchantment(e, level);
        plugin.messages().send(p, "enchanted", "enchant", name(e), "level", roman(level), "price", Numbers.money(price));
        plugin.sounds().success(p);
        pane.redraw();
    }

    @Override
    public void clickInventory(Player viewer, int slot, ItemStack item, ClickType click, Pane pane) {
        if (item == null || item.getType().isAir() || plugin.items().kind(item) != null) return;
        if (slot >= viewer.getInventory().getStorageContents().length) return;
        selected.put(viewer.getUniqueId(), slot);
        plugin.sounds().click(viewer);
        pane.redraw();
    }

    private String name(Enchantment e) {
        return Text.fill(gui().str("enchant.names." + e.getKey().getKey(), "%key%"), "key",
                pretty(e.getKey().getKey()));
    }

    private static String pretty(String key) {
        StringBuilder sb = new StringBuilder();
        for (String part : key.split("_")) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }

    static String roman(int n) {
        return switch (n) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            case 6 -> "VI";
            default -> String.valueOf(n);
        };
    }
}
