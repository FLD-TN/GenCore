package com.dex.gencore.menu;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.config.Extras;
import com.dex.gencore.config.Types;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * {@code library} (Pika item browser, {@code /items}): the categories on the top row (2-8: Protection Blocks,
 * Generators, Turrets, Bombs, Totems, Pets, Consumables), a lime pane under the one shown (row 1), its items on
 * 21-25 / 30-34 / 39-43, arrows on 29 / 35. Shows only, nothing is bought here. Texts: gui.yml {@code library}.
 */
public final class LibraryTab implements MenuTab {

    private static final String[] CATEGORIES = {"protection", "generators", "turrets", "bombs", "totems", "pets",
            "consumables"};
    private static final Material[] ICONS = {Material.OBSIDIAN, Material.DIAMOND_BLOCK, Material.ARROW, Material.TNT,
            Material.TOTEM_OF_UNDYING, Material.EGG, Material.GOLDEN_APPLE};
    /** library.layout: C categories (7), M markers under them, O items, < > pages. */
    private com.dex.gencore.gui.Layout layout() {
        return com.dex.gencore.gui.Layout.tab(gui(), "library");
    }

    private final GenCorePlugin plugin;
    private final Map<UUID, Integer> category = new HashMap<>();
    private final Map<UUID, Integer> page = new HashMap<>();
    /** Other plugins add items to a category (pets of a pet plugin...). */
    /** category -> source (plugin) -> items; several plugins can fill one category (GenShop potions + GenEnchant books). */
    private static final Map<String, Map<String, Function<Player, List<ItemStack>>>> EXTRA = new HashMap<>();

