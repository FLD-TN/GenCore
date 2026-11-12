package com.dex.gencore.gui;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.season.WeekClock;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.world.PlayerData;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;

/**
 * Buying a raid shield for the whole clan: one button per duration of {@code shield.options}. Blocked while a
 * shield runs or cools down, and for {@code shield.clan-join-hours} after joining the clan.
 */
public final class ShieldMenu extends Gui {

    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16};

    private final GenCorePlugin plugin;

    public ShieldMenu(GenCorePlugin plugin, Player viewer) {
        super(viewer);
        this.plugin = plugin;
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    protected int rows() {
        return 3;
    }

    @Override
    protected String title() {
        return gui().str("shield-menu.title", "Raid shield");
    }

    @Override
    protected void draw() {
        ItemFill.fill(this, Icons.filler(Material.GRAY_STAINED_GLASS_PANE), rows());
        UUID clan = plugin.clans().clanOf(viewer.getUniqueId());
        if (clan == null) return;
        long active = plugin.shields().activeLeft(clan);
        long cooldown = plugin.shields().cooldownLeft(clan);
        set(4, Icons.of(gui(), active > 0 ? "shield-menu.status-on" : "shield-menu.status-off", Material.SHIELD,
                "time", WeekClock.duration(active), "cooldown", WeekClock.duration(cooldown)), null);
        int i = 0;
        for (Map.Entry<Integer, Double> o : plugin.more().shieldOptions().entrySet()) {
            if (i >= SLOTS.length) break;
            int hours = o.getKey();
            double price = o.getValue();
            set(SLOTS[i++], Icons.of(gui(), "shield-menu.option", Material.SHIELD, "hours", hours,
                    "price", Numbers.money(price)), click -> buy(clan, hours, price));
        }
    }

    private void buy(UUID clan, int hours, double price) {
        long joined = plugin.playerData().getLong(viewer.getUniqueId(), PlayerData.CLAN_JOINED, 0);
        long wait = joined + (long) (plugin.more().shieldClanJoinHours() * 3_600_000L) - System.currentTimeMillis();
        if (joined > 0 && wait > 0) {
            plugin.messages().send(viewer, "shield-new-member", "time", WeekClock.duration(wait));
            plugin.sounds().error(viewer);
            return;
        }
        long cooldown = plugin.shields().cooldownLeft(clan);
        if (cooldown > 0) {
            plugin.messages().send(viewer, "shield-cooldown", "time", WeekClock.duration(cooldown));
            plugin.sounds().error(viewer);
            return;
        }
        if (!plugin.season().defenses()) {
            plugin.messages().send(viewer, "shield-eotw");
            plugin.sounds().error(viewer);
            return;
        }
        if (!plugin.money().take(viewer, price)) {
            plugin.messages().send(viewer, "not-enough-money", "price", Numbers.money(price),
                    "balance", Numbers.money(plugin.money().balance(viewer)));
            plugin.sounds().error(viewer);
            return;
        }
        plugin.shields().start(clan, hours * 3_600_000L, (long) (plugin.more().shieldCooldownHours() * 3_600_000L));
        for (UUID m : plugin.clans().members(clan)) {
            Player p = org.bukkit.Bukkit.getPlayer(m);
            if (p != null) plugin.messages().send(p, "shield-started", "player", viewer.getName(), "hours", hours);
        }
        plugin.sounds().success(viewer);
        refresh();
    }
}
