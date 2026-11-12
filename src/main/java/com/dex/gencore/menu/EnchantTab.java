package com.dex.gencore.menu;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * {@code enchant} (Pika "Select an item..." / "Select an enchantment..."). Slots of the 54-slot menu
 * ({@code gui.yml enchant-menu}): 5 = the item clicked in the inventory, 12-16 / 21-25 = its enchantments
 * ({@code config.yml enchant.items.<type>}: key -> highest level), 29 = help / the chosen enchantment, 30-34 /
 * 39-43 = its levels (bought one after the other; levels above the rank's {@code enchant.tier-max-level} are
 * locked), 48 = remove mode (lowers an enchantment by one level, refund), 49 = armor trims, 50 = repair.
 */
public final class EnchantTab implements MenuTab {

    private static final int ITEM_SLOT = 5;
    private static final int[] ENCHANT_SLOTS = {12, 13, 14, 15, 16, 21, 22, 23, 24, 25};
    private static final int INFO_SLOT = 29;
    private static final int[] LEVEL_SLOTS = {30, 31, 32, 33, 34, 39, 40, 41, 42, 43};
    private static final int REMOVE_SLOT = 48;
    private static final int TRIMS_SLOT = 49;
    private static final int REPAIR_SLOT = 50;

    private final GenCorePlugin plugin;
    private final Map<UUID, Integer> selected = new HashMap<>();
    private final Map<UUID, String> chosen = new HashMap<>();
    private final Set<UUID> removing = new HashSet<>();
    /** config.yml, read when the menu is built (again on /genadmin reload). */
    private final Cfg config;

    public EnchantTab(GenCorePlugin plugin) {
        this.plugin = plugin;
        this.config = Cfg.load(plugin, "config.yml");
    }

    private Cfg gui() {
        return plugin.gui();
    }

    private Cfg cfg() {
        return config;
    }

    @Override
    public String id() {
        return "enchant";
    }

    @Override
    public ItemStack icon(Player viewer) {
        return Icons.of(gui(), "tabs.enchant", Material.ENCHANTED_BOOK, "max", rankCap(viewer));
    }

    @Override
    public String title(Player viewer) {
        return item(viewer) == null ? gui().str("enchant-menu.title-pick", "Select an item...")
                : gui().str("enchant-menu.title-enchant", "Select an enchantment...");
    }

    // ------------------------------------------------------------------ rules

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

    private int rankCap(Player p) {
        return plugin.more().maxEnchantLevel(tier(p));
    }

    private ItemStack item(Player p) {
        Integer slot = selected.get(p.getUniqueId());
        if (slot == null) return null;
        ItemStack it = p.getInventory().getItem(slot);
        return it == null || it.getType().isAir() ? null : it;
    }

    /** Type of an item for {@code enchant.items}: helmet, sword, bow... */
    static String type(Material m) {
        String n = m.name();
        for (String t : new String[]{"HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS", "SWORD", "AXE", "PICKAXE", "SHOVEL",
                "HOE", "SPEAR"}) {
            if (n.endsWith("_" + t)) return t.toLowerCase(Locale.ROOT);
        }
        if (n.equals("TURTLE_HELMET")) return "helmet";
        return n.toLowerCase(Locale.ROOT);
    }

    /** The enchantments offered for an item, in menu order, with their highest level. */
    private Map<Enchantment, Integer> offered(ItemStack item) {
        Map<Enchantment, Integer> out = new java.util.LinkedHashMap<>();
        Cfg list = cfg().section("enchant.items." + type(item.getType()));
        if (list == null) return out;
        for (String key : list.keys()) {
            Enchantment e = enchantment(key);
            if (e != null && out.size() < ENCHANT_SLOTS.length) out.put(e, Math.max(1, list.integer(key, e.getMaxLevel())));
        }
        return out;
    }

    private static Enchantment enchantment(String key) {
        try {
            return Registry.ENCHANTMENT.get(NamespacedKey.minecraft(key.trim().toLowerCase(Locale.ROOT)));
        } catch (Throwable t) {
            return null;
        }
    }

    private double price(Enchantment e, int level) {
        return plugin.more().enchantPrice(e.getKey().getKey(), level);
    }

    private String color(Enchantment e) {
        return gui().str("enchant-menu.enchants." + e.getKey().getKey() + ".color", "&b");
    }

