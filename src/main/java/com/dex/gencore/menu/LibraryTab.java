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
    private static final int[] SLOTS = {21, 22, 23, 24, 25, 30, 31, 32, 33, 34, 39, 40, 41, 42, 43};
    private static final int PREV = 29;
    private static final int NEXT = 35;

    private final GenCorePlugin plugin;
    private final Map<UUID, Integer> category = new HashMap<>();
    private final Map<UUID, Integer> page = new HashMap<>();
    /** Other plugins add items to a category (pets of a pet plugin...). */
    private static final Map<String, Function<Player, List<ItemStack>>> EXTRA = new HashMap<>();

    public LibraryTab(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    /** Items another plugin shows in a category ({@code pets}...). */
    public static void extra(String categoryId, Function<Player, List<ItemStack>> items) {
        if (items == null) EXTRA.remove(categoryId);
        else EXTRA.put(categoryId, items);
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

    private static int pages(int items) {
        return Math.max(1, (items + SLOTS.length - 1) / SLOTS.length);
    }

    @Override
    public void render(Player viewer, int ignored, Pane pane) {
        UUID u = viewer.getUniqueId();
        int c = category.getOrDefault(u, 0);
        ItemStack sep = Icons.filler(Material.GRAY_STAINED_GLASS_PANE);
        ItemStack lit = Icons.filler(Material.LIME_STAINED_GLASS_PANE);
        for (int i = 0; i < CATEGORIES.length; i++) {
            final int index = i;
            String path = "library.categories." + CATEGORIES[i];
            pane.slot(2 + i, Icons.of(gui(), path, ICONS[i]), click -> {
                category.put(u, index);
                page.put(u, 0);
                plugin.sounds().click(viewer);
                pane.redraw();
            });
            pane.slot(11 + i, i == c ? lit : sep, null);
        }
        List<ItemStack> all = items(viewer, c);
        int pages = pages(all.size());
        int p = Math.max(0, Math.min(page.getOrDefault(u, 0), pages - 1));
        page.put(u, p);
        if (all.isEmpty()) {
            pane.slot(31, Icons.of(gui(), "library.empty", Material.BARRIER), null);
        }
        for (int i = 0; i < SLOTS.length; i++) {
            int index = p * SLOTS.length + i;
            if (index >= all.size()) break;
            pane.slot(SLOTS[i], all.get(index), null);
        }
        if (p > 0) pane.slot(PREV, Icons.of(gui(), "library.prev", Material.ARROW), click -> {
            page.put(u, p - 1);
            pane.redraw();
        });
        if (p + 1 < pages) pane.slot(NEXT, Icons.of(gui(), "library.next", Material.ARROW), click -> {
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
                            "cost", Numbers.money(plugin.shopService().generatorPrice(g))));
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
                            "enemies", gui().str(t.targets() == 1 ? "shop.enemy" : "shop.enemies",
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
                var potions = plugin.shop().category(gui().str("library.potion-category", "potions"));
                if (potions != null) {
                    for (var o : plugin.shopService().offers(potions)) {
                        ItemStack it = o.make().apply(1);
                        out.add(Icons.withLore(it, o.name() == null ? Text.plain(it.getType().name()) : o.name(), o.info()));
                    }
                }
                for (Extras.Tactical t : plugin.items().extras().tacticals()) out.add(plugin.items().tactical(t, 1));
                out.add(plugin.items().offlineUpgrade(1));
                for (Extras.Bomb b : plugin.items().extras().bombs()) {
                    if (b.kind() == Extras.BombKind.INSTANT_BREAKER) out.add(plugin.items().bomb(b, 1));
                }
            }
            default -> {
            }
        }
        Function<Player, List<ItemStack>> extra = EXTRA.get(CATEGORIES[c]);
        if (extra != null) out.addAll(extra.apply(viewer));
        return out;
    }
}
