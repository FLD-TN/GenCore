package com.dex.gencore.command;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Types;
import com.dex.gencore.gui.ConfirmMenu;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.util.Numbers;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;

/**
 * {@code /gen sell} (owner 03/12/2026): sells the generator item stack in hand back for {@code gen-sell.percent}
 * (20) % of its base shop price (the price of types, not the week's discounted one). Not while in combat; asks first
 * (the confirm box, unless turned off in /settings) and sells only if the same stack is still in that slot.
 */
public final class GenCommand implements TabExecutor {

    private final GenCorePlugin plugin;

    public GenCommand(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private double percent() {
        return Math.max(0, Math.min(100, plugin.cfg().num("gen-sell.percent", 20)));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only");
            return true;
        }
        // owner 03/12/2026: the button of the "remove your shield to raid" prompt (RaidGate)
        if (args.length > 0 && args[0].equalsIgnoreCase("xoakhien")) {
            plugin.raidGate().removeShieldToRaid(p);
            return true;
        }
        if (args.length == 0 || !args[0].equalsIgnoreCase("sell")) {
            plugin.messages().send(p, "gen-sell-usage", "percent", Numbers.grouped((long) percent()));
            return true;
        }
        if (plugin.inCombat(p)) {
            plugin.messages().send(p, "sell-in-combat", "seconds", com.dex.gencore.api.GenMenuApi.combatSecondsLeft(p));
            plugin.sounds().error(p);
            return true;
        }
        int slot = p.getInventory().getHeldItemSlot();
        ItemStack hand = p.getInventory().getItem(slot);
        Types.Generator g = generator(hand);
        if (g == null) {
            plugin.messages().send(p, "gen-sell-hold");
            plugin.sounds().error(p);
            return true;
        }
        ItemStack snapshot = hand.clone();
        int amount = snapshot.getAmount();
        double money = g.price() * percent() / 100.0 * amount;
        String name = "&fx" + amount + " " + g.name();
        ConfirmMenu.ask(plugin, p, "sell-gen", name, Numbers.money(money),
                () -> sell(p, slot, snapshot, g, money), null, null);
        return true;
    }

    private Types.Generator generator(ItemStack item) {
        if (item == null || item.isEmpty() || !plugin.items().is(item, GenItems.Kind.GENERATOR)) return null;
        return plugin.types().generator(plugin.items().id(item));
    }

    private void sell(Player p, int slot, ItemStack snapshot, Types.Generator g, double money) {
        if (!p.isOnline()) return;
        if (plugin.inCombat(p)) {
            plugin.messages().send(p, "sell-in-combat", "seconds", com.dex.gencore.api.GenMenuApi.combatSecondsLeft(p));
            plugin.sounds().error(p);
            return;
        }
        // the stack may have been moved / changed while the confirm box was open
        ItemStack now = p.getInventory().getItem(slot);
        if (now == null || !now.isSimilar(snapshot) || now.getAmount() != snapshot.getAmount()) {
            plugin.messages().send(p, "gen-sell-changed");
            plugin.sounds().error(p);
            return;
        }
        p.getInventory().setItem(slot, null);
        plugin.money().give(p, money);
        plugin.messages().send(p, "gen-sold", "amount", snapshot.getAmount(), "name", g.name(),
                "money", Numbers.money(money));
        plugin.sounds().sell(p);
        plugin.getLogger().info(p.getName() + " sold x" + snapshot.getAmount() + " " + g.id() + " for " + money);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return List.of();
        String a = args[0].toLowerCase(Locale.ROOT);
        return List.of("sell", "xoakhien").stream().filter(s -> s.startsWith(a)).toList();
    }
}