    private String name(Enchantment e) {
        return gui().str("enchant-menu.enchants." + e.getKey().getKey() + ".name", pretty(e.getKey().getKey()));
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(Player viewer, int page, Pane pane) {
        UUID u = viewer.getUniqueId();
        ItemStack item = item(viewer);
        if (item == null) {
            chosen.remove(u);
            removing.remove(u);
            pane.slot(ITEM_SLOT, Icons.of(gui(), "enchant-menu.no-item", Material.ITEM_FRAME), null);
            for (int s : ENCHANT_SLOTS) pane.slot(s, Icons.of(gui(), "enchant-menu.enchant-empty", Material.BOOK), null);
            pane.slot(INFO_SLOT, Icons.of(gui(), "enchant-menu.info-no-item", Material.BOOK), null);
            ItemStack filler = Icons.filler(Icons.material(gui().str("enchant-menu.level-filler", "GRAY_STAINED_GLASS_PANE"),
                    Material.GRAY_STAINED_GLASS_PANE));
            for (int s : LEVEL_SLOTS) pane.slot(s, filler, null);
            pane.slot(REPAIR_SLOT, Icons.of(gui(), "enchant-menu.repair-no-item", Material.ANVIL), null);
            return;
        }
        pane.slot(ITEM_SLOT, selectedItem(item), null);
        Map<Enchantment, Integer> offered = offered(item);
        Enchantment chosenE = chosen.containsKey(u) ? enchantment(chosen.get(u)) : null;
        if (chosenE != null && !offered.containsKey(chosenE)) chosenE = null;
        int i = 0;
        for (Map.Entry<Enchantment, Integer> en : offered.entrySet()) {
            Enchantment e = en.getKey();
            int max = en.getValue();
            Object[] ph = {"name", name(e), "color", color(e), "max", roman(max), "current", roman(item.getEnchantmentLevel(e))};
            List<String> lore = new ArrayList<>(Text.fill(gui().list("enchant-menu.enchant.lore-top"), ph));
            lore.addAll(Text.fill(gui().list("enchant-menu.enchants." + e.getKey().getKey() + ".description"), ph));
            lore.add("");
            lore.addAll(Text.fill(gui().list(removing.contains(u) ? "enchant-menu.enchant.lore-remove"
                    : "enchant-menu.enchant.lore-click"), ph));
            ItemStack book = Icons.of(Material.ENCHANTED_BOOK,
                    Text.fill(gui().str("enchant-menu.enchant.name", "%color%%name% &fI - %max%"), ph), lore);
            if (e.equals(chosenE)) glint(book);
            pane.slot(ENCHANT_SLOTS[i++], book, click -> {
                if (removing.contains(u)) {
                    remove(viewer, e);
                } else {
                    chosen.put(u, e.getKey().getKey());
                    plugin.sounds().click(viewer);
                }
                pane.redraw();
            });
        }
        if (chosenE == null) {
            pane.slot(INFO_SLOT, Icons.of(gui(), "enchant-menu.info-pick", Material.BOOK), null);
            ItemStack empty = Icons.of(gui(), "enchant-menu.level-empty", Material.GRINDSTONE);
            for (int s : LEVEL_SLOTS) pane.slot(s, empty, null);
        } else {
            renderLevels(viewer, item, chosenE, offered.get(chosenE), pane);
        }
        boolean rm = removing.contains(u);
        pane.slot(REMOVE_SLOT, Icons.of(gui(), rm ? "enchant-menu.remove-on" : "enchant-menu.remove",
                Material.GRINDSTONE, "refund", Numbers.format(cfg().num("enchant.remove-refund-percent", 10))), click -> {
            if (!removing.remove(u)) removing.add(u);
            plugin.sounds().click(viewer);
            pane.redraw();
        });
        // Pika: armor trims only for armor pieces
        String t = type(item.getType());
        boolean armor = t.equals("helmet") || t.equals("chestplate") || t.equals("leggings") || t.equals("boots");
        if (armor) pane.slot(TRIMS_SLOT, Icons.of(gui(), "enchant-menu.trims", Material.SMITHING_TABLE), click -> {
            String cmd = cfg().str("enchant.trims-command", "");
            if (cmd.isBlank()) {
                plugin.messages().send(viewer, "enchant-trims-soon");
                return;
            }
            viewer.closeInventory();
            Bukkit.dispatchCommand(viewer, Text.fill(cmd, "player", viewer.getName()));
        });
        int damage = item.getItemMeta() instanceof Damageable d ? d.getDamage() : 0;
        double cost = damage * cfg().num("enchant.repair-cost-per-point", 50);
        pane.slot(REPAIR_SLOT, Icons.of(gui(), damage <= 0 ? "enchant-menu.repair-full" : "enchant-menu.repair",
                Material.ANVIL, "cost", Numbers.money(cost), "damage", damage), click -> {
            if (damage > 0) repair(viewer, cost, pane);
        });
    }

    private void renderLevels(Player viewer, ItemStack item, Enchantment e, int max, Pane pane) {
        int current = item.getEnchantmentLevel(e);
        int cap = rankCap(viewer);
        Enchantment conflict = null;
        for (Enchantment has : item.getEnchantments().keySet()) {
            if (!has.equals(e) && has.conflictsWith(e)) conflict = has;
        }
        Object[] info = {"name", name(e), "color", color(e), "current", current == 0 ? "-" : roman(current),
                "max", roman(max)};
        pane.slot(INFO_SLOT, Icons.of(gui(), "enchant-menu.info-chosen", Material.BOOK, info), null);
        ItemStack empty = Icons.of(gui(), "enchant-menu.level-empty", Material.GRINDSTONE);
        for (int i = 0; i < LEVEL_SLOTS.length; i++) {
            int level = i + 1;
            if (level > max) {
                pane.slot(LEVEL_SLOTS[i], empty, null);
                continue;
            }
            double price = price(e, level);
            String state = level <= current ? "owned" : conflict != null ? "conflict" : level > cap ? "locked"
                    : level == current + 1 ? "buy" : "previous";
            Object[] ph = {"name", name(e), "color", color(e), "level", roman(level), "price", Numbers.money(price),
                    "conflict", conflict == null ? "" : name(conflict)};
            ItemStack icon = Icons.of(gui(), "enchant-menu.level-" + state,
                    state.equals("owned") ? Material.ENCHANTED_BOOK : Material.BOOK, ph);
            int lv = level;
            pane.slot(LEVEL_SLOTS[i], icon, click -> {
                if (click == ClickType.LEFT && lv == item.getEnchantmentLevel(e) + 1 && lv <= rankCap(viewer)) {
                    buy(viewer, e, lv, price, pane);
                }
            });
        }
    }

    private ItemStack selectedItem(ItemStack item) {
        List<String> lore = new ArrayList<>(gui().list("enchant-menu.selected.lore-top"));
        if (item.getEnchantments().isEmpty()) {
            lore.addAll(gui().list("enchant-menu.selected.none"));
        } else {
            for (Map.Entry<Enchantment, Integer> e : item.getEnchantments().entrySet()) {
                lore.add(Text.fill(gui().str("enchant-menu.selected.line", "&7- %color%%name% %level%"),
                        "color", color(e.getKey()), "name", name(e.getKey()), "level", roman(e.getValue())));
            }
        }
        return Icons.withLore(item, null, lore);
    }

    private static void glint(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
    }

    // ------------------------------------------------------------------ actions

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
        plugin.itemStyle().restyle(item);
        plugin.messages().send(p, "enchanted", "enchant", name(e), "level", roman(level), "price", Numbers.money(price));
        plugin.sounds().success(p);
        pane.redraw();
    }

