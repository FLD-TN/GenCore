package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.profile.Stats;
import com.dex.gencore.season.WeekClock;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Playtime rewards ({@code playtime.yml}): free rewards at play time milestones of the season, claimed in order.
 * Time is counted every minute for online players (season: player data; lifetime: stats), not while EssentialsX
 * says the player is AFK ({@code /afk} or its auto-afk after idling) unless {@code count-afk: true}.
 */
public final class Playtime {

    public static final String SECONDS = "playtime";
    public static final String CLAIMED = "playtime-claimed";

    private final GenCorePlugin plugin;

    public Playtime(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg cfg() {
        return plugin.playtimeCfg();
    }

    /** Every minute. */
    public void tick() {
        // GenPlayTime counts play time now
        if (com.dex.gencore.api.GenMenuApi.playtimeProvider() != null) return;
        boolean countAfk = cfg().bool("count-afk", false);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!countAfk && afk(p)) continue;
            UUID u = p.getUniqueId();
            plugin.playerData().set(u, SECONDS, seconds(u) + 60);
            plugin.stats().add(u, Stats.PLAYTIME, 60);
        }
    }

    // EssentialsX methods, looked up once (the check runs once a minute per online player)
    private static org.bukkit.plugin.Plugin essentials;
    private static java.lang.reflect.Method getUser;
    private static java.lang.reflect.Method isAfk;

    /** EssentialsX AFK ({@code /afk}, or idle longer than its auto-afk); false without EssentialsX. */
    public static boolean afk(Player p) {
        org.bukkit.plugin.Plugin ess = Bukkit.getPluginManager().getPlugin("Essentials");
        if (ess == null || !ess.isEnabled()) return false;
        try {
            if (ess != essentials || getUser == null) {
                getUser = ess.getClass().getMethod("getUser", Player.class);
                isAfk = getUser.getReturnType().getMethod("isAfk");
                essentials = ess;
            }
            Object user = getUser.invoke(ess, p);
            return user != null && Boolean.TRUE.equals(isAfk.invoke(user));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            getUser = null;
            return false;
        }
    }

    public long seconds(UUID p) {
        return plugin.playerData().getLong(p, SECONDS, 0);
    }

    /** Milestones claimed so far (they are claimed in order). */
    public int claimed(UUID p) {
        return (int) plugin.playerData().getLong(p, CLAIMED, 0);
    }

    private List<String> ids() {
        return cfg().keys("rewards");
    }

    private long need(String id) {
        return Math.max(0, cfg().longValue("rewards." + id + ".minutes", 0)) * 60;
    }

    public int ready(UUID p) {
        int n = 0;
        List<String> ids = ids();
        for (int i = claimed(p); i < ids.size(); i++) if (seconds(p) >= need(ids.get(i))) n++;
        return n;
    }

    public MenuTab tab() {
        return new MenuTab() {
            @Override
            public String id() {
                return "playtime";
            }

            @Override
            public ItemStack icon(Player viewer) {
                return Icons.of(plugin.gui(), "playtime.tab", Material.CLOCK,
                        "time", WeekClock.duration(seconds(viewer.getUniqueId()) * 1000),
                        "ready", ready(viewer.getUniqueId()));
            }

            @Override
            public String title(Player viewer) {
                return plugin.gui().str("playtime.title", "Quà online");
            }

            @Override
            public int pages(Player viewer) {
                return Paging.pages(ids().size(), slots().size());
            }

            @Override
            public void render(Player viewer, int page, Pane pane) {
                UUID u = viewer.getUniqueId();
                List<String> ids = ids();
                List<Integer> slots = slots();
                int claimed = claimed(u);
                long have = seconds(u);
                for (int i = 0; i < slots.size(); i++) {
                    int index = page * slots.size() + i;
                    if (index >= ids.size()) break;
                    String id = ids.get(index);
                    Cfg e = cfg().section("rewards." + id);
                    long need = need(id);
                    String state = index < claimed ? "claimed" : have < need ? "locked"
                            : index == claimed ? "ready" : "previous";
                    Object[] ph = {"name", e.str("name", id), "need", longDuration(need), "have", longDuration(have)};
                    List<String> lore = new ArrayList<>(Text.fill(plugin.gui().list("playtime.lore"), ph));
                    for (String r : e.list("rewards")) {
                        lore.add(Text.fill(plugin.gui().str("playtime.reward-line", "&7▪ %reward%"), "reward", r));
                    }
                    lore.add("");
                    lore.add(Text.fill(plugin.gui().str("playtime." + state, state), ph));
                    Material m = ItemSpec.material(plugin.gui().str("playtime.material-" + state,
                            state.equals("claimed") ? "MINECART" : state.equals("locked") ? "RED_STAINED_GLASS_PANE"
                                    : "CHEST_MINECART"), Material.CHEST_MINECART);
                    ItemStack item = Icons.of(m, Text.fill(plugin.gui().str("playtime.name", "&#59AEEE&l%name%"), ph), lore);
                    if (state.equals("ready")) {
                        ItemMeta meta = item.getItemMeta();
                        meta.setEnchantmentGlintOverride(true);
                        item.setItemMeta(meta);
                    }
                    final int idx = index;
                    pane.slot(slots.get(i), item, click -> {
                        if (click == ClickType.LEFT) claim(viewer, idx, pane);
                    });
                }
                // slot 50: Information with the time to the next reward
                String next;
                if (claimed >= ids.size()) next = plugin.gui().str("playtime.info.all-claimed", "Đã nhận hết quà!");
                else if (have >= need(ids.get(claimed))) next = plugin.gui().str("playtime.info.unclaimed", "Có quà chưa nhận!");
                else next = longDuration(need(ids.get(claimed)) - have);
                pane.slot(50, Icons.of(plugin.gui(), "playtime.info", Material.BOOK, "next", next), null);
            }
        };
    }

    /** Pika path through the menu (gui.yml playtime.slots): down, across, up, across... */
    private List<Integer> slots() {
        List<Integer> out = new ArrayList<>();
        for (String s : plugin.gui().list("playtime.slots")) {
            try {
                out.add(Integer.parseInt(s.trim()));
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        if (out.isEmpty()) {
            for (int s : new int[]{2, 11, 20, 29, 38, 39, 40, 31, 22, 13, 4, 5, 6, 15, 24, 33, 42, 43, 44, 35, 26, 17, 8}) {
                out.add(s);
            }
        }
        return out;
    }

    /** "9 hours 40 minutes 44 seconds", "1 day 6 hours" (gui.yml playtime.units). */
    public String longDuration(long seconds) {
        long[] v = {seconds / 86400, seconds % 86400 / 3600, seconds % 3600 / 60, seconds % 60};
        String[] one = {"day", "hour", "minute", "second"};
        String[] many = {"days", "hours", "minutes", "seconds"};
        String[] vi = {"ngày", "giờ", "phút", "giây"};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length; i++) {
            if (v[i] == 0) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(v[i]).append(' ').append(plugin.gui().str("playtime.units." + (v[i] == 1 ? one[i] : many[i]),
                    vi[i]));
        }
        return sb.length() == 0 ? "0 " + plugin.gui().str("playtime.units.seconds", "giây") : sb.toString();
    }

    private void claim(Player p, int index, MenuTab.Pane pane) {
        UUID u = p.getUniqueId();
        List<String> ids = ids();
        if (index >= ids.size()) return;
        int claimed = claimed(u);
        if (index < claimed) {
            plugin.messages().send(p, "playtime-claimed-already");
            return;
        }
        if (seconds(u) < need(ids.get(index))) {
            plugin.messages().send(p, "playtime-locked", "need", WeekClock.duration(need(ids.get(index)) * 1000));
            plugin.sounds().error(p);
            return;
        }
        if (index > claimed) {
            plugin.messages().send(p, "playtime-previous");
            plugin.sounds().error(p);
            return;
        }
        Cfg e = cfg().section("rewards." + ids.get(index));
        plugin.playerData().set(u, CLAIMED, claimed + 1);
        for (String c : e.list("commands")) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Text.fill(c, "player", p.getName()));
        plugin.messages().send(p, "playtime-claimed", "name", e.str("name", ids.get(index)));
        plugin.sounds().success(p);
        pane.redraw();
    }
}
