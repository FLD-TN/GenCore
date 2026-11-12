package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** {@code /mail} opens the Mail tab, {@code /mail send <player>} the gift box for that player (offline too). */
public final class MailCommand implements TabExecutor {

    private final GenCorePlugin plugin;

    public MailCommand(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only");
            return true;
        }
        // GenPvP: no /mail send (dupe risk); /mail collects the server deliveries
        if (!plugin.gui().bool("mail.player-send", false)) {
            if (plugin.mailbox().of(p.getUniqueId()).isEmpty()) plugin.messages().send(p, "mail-empty");
            else plugin.mailbox().deliver(p);
            return true;
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("send")) {
            OfflinePlayer target = Bukkit.getPlayerExact(args[1]);
            if (target == null) target = Bukkit.getOfflinePlayerIfCached(args[1]);
            if (target == null || (!target.hasPlayedBefore() && !target.isOnline())) {
                plugin.messages().send(p, "player-not-found", "player", args[1]);
                return true;
            }
            plugin.mailbox().openBox(p, target);
            return true;
        }
        if (!plugin.menus().openTab(p, "mail")) plugin.messages().send(p, "mail-usage");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) out.add("send");
        else if (args.length == 2 && args[0].equalsIgnoreCase("send")) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase().startsWith(args[1].toLowerCase())) out.add(p.getName());
            }
        }
        return out;
    }
}
