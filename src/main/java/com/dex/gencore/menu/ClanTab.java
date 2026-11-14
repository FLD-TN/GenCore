package com.dex.gencore.menu;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.clan.ClanBridge;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.world.Cubes;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.UUID;

/**
 * {@code clan}: the player's clan at a glance (members, slots, allies, cubes) with buttons into GenClans
 * ({@code /clan}, {@code /clan ally}, {@code /clan nangcap}).
 */
public final class ClanTab implements MenuTab {

    private final GenCorePlugin plugin;

    public ClanTab(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    public String id() {
        return "clan";
    }

    @Override
    public ItemStack icon(Player viewer) {
        return Icons.of(gui(), "tabs.clan", Material.WHITE_BANNER);
    }

    @Override
    public String title(Player viewer) {
        return gui().str("tabs.clan.title", "Clan");
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
        UUID clan = plugin.clans().clanOf(viewer.getUniqueId());
        ClanBridge.ClanInfo info = clan == null ? null : plugin.clans().info(clan);
        if (info == null) {
            pane.content(com.dex.gencore.gui.Layout.tab(gui(), "clan").slot('I'), Icons.of(gui(), "clan.none", Material.GRAY_BANNER), click -> run(viewer, "clan"));
            return;
        }
        List<Cubes.Claim> cubes = plugin.cubes().of(clan);
        String leader = Bukkit.getOfflinePlayer(info.leader()).getName();
        var l = com.dex.gencore.gui.Layout.tab(gui(), "clan");
        pane.content(l.slot('I'), Icons.of(gui(), "clan.info", Material.WHITE_BANNER, "clan", info.name(),
                "leader", leader == null ? "?" : leader, "members", info.members(), "slots", info.slots(),
                "allies", info.allies().size(), "cubes", cubes.size(), "points", Numbers.grouped(info.points())),
                click -> run(viewer, "clan"));
        pane.content(l.slot('A'), Icons.of(gui(), "clan.allies", Material.TOTEM_OF_UNDYING, "allies", info.allies().size()),
                click -> run(viewer, "clan ally"));
        pane.content(l.slot('S'), Icons.of(gui(), "clan.slots", Material.EXPERIENCE_BOTTLE, "slots", info.slots()),
                click -> run(viewer, "clan nangcap"));
        pane.content(l.slot('C'), Icons.of(gui(), "clan.chat", Material.WRITABLE_BOOK), null);
    }

    private void run(Player p, String command) {
        p.closeInventory();
        p.performCommand(command);
    }
}
