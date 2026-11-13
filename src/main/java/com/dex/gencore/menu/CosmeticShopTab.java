package com.dex.gencore.menu;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.api.ShopEntry;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Goldshop &gt; Cosmetics (Pika "Cosmetics | Tags"): categories on row 0 (gui.yml cosmetic-shop.categories, the
 * selected one lit on row 1), 15 items per page on 21-25, 30-34, 39-43, arrows 29 / 35. Items come from other
 * plugins ({@link com.dex.gencore.api.GenMenuApi#registerShopCategory}). Owned items cannot be bought again.
 */
public final class CosmeticShopTab implements MenuTab {

    private static final int[] SLOTS = {21, 22, 23, 24, 25, 30, 31, 32, 33, 34, 39, 40, 41, 42, 43};
    /** category id -> entries for a player. */
    private static final Map<String, Function<Player, List<ShopEntry>>> SOURCES = new LinkedHashMap<>();

    private final GenCorePlugin plugin;
    private final Map<UUID, String> category = new HashMap<>();
    private final Map<UUID, Integer> pages = new HashMap<>();

    public CosmeticShopTab(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    public static void register(String id, Function<Player, List<ShopEntry>> source) {
        if (source == null) SOURCES.remove(id);
        else SOURCES.put(id, source);
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    public String id() {
        return "cosmetic-shop";
    }

    @Override
    public ItemStack icon(Player viewer) {
        return Icons.of(gui(), "cosmetic-shop.tab", Material.NAME_TAG);
    }

    private List<String> categories() {
        List<String> out = new ArrayList<>();
        for (String c : gui().keys("cosmetic-shop.categories")) if (SOURCES.containsKey(c)) out.add(c);
        return out;
    }

    private String current(Player p) {
        List<String> cats = categories();
        String c = category.get(p.getUniqueId());
        return c != null && cats.contains(c) ? c : cats.isEmpty() ? null : cats.get(0);
    }

    private List<ShopEntry> entries(Player p) {
        String c = current(p);
        if (c == null) return List.of();
        try {
            List<ShopEntry> all = new ArrayList<>();
            for (ShopEntry e : SOURCES.get(c).apply(p)) if (e.price() > 0) all.add(e);
            return all;
        } catch (RuntimeException ex) {
            return List.of();
        }
    }

    @Override
    public String title(Player viewer) {
        String c = current(viewer);
        int pc = Math.max(1, (entries(viewer).size() + SLOTS.length - 1) / SLOTS.length);
        int page = Math.min(pages.getOrDefault(viewer.getUniqueId(), 0), pc - 1) + 1;
        return Text.fill(gui().str("cosmetic-shop.title", "Cosmetics | %category% (%page%/%pages%)"),
                "category", c == null ? "" : gui().str("cosmetic-shop.categories." + c + ".title", c),
                "page", page, "pages", pc);
    }

    @Override
    public boolean framePaging(Player viewer) {
        return false;
    }

    @Override
    public void left(Player viewer) {
        pages.remove(viewer.getUniqueId());
    }

    @Override
    public void render(Player viewer, int ignored, Pane pane) {
        UUID u = viewer.getUniqueId();
        String cur = current(viewer);
        Cfg cats = gui().section("cosmetic-shop.categories");
        for (int s = 11; s <= 17; s++) {
            pane.slot(s, Icons.filler(Material.GRAY_STAINED_GLASS_PANE), null);
        }
        if (cats != null) {
            for (String c : categories()) {
                int slot = cats.integer(c + ".slot", 2);
                if (c.equals(cur)) pane.slot(slot + 9, Icons.filler(Material.LIME_STAINED_GLASS_PANE), null);
                pane.slot(slot, Icons.of(cats, c, Material.PAPER), click -> {
                    category.put(u, c);
                    pages.put(u, 0);
                    pane.redraw();
                });
            }
        }
        List<ShopEntry> all = entries(viewer);
        int pc = Math.max(1, (all.size() + SLOTS.length - 1) / SLOTS.length);
        int page = Math.max(0, Math.min(pages.getOrDefault(u, 0), pc - 1));
        double off = Math.max(0, Math.min(99, gui().num("cosmetic-shop.discount", 40)));
        for (int i = 0; i < SLOTS.length; i++) {
            int index = page * SLOTS.length + i;
            if (index >= all.size()) break;
            ShopEntry e = all.get(index);
            boolean owned = e.owned().test(viewer);
            long base = off > 0 ? Math.round(e.price() * 100.0 / (100 - off) / 5.0) * 5 : e.price();
            Object[] ph = {"price", Numbers.grouped(e.price()), "base", Numbers.grouped(base), "off", Numbers.format(off)};
            List<String> lore = new ArrayList<>(e.lore());
            lore.addAll(Text.fill(gui().list(base > e.price() ? "cosmetic-shop.price-discount-lines"
                    : "cosmetic-shop.price-lines"), ph));
            lore.addAll(gui().list(owned ? "cosmetic-shop.owned-lines" : "cosmetic-shop.click-lines"));
            pane.slot(SLOTS[i], Icons.of(e.icon(), e.name(), lore), click -> {
                if (click != ClickType.LEFT) return;
                if (e.owned().test(viewer)) {
                    plugin.messages().send(viewer, "cosmetic-shop-owned");
                    plugin.sounds().error(viewer);
                    return;
                }
                pane.confirm("buy", e.name(), "&e" + Numbers.grouped(e.price()) + " Xu", () -> {
                    // checked again: it may have been bought meanwhile
                    if (e.owned().test(viewer)) return;
                    if (!com.dex.gencore.api.GenMenuApi.takeXu(viewer, e.price())) return;
                    e.give().accept(viewer);
                    plugin.messages().send(viewer, "cosmetic-shop-bought", "item", e.name(),
                            "price", Numbers.grouped(e.price()));
                    plugin.sounds().success(viewer);
                });
            });
        }
        if (page > 0) pane.slot(29, Icons.of(gui(), "cosmetic-shop.prev", Material.ARROW), click -> {
            pages.put(u, page - 1);
            pane.redraw();
        });
        if (page + 1 < pc) pane.slot(35, Icons.of(gui(), "cosmetic-shop.next", Material.ARROW), click -> {
            pages.put(u, page + 1);
            pane.redraw();
        });
        double xu = plugin.offline().gold(viewer);
        pane.slot(49, Icons.of(gui(), "xushop.balance", Material.SUNFLOWER,
                "xu", xu < 0 ? "?" : Numbers.grouped((long) xu)), null);
        pane.slot(50, Icons.of(gui(), "cosmetic-shop.info", Material.BOOK), null);
    }
}
