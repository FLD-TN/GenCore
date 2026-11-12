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
 * Time is counted every minute for online players (season: player data; lifetime: stats).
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
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID u = p.getUniqueId();
            plugin.playerData().set(u, SECONDS, seconds(u) + 60);
            plugin.stats().add(u, Stats.PLAYTIME, 60);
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
                return plugin.gui().str("playtime.title", "Playtime Rewards");
            }

            @Override
            public int pages(Player viewer) {
                return Paging.pages(ids().size(), CONTENT);
            }

            @Override
            public void render(Player viewer, int page, Pane pane) {
                UUID u = viewer.getUniqueId();
                List<String> ids = ids();
                int claimed = claimed(u);
                long have = seconds(u);
                for (int i = 0; i < CONTENT; i++) {
                    int index = page * CONTENT + i;
                    if (index >= ids.size()) break;
                    String id = ids.get(index);
                    Cfg e = cfg().section("rewards." + id);
                    long need = need(id);
                    String state = index < claimed ? "claimed" : have < need ? "locked"
                            : index == claimed ? "ready" : "previous";
                    Object[] ph = {"name", e.str("name", id), "need", WeekClock.duration(need * 1000),
                            "have", WeekClock.duration(have * 1000)};
                    List<String> lore = new ArrayList<>(Text.fill(plugin.gui().list("playtime.lore"), ph));
                    lore.addAll(e.list("rewards"));
                    lore.add("");
                    lore.add(Text.fill(plugin.gui().str("playtime." + state, state), ph));
                    Material m = state.equals("locked")
                            ? ItemSpec.material(plugin.gui().str("playtime.locked-material", "RED_STAINED_GLASS_PANE"), Material.RED_STAINED_GLASS_PANE)
                            : ItemSpec.material(e.str("material", "CHEST"), Material.CHEST);
                    ItemStack item = Icons.of(m, Text.fill(plugin.gui().str("playtime.name", "&e%name%"), ph), lore);
                    if (state.equals("ready")) {
                        ItemMeta meta = item.getItemMeta();
                        meta.setEnchantmentGlintOverride(true);
                        item.setItemMeta(meta);
                    }
                    final int idx = index;
                    pane.content(i, item, click -> {
                        if (click == ClickType.LEFT) claim(viewer, idx, pane);
                    });
                }
            }
        };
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
