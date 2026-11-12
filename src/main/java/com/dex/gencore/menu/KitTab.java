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
 * {@code kits} / {@code classes} ({@code kits.yml}): the kits of one category ({@code category: kit|class}; a kit
 * with a {@code gencore.class.*} permission is a class). A kit needs its permission (rank kits, classes bought in
 * the Xu shop), has a cooldown or can be taken once per season. {@code slot} = a slot of the 54-slot menu (Pika
 * Kit Menu: daily rank kits 11-17, once kits 20-26), kits without one fill the free content slots. Left click takes
 * it, right click previews it in place.
 */
public final class KitTab implements MenuTab {

    private final GenCorePlugin plugin;
    private final String id;
    private final String category;
    private final Map<UUID, String> preview = new HashMap<>();

    public KitTab(GenCorePlugin plugin) {
        this(plugin, "kits", "kit");
    }

    public KitTab(GenCorePlugin plugin, String id, String category) {
        this.plugin = plugin;
        this.id = id;
        this.category = category;
    }

    private Cfg kits() {
        return plugin.kitsCfg();
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public ItemStack icon(Player viewer) {
        return Icons.of(gui(), "tabs." + id, category.equals("class") ? Material.CHEST_MINECART : Material.DIAMOND_SWORD);
    }

    @Override
    public String title(Player viewer) {
        return gui().str("tabs." + id + ".title", category.equals("class") ? "Classes" : "Kit Menu");
    }

    @Override
    public void left(Player viewer) {
        preview.remove(viewer.getUniqueId());
    }

    private String categoryOf(Cfg k) {
        String c = k.str("category", "");
        if (!c.isBlank()) return c.toLowerCase(Locale.ROOT);
        return k.str("permission", "").startsWith("gencore.class.") ? "class" : "kit";
    }

    private List<String> ids() {
        List<String> out = new ArrayList<>();
        for (String k : kits().keys("kits")) {
            Cfg c = kits().section("kits." + k);
            if (c != null && categoryOf(c).equals(category)) out.add(k);
        }
        return out;
    }

    /** Kits without a fixed {@code slot}: they fill the content area, page after page. */
    private List<String> flowing() {
        List<String> out = new ArrayList<>();
        for (String k : ids()) {
            Cfg c = kits().section("kits." + k);
            if (c != null && !c.has("slot")) out.add(k);
        }
        return out;
    }

    @Override
    public int pages(Player viewer) {
        return Math.max(1, (flowing().size() + CONTENT - 1) / CONTENT);
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
        String shown = preview.get(viewer.getUniqueId());
        if (shown != null && kits().section("kits." + shown) != null) {
            renderPreview(viewer, shown, pane);
            return;
        }
        preview.remove(viewer.getUniqueId());
        java.util.Set<Integer> taken = new java.util.HashSet<>();
        if (page == 0) {
            for (String kid : ids()) {
                Cfg k = kits().section("kits." + kid);
                if (k == null || !k.has("slot")) continue;
                int slot = k.integer("slot", -1);
                taken.add(slot);
                pane.slot(slot, item(viewer, kid, k), click -> click(viewer, kid, k, click, pane));
            }
        }
        List<String> flow = flowing();
        int index = page * CONTENT;
        for (int i = 0; i < CONTENT && index < flow.size(); i++) {
            int slot = MenuFrame.contentSlot(i);
            if (taken.contains(slot)) continue;
            String kid = flow.get(index++);
            Cfg k = kits().section("kits." + kid);
            if (k == null) continue;
            pane.content(i, item(viewer, kid, k), click -> click(viewer, kid, k, click, pane));
        }
        if (ids().isEmpty()) pane.slot(23, Icons.of(gui(), "kits.empty", Material.BARRIER), null);
    }

    private void click(Player viewer, String kid, Cfg k, ClickType click, Pane pane) {
        if (click == ClickType.RIGHT) {
            preview.put(viewer.getUniqueId(), kid);
            pane.redraw();
        } else if (click == ClickType.LEFT) {
            take(viewer, kid, k);
            pane.redraw();
        }
    }

    private ItemStack item(Player viewer, String kid, Cfg k) {
        boolean owned = owns(viewer, k);
        long wait = waitMs(viewer, kid, k);
        if (category.equals("class")) return classItem(viewer, kid, k, owned, wait);
        List<String> lore = new ArrayList<>(k.list("lore"));
        lore.add("");
        if (!owned) lore.add(gui().str("kits.not-owned", "&#FF5555▸ You are not allowed to claim this kit!"));
        else if (wait < 0) lore.add(gui().str("kits.taken-once", "&#FF5555▸ You already claimed this kit this season!"));
        else if (wait > 0) lore.add(Text.fill(gui().str("kits.wait", "&#FF5555▸ You can claim this kit again in %time%"),
                "time", WeekClock.duration(wait)));
        else lore.add(gui().str("kits.ready", "&#F9FA6A▸ Left Click to redeem!"));
        lore.add(gui().str("kits.click-preview", "&#F9FA6A▸ Right Click to preview!"));
        Material m = Icons.material(k.str("icon", "CHEST"), Material.CHEST);
        return Icons.texture(Icons.of(m, k.str("name", kid), lore), k.str("texture", ""));
    }

    /** Pika class: locked = "You do not have permission!" + where to buy it; owned = its description + status. */
    private ItemStack classItem(Player viewer, String kid, Cfg k, boolean owned, long wait) {
        List<String> lore = new ArrayList<>();
        if (!owned) {
            lore.addAll(gui().list("classes.locked-lore"));
        } else {
            lore.addAll(k.list("lore"));
            lore.add("");
            if (wait < 0) lore.add(gui().str("classes.taken-once", "&#FF5555You already claimed this class this season!"));
            else if (wait > 0) lore.add(Text.fill(gui().str("classes.wait", "&#FF5555Claim it again in %time%"),
                    "time", WeekClock.duration(wait)));
            else lore.add(gui().str("classes.ready", "&#55FF55You can claim this class!"));
            lore.add("");
        }
        lore.addAll(gui().list("classes.click-lines"));
        Material m = Icons.material(k.str("icon", "GRINDSTONE"), Material.GRINDSTONE);
        return Icons.texture(Icons.of(m, k.str("name", kid), lore), k.str("texture", ""));
    }

    private void renderPreview(Player viewer, String kid, Pane pane) {
        Cfg k = kits().section("kits." + kid);
        List<ItemStack> items = items(k);
        for (int i = 0; i < items.size() && i < CONTENT; i++) pane.content(i, items.get(i), null);
        pane.slot(48, Icons.of(gui(), "kits.back", Material.ARROW), click -> {
            preview.remove(viewer.getUniqueId());
            pane.redraw();
        });
    }

    private boolean owns(Player p, Cfg k) {
        String perm = k.str("permission", "");
        return perm.isBlank() || p.hasPermission(perm);
    }

    /** 0 = ready, {@code > 0} = ms to wait, {@code -1} = taken this season (one-time kit). */
    private long waitMs(Player p, String kid, Cfg k) {
        long last = plugin.playerData().getLong(p.getUniqueId(), "kit:" + kid, 0);
        if (last <= 0) return 0;
        int cd = k.integer("cooldown", 0);
        if (cd < 0) return -1;
        return Math.max(0, last + cd * 1000L - System.currentTimeMillis());
    }

    private void take(Player p, String kid, Cfg k) {
        if (!owns(p, k)) {
            plugin.messages().send(p, "kit-not-owned");
            plugin.sounds().error(p);
            return;
        }
        long wait = waitMs(p, kid, k);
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
        // mark first: a second click in the same tick cannot take it twice
        plugin.playerData().set(p.getUniqueId(), "kit:" + kid, System.currentTimeMillis());
        for (ItemStack it : items) p.getInventory().addItem(it);
        for (String c : k.list("commands")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Text.fill(c, "player", p.getName()));
        }
        plugin.messages().send(p, "kit-taken", "kit", k.str("name", kid));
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
