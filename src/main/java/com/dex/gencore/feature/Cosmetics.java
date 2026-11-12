package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Cosmetics ({@code cosmetics.yml}): chat tags ({@code %genpvp_tag%}), kill messages and their colours, glow colours
 * and join messages. Owned by permission ({@code permission}) or bought with Xu ({@code price}), kept forever.
 * One selected per type.
 */
public final class Cosmetics implements Listener {

    public enum Type {
        TAGS("tags", Material.NAME_TAG),
        KILL_MESSAGES("kill-messages", Material.REDSTONE),
        KILL_COLORS("kill-colors", Material.RED_DYE),
        GLOW("glow", Material.GLOWSTONE_DUST),
        JOIN_MESSAGES("join-messages", Material.OAK_SIGN);

        final String key;
        final Material icon;

        Type(String key, Material icon) {
            this.key = key;
            this.icon = icon;
        }

        public String key() {
            return key;
        }
    }

    private final GenCorePlugin plugin;
    /** viewer -> confirm-buy entry (two clicks), and its time limit. */
    private final Map<UUID, String> confirm = new HashMap<>();
    private final Map<UUID, Long> confirmUntil = new HashMap<>();
    /** viewer -> rarity filter of the tags tab. */
    private final Map<UUID, Integer> filter = new HashMap<>();
    /** viewers of the kill messages tab looking at the colours. */
    private final Map<UUID, Boolean> colours = new HashMap<>();

    public Cosmetics(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg cfg() {
        return plugin.cosmeticsCfg();
    }

    private Cfg entry(Type t, String id) {
        return cfg().section(t.key + ".entries." + id);
    }

    public List<String> ids(Type t) {
        return cfg().keys(t.key + ".entries");
    }

    public boolean owns(Player p, Type t, String id) {
        Cfg e = entry(t, id);
        if (e == null) return false;
        if (e.longValue("price", 0) <= 0 && e.str("permission", "").isBlank()) return true;
        String perm = e.str("permission", "");
        if (!perm.isBlank() && p.hasPermission(perm)) return true;
        return plugin.profiles().has(p.getUniqueId(), "cos." + t.key + "." + id);
    }

    public String selected(UUID p, Type t) {
        String id = plugin.profiles().get(p, "cos-sel." + t.key);
        return id == null || cfg().section(t.key + ".entries." + id) == null ? null : id;
    }

    private void select(Player p, Type t, String id) {
        plugin.profiles().set(p.getUniqueId(), "cos-sel." + t.key, id);
        if (t == Type.GLOW) applyGlow(p);
    }

    /** {@code %genpvp_tag%}: the selected tag ("" when none). */
    public String tag(UUID p) {
        String id = selected(p, Type.TAGS);
        if (id == null) return "";
        return Text.fill(cfg().str("tags.format", "%tag% "), "tag", entry(Type.TAGS, id).str("display", id));
    }

    // ------------------------------------------------------------------ effects

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        if (killer == null || killer.equals(victim)) return;
        String style = selected(killer.getUniqueId(), Type.KILL_MESSAGES);
        if (style == null) return;
        List<String> lines = entry(Type.KILL_MESSAGES, style).list("messages");
        if (lines.isEmpty()) return;
        String colour = cfg().str("kill-colors.default", "&c");
        String cid = selected(killer.getUniqueId(), Type.KILL_COLORS);
        if (cid != null) colour = entry(Type.KILL_COLORS, cid).str("color", colour);
        String line = lines.get(ThreadLocalRandom.current().nextInt(lines.size()));
        event.deathMessage(Text.color(Text.fill(colour + line, "killer", killer.getName(), "victim", victim.getName(),
                "color", colour)));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        applyGlow(p);
        String id = selected(p.getUniqueId(), Type.JOIN_MESSAGES);
        if (id == null) return;
        List<String> lines = entry(Type.JOIN_MESSAGES, id).list("messages");
        if (lines.isEmpty()) return;
        event.joinMessage(Text.color(Text.fill(lines.get(ThreadLocalRandom.current().nextInt(lines.size())),
                "player", p.getName())));
    }

