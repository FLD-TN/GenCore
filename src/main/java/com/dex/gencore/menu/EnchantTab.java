package com.dex.gencore.menu;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import com.dex.gencore.util.Tiers;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * {@code enchant} (Pika "Select an item..." / "Select an enchantment..." / "Upgrading X..."). A click on an item of
 * the inventory moves it into the menu (slot 5); it goes back to the inventory when the menu is closed, another tab
 * is opened, slot 5 is clicked or another item is picked - the menu keeps nothing. Slots: 12-16 / 21-25 the item's
 * enchantments (gray panes when none), 29 help / the chosen enchantment, 30-34 / 39-43 its levels (gray bundles
 * before one is chosen; then a pane per level, amount = level: lime owned, yellow next, red locked), 48 remove mode,
 * 49 armor trims (armor only), 50 repair.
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
    /** viewer -> the item placed in the menu (taken out of the inventory). */
    private final Map<UUID, ItemStack> held = new HashMap<>();
    private final Map<UUID, String> chosen = new HashMap<>();
    private final Set<UUID> removing = new HashSet<>();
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
        return Icons.of(gui(), "tabs.enchant", Material.ENCHANTED_BOOK, "max",
                rankCap(viewer) == Integer.MAX_VALUE ? "VI" : roman(rankCap(viewer)));
    }

    @Override
    public String title(Player viewer) {
        UUID u = viewer.getUniqueId();
        if (held.get(u) == null) return gui().str("enchant-menu.title-pick", "Select an item...");
        Enchantment e = chosen.containsKey(u) ? enchantment(chosen.get(u)) : null;
        if (e == null) return gui().str("enchant-menu.title-enchant", "Select an enchantment...");
        return Text.fill(gui().str("enchant-menu.title-upgrading", "Upgrading %name%..."), "name", name(e));
    }

    // ------------------------------------------------------------------ the held item

    private ItemStack item(Player p) {
        return held.get(p.getUniqueId());
    }

    /**
     * Crash safety: the item in the menu is also written to the player's saved data at once (and after every
     * change), so a client crash, a lost connection or a server crash never loses it - it comes back on the next
     * join ({@link #recover}).
     */
    public static final String SAVED_KEY = "enchant-held";

    private void save(Player p) {
        ItemStack it = held.get(p.getUniqueId());
        plugin.profiles().set(p.getUniqueId(), SAVED_KEY, it == null ? null
                : java.util.Base64.getEncoder().encodeToString(it.serializeAsBytes()));
    }

    /** Gives the held item back (inventory, else the mailbox) and forgets the choices. */
    private void giveBack(Player p) {
        UUID u = p.getUniqueId();
        ItemStack it = held.remove(u);
        chosen.remove(u);
        removing.remove(u);
        if (it == null || it.getType().isAir()) return;
        deliver(plugin, p, it);
        plugin.profiles().set(u, SAVED_KEY, null);
    }

    /** Into the inventory; what does not fit goes to the mailbox (never dropped: the player may be leaving). */
    private static void deliver(GenCorePlugin plugin, Player p, ItemStack it) {
        Map<Integer, ItemStack> left = p.getInventory().addItem(it);
        if (left.isEmpty()) return;
        plugin.mailbox().send(p.getUniqueId(), null, plugin.gui().str("enchant-menu.mail-sender", "Enchanting"),
                new ArrayList<>(left.values()));
        plugin.messages().send(p, "enchant-returned-mail");
    }

    /** On join: an item left in the menu by a crash comes back. */
    public static void recover(GenCorePlugin plugin, Player p) {
        String v = plugin.profiles().get(p.getUniqueId(), SAVED_KEY);
        if (v == null || v.isEmpty()) return;
        plugin.profiles().set(p.getUniqueId(), SAVED_KEY, null);
        try {
            ItemStack it = ItemStack.deserializeBytes(java.util.Base64.getDecoder().decode(v));
            deliver(plugin, p, it);
            plugin.messages().send(p, "enchant-recovered");
        } catch (RuntimeException ex) {
            plugin.getLogger().severe("Could not give back the enchanting item of " + p.getName() + ": " + v);
        }
    }

    @Override
    public void left(Player viewer) {
        giveBack(viewer);
    }

    @Override
    public void clickInventory(Player viewer, int slot, ItemStack item, ClickType click, Pane pane) {
        if (item == null || item.getType().isAir()) return;
        // GenCore items cannot be enchanted, except generator pickaxes
        if (plugin.items().kind(item) != null && !plugin.items().is(item, com.dex.gencore.item.GenItems.Kind.PICKAXE)) return;
        if (offered(item).isEmpty()) {
            plugin.messages().send(viewer, "enchant-not-enchantable");
            plugin.sounds().error(viewer);
            return;
        }
        if (slot < 0 || slot >= viewer.getInventory().getSize()) return;
        ItemStack taken = viewer.getInventory().getItem(slot);
        if (taken == null || taken.getType().isAir()) return;
        giveBack(viewer);
        held.put(viewer.getUniqueId(), taken);
        save(viewer);
        viewer.getInventory().setItem(slot, null);
        plugin.sounds().click(viewer);
        pane.redraw();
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

    /** Pika: no rank limit - every level can be bought ({@code enchant.rank-limit: true} brings the limit back). */
    private int rankCap(Player p) {
        if (!cfg().bool("enchant.rank-limit", false)) return Integer.MAX_VALUE;
        return plugin.more().maxEnchantLevel(tier(p));
    }

    /** Type of an item for {@code enchant.items}: helmet, sword, bow... */
    static String type(Material m) {
        String n = m.name();
        for (String t : new String[]{"HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS", "SWORD", "PICKAXE", "AXE", "SHOVEL",
                "HOE", "SPEAR"}) {
            if (n.endsWith("_" + t)) return t.toLowerCase(Locale.ROOT);
        }
        if (n.equals("TURTLE_HELMET")) return "helmet";
        return n.toLowerCase(Locale.ROOT);
    }

    private Map<Enchantment, Integer> offered(ItemStack item) {
        Map<Enchantment, Integer> out = new LinkedHashMap<>();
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

    /** Base price: {@code enchant.prices.<key>} list (level I, II...), else {@code enchant.default-prices}. */
    private double basePrice(Enchantment e, int level) {
        List<String> list = cfg().list("enchant.prices." + e.getKey().getKey());
        if (list.isEmpty()) list = cfg().list("enchant.default-prices");
        if (list.isEmpty()) return plugin.more().enchantPrice(e.getKey().getKey(), level);
        String v = list.get(Math.min(level, list.size()) - 1);
        try {
            return Double.parseDouble(v.trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** Percent off this week ({@code enchant.discount}: week -> percent, highest week not above the current). */
    private double discount() {
        Cfg d = cfg().section("enchant.discount");
        if (d == null) return 0;
        TreeMap<Integer, Double> t = new TreeMap<>();
        for (String k : d.keys()) {
            try {
                t.put(Integer.parseInt(k.trim()), d.num(k, 0));
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        Map.Entry<Integer, Double> e = t.floorEntry(plugin.week().week());
        return e == null ? 0 : Math.max(0, Math.min(100, e.getValue()));
    }

    private double price(Enchantment e, int level) {
        return basePrice(e, level) * (100 - discount()) / 100.0;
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
        ItemStack noEnchant = Icons.filler(Icons.material(gui().str("enchant-menu.enchant-filler",
                "GRAY_STAINED_GLASS_PANE"), Material.GRAY_STAINED_GLASS_PANE));
        ItemStack bundle = Icons.of(gui(), "enchant-menu.level-empty", Material.GRAY_BUNDLE);
        if (item == null) {
            pane.slot(ITEM_SLOT, Icons.of(gui(), "enchant-menu.no-item", Material.ITEM_FRAME), null);
            for (int s : ENCHANT_SLOTS) pane.slot(s, noEnchant, null);
            pane.slot(INFO_SLOT, Icons.of(gui(), "enchant-menu.info-no-item", Material.BOOK), null);
            for (int s : LEVEL_SLOTS) pane.slot(s, bundle, null);
            return;
        }
        pane.slot(ITEM_SLOT, selectedItem(item), click -> {
            giveBack(viewer);
            pane.redraw();
        });
        Map<Enchantment, Integer> offered = offered(item);
        Enchantment chosenE = chosen.containsKey(u) ? enchantment(chosen.get(u)) : null;
        if (chosenE != null && !offered.containsKey(chosenE)) chosenE = null;
        int i = 0;
        for (Map.Entry<Enchantment, Integer> en : offered.entrySet()) {
            Enchantment e = en.getKey();
            Object[] ph = {"name", name(e), "color", color(e), "max", roman(en.getValue())};
            List<String> lore = new ArrayList<>(Text.fill(gui().list("enchant-menu.enchant.lore-top"), ph));
            lore.addAll(Text.fill(gui().list("enchant-menu.enchants." + e.getKey().getKey() + ".description"), ph));
            lore.add("");
            lore.addAll(Text.fill(gui().list(removing.contains(u) ? "enchant-menu.enchant.lore-remove"
                    : "enchant-menu.enchant.lore-click"), ph));
            pane.slot(ENCHANT_SLOTS[i++], Icons.of(Material.ENCHANTED_BOOK,
                    Text.fill(gui().str("enchant-menu.enchant.name", "%color%%name% &fI - %max%"), ph), lore), click -> {
                if (removing.contains(u)) {
                    int lvl = item.getEnchantmentLevel(e);
                    if (lvl > 1) {
                        pane.confirm("remove", color(e) + name(e) + " " + roman(lvl), Numbers.money(
                                price(e, lvl) * Math.max(0, cfg().num("enchant.remove-refund-percent", 10)) / 100.0),
                                () -> remove(viewer, e));
                        return;
                    }
                    remove(viewer, e);
                } else {
                    chosen.put(u, e.getKey().getKey());
                    plugin.sounds().click(viewer);
                }
                pane.redraw();
            });
        }
        for (; i < ENCHANT_SLOTS.length; i++) pane.slot(ENCHANT_SLOTS[i], noEnchant, null);
        if (chosenE == null) {
            pane.slot(INFO_SLOT, Icons.of(gui(), "enchant-menu.info-pick", Material.BOOK), null);
            for (int s : LEVEL_SLOTS) pane.slot(s, bundle, null);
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
        pane.slot(INFO_SLOT, Icons.of(gui(), "enchant-menu.info-chosen", Material.ENCHANTED_BOOK,
                "name", name(e), "color", color(e)), null);
        double off = discount();
        for (int i = 0; i < LEVEL_SLOTS.length && i < max; i++) {
            int level = i + 1;
            double price = price(e, level);
            boolean afford = plugin.money().balance(viewer) >= price;
            String state = level <= current ? "owned" : conflict != null ? "conflict" : level > cap ? "locked"
                    : level == current + 1 ? (afford ? "buy" : "poor") : "previous";
            String priceText = off > 0
                    ? Text.fill(gui().str("enchant-menu.price-discount", "&c&m%base%&r &a%price%"),
                    "base", Numbers.money(basePrice(e, level)), "price", Numbers.money(price))
                    : Text.fill(gui().str("enchant-menu.price", "&a%price%"), "price", Numbers.money(price));
            Object[] ph = {"name", name(e), "color", color(e), "level", roman(level), "price", priceText,
                    "conflict", conflict == null ? "" : name(conflict)};
            Material m = switch (state) {
                case "owned" -> Material.LIME_STAINED_GLASS_PANE;
                case "buy", "poor" -> Material.YELLOW_STAINED_GLASS_PANE;
                default -> Material.RED_STAINED_GLASS_PANE;
            };
            ItemStack icon = Icons.of(gui(), "enchant-menu.level-" + state, m, ph);
            icon.setAmount(level);
            pane.slot(LEVEL_SLOTS[i], icon, click -> {
                if (click == ClickType.LEFT && item.getEnchantmentLevel(e) + 1 == level && level <= rankCap(viewer)) {
                    pane.confirm("upgrade", color(e) + name(e) + " " + roman(level), Numbers.money(price),
                            () -> buy(viewer, e, level, pane));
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
                lore.add(Text.fill(gui().str("enchant-menu.selected.line", "&7| %color%%name% %level%"),
                        "color", color(e.getKey()), "name", name(e.getKey()), "level", e.getValue()));
            }
        }
        lore.addAll(gui().list("enchant-menu.selected.lore-bottom"));
        return Icons.withLore(item, Tiers.color(gui(), item.getType()) + Tiers.pretty(item.getType()), lore);
    }

    // ------------------------------------------------------------------ actions

    private void buy(Player p, Enchantment e, int level, Pane pane) {
        ItemStack item = item(p);
        if (item == null) return;
        for (Enchantment has : item.getEnchantments().keySet()) {
            if (!has.equals(e) && has.conflictsWith(e)) {
                plugin.messages().send(p, "enchant-conflict", "enchant", name(has));
                plugin.sounds().error(p);
                return;
            }
        }
        double price = price(e, level);
        if (!plugin.money().take(p, price)) {
            plugin.messages().send(p, "not-enough-money", "price", Numbers.money(price),
                    "balance", Numbers.money(plugin.money().balance(p)));
            plugin.sounds().error(p);
            return;
        }
        item.addUnsafeEnchantment(e, level);
        plugin.itemStyle().restyle(item);
        save(p);
        plugin.messages().send(p, "enchanted", "enchant", color(e) + name(e), "level", roman(level),
                "price", Numbers.money(price));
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
        save(p);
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
        save(p);
        plugin.messages().send(p, "enchant-repaired", "price", Numbers.money(cost));
        plugin.sounds().success(p);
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
