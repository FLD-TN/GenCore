package com.dex.gencore.menu;

import com.dex.gencore.GenCorePlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerLoadEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@code commands} of menu.yml: a command per menu tab / group ({@code /kits} = Kits tab, {@code /cosmetics} = the
 * Cosmetics group). Registered once every plugin is enabled, so a command another plugin owns ({@code /tags},
 * {@code /level}...) is never taken: that one is skipped with a warning.
 */
public final class MenuCommands implements Listener {

    private final GenCorePlugin plugin;
    /** label -> target (tab id or group:id) of the commands registered here. */
    private final Map<String, String> ours = new HashMap<>();

    /** Commands a jar update removed: skipped while the server file still has their old target. */
    private static final Map<String, String> REMOVED = Map.ofEntries(
            Map.entry("goldshop", "group:goldshop"), // /shopxu (owner, 19/11/2026)
            Map.entry("shopitem", "xushop:items"), // /shopxu opens it (owner, 20/11/2026)
            Map.entry("killstreak", "killstreak"), Map.entry("ks", "killstreak"), // tab removed (19/11/2026)
            // clan commands say "clan", not "team" (owner, 19/11/2026)
            // (/clan member, /clan manage, /clan logs, /clan top, /clan payouts of GenClans)
            Map.entry("team", "group:team"), Map.entry("teamtop", "team-top"),
            Map.entry("teamlogs", "team-logs"), Map.entry("teammembers", "team-members"),
            Map.entry("teammanage", "team-manage"));

    public MenuCommands(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onLoad(ServerLoadEvent event) {
        register();
    }

    /** Adds the commands of menu.yml not registered yet (targets of existing ones follow the file). */
    public void register() {
        CommandMap map = Bukkit.getCommandMap();
        boolean added = false;
        for (String label : plugin.menuCfg().keys("commands")) {
            String target = plugin.menuCfg().str("commands." + label, "").trim();
            String l = label.toLowerCase(Locale.ROOT);
            if (target.isEmpty() || target.equals(REMOVED.get(l))) continue;
            if (ours.containsKey(l)) {
                ours.put(l, target);
                continue;
            }
            if (map.getCommand(l) != null) {
                plugin.getLogger().warning("[menu.yml] commands: /" + l + " already belongs to another plugin, skipped");
                continue;
            }
            ours.put(l, target);
            map.register(l, "gencore", new Command(l) {
                @Override
                public boolean execute(CommandSender sender, String used, String[] args) {
                    if (!(sender instanceof Player p)) {
                        sender.sendMessage("Players only");
                        return true;
                    }
                    open(p, ours.getOrDefault(l, ""));
                    return true;
                }

                @Override
                public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
                    return List.of();
                }
            });
            added = true;
        }
        if (added) for (Player p : Bukkit.getOnlinePlayers()) p.updateCommands();
    }

    private void open(Player p, String target) {
        boolean ok = target.startsWith("group:")
                ? plugin.menus().openGroup(p, target.substring(6))
                : plugin.menus().openTab(p, target);
        // the tab's plugin is not installed / the tab is hidden: the menu as usual
        if (!ok) plugin.menus().open(p);
    }
}