    /** Glow: a team of the main scoreboard per colour (another plugin's nametag teams may override it). */
    public void applyGlow(Player p) {
        Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        for (Team t : board.getTeams()) {
            if (t.getName().startsWith("gpglow_") && t.hasEntry(p.getName())) t.removeEntry(p.getName());
        }
        String id = selected(p.getUniqueId(), Type.GLOW);
        if (id == null) {
            p.setGlowing(false);
            return;
        }
        NamedTextColor colour = NamedTextColor.NAMES.value(entry(Type.GLOW, id).str("color", "white")
                .toLowerCase(Locale.ROOT));
        if (colour == null) colour = NamedTextColor.WHITE;
        String name = "gpglow_" + colour;
        Team team = board.getTeam(name);
        if (team == null) {
            team = board.registerNewTeam(name);
            team.color(colour);
        }
        team.addEntry(p.getName());
        p.setGlowing(true);
    }

    // ------------------------------------------------------------------ tabs

    public MenuTab tab(Type type) {
        return new CosmeticTab(type);
    }

    private final class CosmeticTab implements MenuTab {
        private final Type type;

        CosmeticTab(Type type) {
            this.type = type;
        }

        /** The kill messages tab shows the colours when toggled. */
        private Type shown(Player viewer) {
            return type == Type.KILL_MESSAGES && colours.getOrDefault(viewer.getUniqueId(), false)
                    ? Type.KILL_COLORS : type;
        }

        private List<String> visible(Player viewer) {
            Type t = shown(viewer);
            List<String> ids = ids(t);
            if (t != Type.TAGS) return ids;
            List<String> rarities = cfg().keys("tags.rarities");
            int f = filter.getOrDefault(viewer.getUniqueId(), -1);
            if (f < 0 || f >= rarities.size()) return ids;
            String r = rarities.get(f);
            List<String> out = new ArrayList<>();
            for (String id : ids) if (r.equalsIgnoreCase(entry(t, id).str("rarity", ""))) out.add(id);
            return out;
        }

        @Override
        public String id() {
            return type.key;
        }

        @Override
        public ItemStack icon(Player viewer) {
            String sel = selected(viewer.getUniqueId(), type);
            int owned = 0;
            for (String id : ids(type)) if (owns(viewer, type, id)) owned++;
            return Icons.of(cfg(), type.key + ".tab", type.icon, "selected",
                    sel == null ? cfg().str("none", "None") : entry(type, sel).str("name", sel),
                    "owned", owned, "total", ids(type).size());
        }

        @Override
        public String title(Player viewer) {
            return cfg().str(shown(viewer).key + ".title", type.key);
        }

        @Override
        public int pages(Player viewer) {
            return Paging.pages(visible(viewer).size(), 28);
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
            Type t = shown(viewer);
            UUID u = viewer.getUniqueId();
            String sel = selected(u, t);
            int i = 0;
            for (String id : Paging.page(visible(viewer), page, 28)) {
                pane.content(i++, item(viewer, t, id, id.equals(sel)), click -> {
                    if (click == ClickType.LEFT) click(viewer, t, id, pane);
                });
            }
            pane.footer(0, Icons.of(cfg(), t.key + ".info", Material.BOOK), click -> {
                String tab = cfg().str(t.key + ".info.open-tab", "");
                if (!tab.isBlank()) pane.openTab(tab);
            });
            pane.footer(1, Icons.of(cfg(), t.key + ".clear", Material.BARRIER, "selected",
                    sel == null ? cfg().str("none", "None") : entry(t, sel).str("name", sel)), click -> {
                if (sel == null) return;
                select(viewer, t, null);
                plugin.messages().send(viewer, "cosmetic-cleared");
                plugin.sounds().click(viewer);
                pane.redraw();
            });
            if (type == Type.KILL_MESSAGES) {
                boolean showing = t == Type.KILL_COLORS;
                pane.footer(2, Icons.of(cfg(), showing ? "kill-colors.back" : "kill-colors.open", Material.RED_DYE),
                        click -> {
                            colours.put(u, !showing);
                            pane.redraw();
                        });
            }
            if (t == Type.TAGS) {
                List<String> rarities = cfg().keys("tags.rarities");
                int f = filter.getOrDefault(u, -1);
                List<String> lore = new ArrayList<>(cfg().list("tags.filter.lore-top"));
                lore.add(Text.fill(cfg().str(f < 0 ? "tags.filter.line-selected" : "tags.filter.line", "%name%"),
                        "name", cfg().str("tags.filter.all", "All")));
                for (int r = 0; r < rarities.size(); r++) {
                    lore.add(Text.fill(cfg().str(f == r ? "tags.filter.line-selected" : "tags.filter.line", "%name%"),
                            "name", cfg().str("tags.rarities." + rarities.get(r), rarities.get(r))));
                }
                lore.addAll(cfg().list("tags.filter.lore-bottom"));
                pane.footer(2, Icons.of(Material.HOPPER, cfg().str("tags.filter.name", "&eFilter"), lore), click -> {
                    int next = f + 1 >= rarities.size() ? -1 : f + 1;
                    filter.put(u, next);
                    pane.redraw();
                });
            }
        }
    }