    public LibraryTab(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    /** Items another plugin shows in a category ({@code pets}...). */
    public static void extra(String categoryId, Function<Player, List<ItemStack>> items) {
        extra(categoryId, "", items);
    }

    /** Items of one source in a category; {@code null} removes only that source. */
    public static void extra(String categoryId, String source, Function<Player, List<ItemStack>> items) {
        Map<String, Function<Player, List<ItemStack>>> m = EXTRA.computeIfAbsent(categoryId, k -> new java.util.LinkedHashMap<>());
        if (items == null) m.remove(source);
        else m.put(source, items);
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    public String id() {
        return "library";
    }

    @Override
    public ItemStack icon(Player viewer) {
        return Icons.of(gui(), "library.tab", Material.ENDER_CHEST);
    }

    @Override
    public String title(Player viewer) {
        return gui().str("library.title", "Item Library");
    }

    @Override
    public boolean framePaging(Player viewer) {
        return false;
    }

    @Override
    public String overrideTitle(Player viewer) {
        int c = category.getOrDefault(viewer.getUniqueId(), 0);
        String name = Text.plain(gui().str("library.categories." + CATEGORIES[c] + ".title",
                gui().str("library.categories." + CATEGORIES[c] + ".name", CATEGORIES[c])));
        int pages = pages(items(viewer, c).size());
        if (pages <= 1) return name;
        return name + Text.fill(gui().str("library.page-suffix", " (Page %page%/%pages%)"), "page",
                page.getOrDefault(viewer.getUniqueId(), 0) + 1, "pages", pages);
    }

    @Override
    public void left(Player viewer) {
        category.remove(viewer.getUniqueId());
        page.remove(viewer.getUniqueId());
    }

    private int pages(int items) {
        int per = Math.max(1, layout().count('O'));
        return Math.max(1, (items + per - 1) / per);
    }

    @Override
    public void render(Player viewer, int ignored, Pane pane) {
        UUID u = viewer.getUniqueId();
        int c = category.getOrDefault(u, 0);
        ItemStack sep = Icons.filler(Material.GRAY_STAINED_GLASS_PANE);
        ItemStack lit = Icons.filler(Material.LIME_STAINED_GLASS_PANE);
        var l = layout();
        int[] slots = l.all('O');
        for (int i = 0; i < CATEGORIES.length; i++) {
            final int index = i;
            String path = "library.categories." + CATEGORIES[i];
            pane.content(l.slot('C', i), Icons.of(gui(), path, ICONS[i]), click -> {
                category.put(u, index);
                page.put(u, 0);
                plugin.sounds().click(viewer);
                pane.redraw();
            });
            pane.content(l.slot('M', i), i == c ? lit : sep, null);
        }
        List<ItemStack> all = items(viewer, c);
        int pages = pages(all.size());
        int p = Math.max(0, Math.min(page.getOrDefault(u, 0), pages - 1));
        page.put(u, p);
        if (all.isEmpty()) {
            pane.content(l.middle('O'), Icons.of(gui(), "library.empty", Material.BARRIER), null);
        }
        for (int i = 0; i < slots.length; i++) {
            int index = p * slots.length + i;
            if (index >= all.size()) break;
            pane.content(slots[i], all.get(index), null);
        }
        if (p > 0) pane.content(l.slot('<'), Icons.of(gui(), "library.prev", Material.ARROW), click -> {
            page.put(u, p - 1);
            pane.redraw();
        });
        if (p + 1 < pages) pane.content(l.slot('>'), Icons.of(gui(), "library.next", Material.ARROW), click -> {
            page.put(u, p + 1);
            pane.redraw();
        });
    }

    // ------------------------------------------------------------------ the items of a category

    private List<ItemStack> items(Player viewer, int c) {
        List<ItemStack> out = new ArrayList<>();
        switch (CATEGORIES[c]) {
            case "protection" -> {
                for (Types.Protection t : plugin.types().protections()) {
                    out.add(Icons.of(t.material(), t.name(), Text.fill(gui().list(t.showHits()
                                    ? "library.protection-lore" : "library.protection-lore-no-durability"),
                            "hits", Numbers.grouped(t.hits()), "cost", Numbers.money(t.price()))));
                }
            }
            case "generators" -> {
                for (Types.Generator g : plugin.types().generators()) {
                    List<String> lore = new ArrayList<>(Text.fill(gui().list("library.generator-lore"),
                            "income", Numbers.money(g.income()), "durability", g.durability(),
                            "cost", Numbers.money(plugin.genService().price(g))));
                    if (g.unlockWeek() > 1) {
                        lore.addAll(Text.fill(gui().list("library.generator-week"), "week", g.unlockWeek()));
                    }
                    out.add(Icons.of(g.block(), g.name(), lore));
                }
            }
            case "turrets" -> {
                for (Extras.Turret t : plugin.items().extras().turrets()) {
                    List<String> lore = new ArrayList<>(Text.fill(gui().list("library.turret-lore"),
                            "health", Numbers.grouped(t.health()), "speed", Numbers.format(t.delayTicks() / 20.0),
                            "damage", Numbers.format(t.damage() / 2.0), "targets", t.targets(),
                            "enemies", gui().str(t.targets() == 1 ? "library.enemy" : "library.enemies",
                                    t.targets() == 1 ? "Enemy" : "Enemies")));
                    ItemStack item = plugin.items().turret(t);
                    out.add(Icons.withLore(item, t.name(), lore));
                }
            }
            case "bombs" -> {
                for (Extras.Bomb b : plugin.items().extras().bombs()) {
                    if (b.kind() != Extras.BombKind.INSTANT_BREAKER) out.add(plugin.items().bomb(b, 1));
                }
            }
            case "totems" -> {
                for (Extras.Totem t : plugin.items().extras().totems()) out.add(plugin.items().totem(t, 1));
            }
            case "consumables" -> {
                // the shop's potions come from GenShop (LibraryTab.extra "consumables")
                for (Extras.Tactical t : plugin.items().extras().tacticals()) out.add(plugin.items().tactical(t, 1));
                out.add(plugin.items().offlineUpgrade(1));
                for (Extras.Bomb b : plugin.items().extras().bombs()) {
                    if (b.kind() == Extras.BombKind.INSTANT_BREAKER) out.add(plugin.items().bomb(b, 1));
                }
                // +1 Level books, one per enchantment of GenEnchant
                var rules = com.dex.gencore.api.GenMenuApi.enchantRules();
                if (rules != null) for (String key : rules.enchantKeys()) out.add(plugin.items().enchantBook(key, 1));
            }
            default -> {
            }
        }
        for (Function<Player, List<ItemStack>> extra : EXTRA.getOrDefault(CATEGORIES[c], Map.of()).values()) {
            try {
                out.addAll(extra.apply(viewer));
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("Item Library " + CATEGORIES[c] + ": " + ex);
            }
        }
        return out;
    }
}
