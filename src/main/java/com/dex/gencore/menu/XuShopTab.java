package com.dex.gencore.menu;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code xushop:<category>} ({@code xushop.yml}): ranks, classes and items paid with Xu (PlayerPoints). An entry
 * the player already has ({@code owned-permission}) shows "Đã sở hữu". Buying needs two clicks within 5 seconds.
 */
public final class XuShopTab implements MenuTab {

    private final GenCorePlugin plugin;
    private final String category;
    private final Map<UUID, String> confirm = new HashMap<>();
    private final Map<UUID, Long> confirmUntil = new HashMap<>();

    public XuShopTab(GenCorePlugin plugin, String category) {
        this.plugin = plugin;
        this.category = category;
    }

    private Cfg cat() {
        return plugin.xuCfg().section("categories." + category);
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    public String id() {
        return "xushop:" + category;
    }

    @Override
    public ItemStack icon(Player viewer) {
        Cfg c = cat();
        if (c == null) return Icons.of(Material.BARRIER, category, List.of());
        List<String> lore = new ArrayList<>(c.list("description"));
        lore.add("");
        lore.add(gui().str("shop.tab-open", "&8[&#7CFC9AChuột trái để mở&8]"));
        return Icons.of(Icons.material(c.str("icon", "EMERALD"), Material.EMERALD), c.str("name", category), lore);
    }

    @Override
    public String title(Player viewer) {
        Cfg c = cat();
        return c == null ? category : Text.plain(c.str("name", category));
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
        Cfg c = cat();
        if (c == null) return;
        int i = 0;
        for (String id : c.keys("entries")) {
            if (i >= CONTENT) break;
            Cfg e = c.section("entries." + id);
            if (e == null) continue;
            pane.content(i++, item(viewer, e), click -> {
                if (click == ClickType.LEFT) buy(viewer, id, e, pane);
            });
        }
        double xu = plugin.offline().gold(viewer);
        pane.footer(1, Icons.of(gui(), "xushop.balance", Material.SUNFLOWER,
                "xu", xu < 0 ? "?" : Numbers.grouped((long) xu)), null);
    }

    private boolean owned(Player p, Cfg e) {
        String perm = e.str("owned-permission", "");
        return !perm.isBlank() && p.hasPermission(perm);
    }

    private long price(Cfg e) {
        double base = e.num("price", 0);
        double off = Math.max(0, Math.min(100, e.num("discount", 0)));
        return Math.round(base * (100 - off) / 100.0);
    }

    private ItemStack item(Player p, Cfg e) {
        List<String> lore = new ArrayList<>(e.list("lore"));
        lore.add("");
        long price = price(e);
        long base = Math.round(e.num("price", 0));
        if (price < base) {
            lore.add(Text.fill(gui().str("xushop.price-discount", "&7• Giá: &m&#FF8A8A%base% Xu&r &e%price% Xu &7(-%off%%)"),
                    "base", Numbers.grouped(base), "price", Numbers.grouped(price),
                    "off", Numbers.format(e.num("discount", 0))));
        } else {
            lore.add(Text.fill(gui().str("xushop.price", "&7• Giá: &e%price% Xu"), "price", Numbers.grouped(price)));
        }
        lore.add("");
        lore.add(owned(p, e) ? gui().str("xushop.owned", "&#7CFC9A✔ Đã sở hữu")
                : gui().str("xushop.click-buy", "&8[&#7CFC9AChuột trái 2 lần để mua&8]"));
        return Icons.of(Icons.material(e.str("material", "PAPER"), Material.PAPER), e.str("name", "?"), lore);
    }

    private void buy(Player p, String id, Cfg e, Pane pane) {
        if (owned(p, e)) {
            plugin.messages().send(p, "xushop-owned");
            return;
        }
        long now = System.currentTimeMillis();
        UUID u = p.getUniqueId();
        if (!id.equals(confirm.get(u)) || confirmUntil.getOrDefault(u, 0L) < now) {
            confirm.put(u, id);
            confirmUntil.put(u, now + 5000);
            plugin.messages().send(p, "xushop-confirm", "item", e.str("name", id), "price", Numbers.grouped(price(e)));
            return;
        }
        confirm.remove(u);
        long price = price(e);
        double xu = plugin.offline().gold(p);
        if (xu < 0) {
            plugin.messages().send(p, "offline-no-gold-plugin");
            return;
        }
        if (xu < price) {
            plugin.messages().send(p, "offline-not-enough-gold", "cost", Numbers.grouped(price),
                    "gold", Numbers.grouped((long) xu));
            plugin.sounds().error(p);
            return;
        }
        if (price > 0) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                    Text.fill(plugin.more().goldTakeCommand(), "player", p.getName(), "amount", price));
        }
        for (String c : e.list("commands")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Text.fill(c, "player", p.getName()));
        }
        plugin.messages().send(p, "xushop-bought", "item", e.str("name", id), "price", Numbers.grouped(price));
        plugin.sounds().success(p);
        pane.redraw();
    }
}