    /** Remove mode: one level down (never below I), part of that level's price back. */
    private void remove(Player p, Enchantment e) {
        ItemStack item = item(p);
        if (item == null) return;
        int level = item.getEnchantmentLevel(e);
        if (level <= 1) {
            plugin.messages().send(p, "enchant-remove-min");
            plugin.sounds().error(p);
            return;
        }
        double refund = price(e, level) * Math.max(0, cfg().num("enchant.remove-refund-percent", 10)) / 100.0;
        item.removeEnchantment(e);
        item.addUnsafeEnchantment(e, level - 1);
        plugin.itemStyle().restyle(item);
        plugin.money().give(p, refund);
        plugin.messages().send(p, "enchant-removed", "enchant", name(e), "level", roman(level - 1),
                "refund", Numbers.money(refund));
        plugin.sounds().success(p);
    }

    private void repair(Player p, double cost, Pane pane) {
        ItemStack item = item(p);
        if (item == null || !(item.getItemMeta() instanceof Damageable d)) return;
        if (!plugin.money().take(p, cost)) {
            plugin.messages().send(p, "not-enough-money", "price", Numbers.money(cost),
                    "balance", Numbers.money(plugin.money().balance(p)));
            plugin.sounds().error(p);
            return;
        }
        d.setDamage(0);
        item.setItemMeta(d);
        plugin.itemStyle().restyle(item);
        plugin.messages().send(p, "enchant-repaired", "price", Numbers.money(cost));
        plugin.sounds().success(p);
        pane.redraw();
    }

    @Override
    public void clickInventory(Player viewer, int slot, ItemStack item, ClickType click, Pane pane) {
        // GenCore items cannot be enchanted, except generator pickaxes
        if (item == null || item.getType().isAir()) return;
        if (plugin.items().kind(item) != null && !plugin.items().is(item, com.dex.gencore.item.GenItems.Kind.PICKAXE)) return;
        if (slot >= viewer.getInventory().getStorageContents().length) return;
        selected.put(viewer.getUniqueId(), slot);
        chosen.remove(viewer.getUniqueId());
        plugin.sounds().click(viewer);
        pane.redraw();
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
        String[] r = {"-", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return n >= 0 && n < r.length ? r[n] : String.valueOf(n);
    }
}
