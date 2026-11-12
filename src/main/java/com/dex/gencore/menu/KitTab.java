package com.dex.gencore.menu;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.season.WeekClock;
import com.dex.gencore.shop.ShopConfig;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * {@code kits} ({@code kits.yml}): kits and classes. A kit needs its permission (rank kits, classes bought in the Xu
 * shop), has a cooldown or can be taken once per season. Left click takes it, right click previews it in place.
 */
public final class KitTab implements MenuTab {

    private final GenCorePlugin plugin;
    private final Map<UUID, String> preview = new HashMap<>();

    public KitTab(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg kits() {
        return plugin.kitsCfg();
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    public String id() {
        return "kits";
    }

    @Override
    public ItemStack icon(Player viewer) {
        return Icons.of(gui(), "tabs.kits", Material.IRON_CHESTPLATE);
    }

    @Override
    public String title(Player viewer) {
        return gui().str("tabs.kits.title", "Kit");
    }

    private List<String> ids() {
        return kits().keys("kits");
    }

    @Override
    public int pages(Player viewer) {
        return Math.max(1, (ids().size() + CONTENT - 1) / CONTENT);
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
        String shown = preview.get(viewer.getUniqueId());
        if (shown != null && kits().section("kits." + shown) != null) {
            renderPreview(viewer, shown, pane);
            return;
        }
        preview.remove(viewer.getUniqueId());
        List<String> ids = ids();
        for (int i = 0; i < CONTENT; i++) {
            int index = page * CONTENT + i;
            if (index >= ids.size()) break;
            String id = ids.get(index);
            Cfg k = kits().section("kits." + id);
            if (k == null) continue;
            boolean owned = owns(viewer, k);
            long wait = waitMs(viewer, id, k);
            boolean once = k.integer("cooldown", 0) < 0;
            List<String> lore = new ArrayList<>(k.list("lore"));
            lore.add("");
            if (!owned) lore.add(gui().str("kits.not-owned", "&#FF6B6B✘ Chưa sở hữu"));
            else if (wait < 0) lore.add(gui().str("kits.taken-once", "&#FF6B6B✘ Đã nhận mùa này"));
            else if (wait > 0) lore.add(Text.fill(gui().str("kits.wait", "&#FFD166Nhận lại sau %time%"),
                    "time", WeekClock.duration(wait)));
            else lore.add(gui().str(once ? "kits.ready-once" : "kits.ready", "&#7CFC9A✔ Sẵn sàng"));
            lore.add(gui().str("kits.click-take", "&8[&#7CFC9AChuột trái để nhận&8]"));
            lore.add(gui().str("kits.click-preview", "&8[&#7FDBFFChuột phải để xem đồ&8]"));
            Material m = Icons.material(k.str("icon", "CHEST"), Material.CHEST);
            pane.content(i, Icons.of(m, k.str("name", id), lore), click -> {
                if (click == ClickType.RIGHT) {
                    preview.put(viewer.getUniqueId(), id);
                    pane.redraw();
                } else if (click == ClickType.LEFT) {
                    take(viewer, id, k);
                    pane.redraw();
                }
            });
        }
    }

    private void renderPreview(Player viewer, String id, Pane pane) {
        Cfg k = kits().section("kits." + id);
        List<ItemStack> items = items(k);
        for (int i = 0; i < items.size() && i < CONTENT; i++) pane.content(i, items.get(i), null);
        pane.footer(1, Icons.of(gui(), "kits.back", Material.ARROW), click -> {
            preview.remove(viewer.getUniqueId());
            pane.redraw();
        });
    }

    private boolean owns(Player p, Cfg k) {
        String perm = k.str("permission", "");
        return perm.isBlank() || p.hasPermission(perm);
    }

    /** 0 = ready, {@code > 0} = ms to wait, {@code -1} = taken this season (one-time kit). */
    private long waitMs(Player p, String id, Cfg k) {
        long last = plugin.playerData().getLong(p.getUniqueId(), "kit:" + id, 0);
        if (last <= 0) return 0;
        int cd = k.integer("cooldown", 0);
        if (cd < 0) return -1;
        return Math.max(0, last + cd * 1000L - System.currentTimeMillis());
    }

    private void take(Player p, String id, Cfg k) {
        if (!owns(p, k)) {
            plugin.messages().send(p, "kit-not-owned");
            plugin.sounds().error(p);
            return;
        }
        long wait = waitMs(p, id, k);
        if (wait < 0) {
            plugin.messages().send(p, "kit-once");
            plugin.sounds().error(p);
            return;
        }
        if (wait > 0) {
            plugin.messages().send(p, "kit-cooldown", "time", WeekClock.duration(wait));
            plugin.sounds().error(p);
            return;
        }
        List<ItemStack> items = items(k);
        int free = 0;
        for (ItemStack s : p.getInventory().getStorageContents()) if (s == null || s.getType().isAir()) free++;
        if (free < items.size()) {
            plugin.messages().send(p, "kit-no-room", "slots", items.size());
            plugin.sounds().error(p);
            return;
        }
        for (ItemStack it : items) p.getInventory().addItem(it);
        for (String c : k.list("commands")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Text.fill(c, "player", p.getName()));
        }
        plugin.playerData().set(p.getUniqueId(), "kit:" + id, System.currentTimeMillis());
        plugin.messages().send(p, "kit-taken", "kit", k.str("name", id));
        plugin.sounds().success(p);
    }

    /** Items of a kit: {@code 'DIAMOND_SWORD 1 sharpness:3 unbreaking:2'}. */
    static List<ItemStack> items(Cfg k) {
        List<ItemStack> out = new ArrayList<>();
        if (k == null) return out;
        for (String line : k.list("items")) {
            String[] p = line.trim().split("\\s+");
            if (p.length == 0) continue;
            Material m = Material.matchMaterial(p[0].toUpperCase(Locale.ROOT));
            if (m == null) continue;
            int amount = 1;
            int start = 1;
            if (p.length > 1 && p[1].matches("\\d+")) {
                amount = Integer.parseInt(p[1]);
                start = 2;
            }
            ItemStack it = new ItemStack(m, Math.max(1, amount));
            ItemMeta meta = it.getItemMeta();
            for (int i = start; i < p.length && meta != null; i++) {
                String[] e = p[i].split(":");
                Enchantment ench = ShopConfig.enchantment(e[0]);
                if (ench != null) meta.addEnchant(ench, e.length > 1 ? Integer.parseInt(e[1]) : 1, true);
            }
            if (meta != null) it.setItemMeta(meta);
            out.add(it);
        }
        return out;
    }
}