    private ItemStack item(Player p, Type t, String id, boolean selected) {
        Cfg e = entry(t, id);
        boolean owned = owns(p, t, id);
        long price = Math.max(0, e.longValue("price", 0));
        Object[] ph = {"name", e.str("name", id), "display", e.str("display", ""), "price", Numbers.grouped(price),
                "player", p.getName(), "color", e.str("color", ""),
                "rarity", cfg().str("tags.rarities." + e.str("rarity", ""), e.str("rarity", "")),
                "tier", e.str("tier", "")};
        List<String> lore = new ArrayList<>(Text.fill(cfg().list(t.key + ".item-lore"), ph));
        lore.addAll(Text.fill(e.list("lore"), ph));
        if (t == Type.KILL_MESSAGES) {
            for (String m : e.list("messages")) {
                lore.add(Text.fill(cfg().str("kill-messages.message-line", "&7- %line%"), "line",
                        Text.fill(m, "killer", p.getName(), "victim", cfg().str("kill-messages.preview-victim", "Steve"))));
            }
        }
        lore.add("");
        String state = selected ? "selected" : owned ? "owned" : price > 0 ? "buy" : "locked";
        lore.addAll(Text.fill(cfg().list("states." + state), ph));
        ItemStack item = Icons.of(ItemSpec.material(e.str("material", t.icon.name()), t.icon),
                Text.fill(cfg().str(t.key + ".item-name", "%name%"), ph), lore);
        if (selected) {
            ItemMeta meta = item.getItemMeta();
            meta.setEnchantmentGlintOverride(true);
            item.setItemMeta(meta);
        }
        return item;
    }

    private void click(Player p, Type t, String id, MenuTab.Pane pane) {
        UUID u = p.getUniqueId();
        Cfg e = entry(t, id);
        if (e == null) return;
        if (id.equals(selected(u, t))) {
            select(p, t, null);
            plugin.messages().send(p, "cosmetic-cleared");
            plugin.sounds().click(p);
            pane.redraw();
            return;
        }
        if (owns(p, t, id)) {
            select(p, t, id);
            plugin.messages().send(p, "cosmetic-selected", "name", e.str("name", id));
            plugin.sounds().success(p);
            pane.redraw();
            return;
        }
        long price = Math.max(0, e.longValue("price", 0));
        if (price <= 0) {
            plugin.messages().send(p, "cosmetic-locked");
            plugin.sounds().error(p);
            return;
        }
        long now = System.currentTimeMillis();
        String key = t.key + "." + id;
        if (!key.equals(confirm.get(u)) || confirmUntil.getOrDefault(u, 0L) < now) {
            confirm.put(u, key);
            confirmUntil.put(u, now + 5000);
            plugin.messages().send(p, "cosmetic-confirm", "name", e.str("name", id), "price", Numbers.grouped(price));
            return;
        }
        confirm.remove(u);
        if (!plugin.xu().take(p, price)) return;
        plugin.profiles().set(u, "cos." + key, 1);
        select(p, t, id);
        plugin.messages().send(p, "cosmetic-bought", "name", e.str("name", id), "price", Numbers.grouped(price));
        plugin.sounds().success(p);
        pane.redraw();
    }
}
