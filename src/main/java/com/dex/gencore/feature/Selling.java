package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.gen.GenService;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.util.Numbers;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Faster selling of generator drops:
 * <ul>
 *   <li>{@code /sell} or {@code /sell all} ({@code gencore.sell.all}): every drop of the inventory</li>
 *   <li>{@code /sell auto} ({@code gencore.sell.auto}): toggles auto-sell, drops picked up are sold at once</li>
 *   <li>Sell Wand (shop, anyone): right click a chest / barrel / shulker to sell the drops inside; limited uses</li>
 * </ul>
 */
public final class Selling implements TabExecutor, Listener {

    public static final String AUTO = "sell.auto";
    public static final String PERM_ALL = "gencore.sell.all";
    public static final String PERM_AUTO = "gencore.sell.auto";

    private final GenCorePlugin plugin;

    public Selling(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    /** Auto-sell is on and allowed for this player. */
    public boolean auto(Player p) {
        return p.hasPermission(PERM_AUTO) && plugin.profiles().has(p.getUniqueId(), AUTO);
    }

    /** Sales go to chat (with the prefix) so players keep a record of them. */
    public void announce(Player p, GenService.Sale sale) {
        plugin.messages().send(p, "sold-chat", "amount", Numbers.grouped(sale.items()),
                "money", Numbers.money(sale.money()));
        plugin.sounds().sell(p);
    }

    /** Auto-sell: sales of a few seconds are added up into one chat line (no spam on every pickup). */
    private final java.util.Map<java.util.UUID, double[]> pending = new java.util.HashMap<>();

    public void autoSold(Player p, GenService.Sale sale) {
        plugin.sounds().sell(p);
        double[] sum = pending.get(p.getUniqueId());
        if (sum != null) {
            sum[0] += sale.items();
            sum[1] += sale.money();
            return;
        }
        pending.put(p.getUniqueId(), new double[]{sale.items(), sale.money()});
        org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
            double[] s = pending.remove(p.getUniqueId());
            if (s == null || !p.isOnline()) return;
            plugin.messages().send(p, "sold-auto-chat", "amount", Numbers.grouped((long) s[0]),
                    "money", Numbers.money(s[1]));
        }, Math.max(20L, plugin.cfg().integer("sell.auto-summary-seconds", 5) * 20L));
    }

    // ------------------------------------------------------------------ /sell

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only");
            return true;
        }
        String sub = args.length == 0 ? "all" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "auto" -> {
                if (!p.hasPermission(PERM_AUTO)) {
                    plugin.messages().send(p, "sell-auto-no-perm");
                    plugin.sounds().error(p);
                    return true;
                }
                boolean on = !plugin.profiles().has(p.getUniqueId(), AUTO);
                plugin.profiles().set(p.getUniqueId(), AUTO, on ? "1" : null);
                plugin.messages().send(p, on ? "sell-auto-on" : "sell-auto-off");
                plugin.sounds().click(p);
            }
            case "all" -> {
                if (!p.hasPermission(PERM_ALL)) {
                    plugin.messages().send(p, "sell-all-no-perm");
                    plugin.sounds().error(p);
                    return true;
                }
                if (plugin.inCombat(p)) {
                    plugin.messages().send(p, "sell-in-combat");
                    plugin.sounds().error(p);
                    return true;
                }
                GenService.Sale sale = plugin.genService().sell(p, true);
                if (sale.items() <= 0) {
                    plugin.messages().send(p, "sell-nothing");
                    return true;
                }
                announce(p, sale);
            }
            default -> plugin.messages().send(p, "sell-usage");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            if (sender.hasPermission(PERM_ALL)) out.add("all");
            if (sender.hasPermission(PERM_AUTO)) out.add("auto");
        }
        return out;
    }

    // ------------------------------------------------------------------ sell wand

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onWand(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = event.getPlayer();
        ItemStack wand = p.getInventory().getItemInMainHand();
        if (!plugin.items().is(wand, GenItems.Kind.SELL_WAND)) return;
        // a wand never places / opens anything
        event.setCancelled(true);
        BlockState state = event.getClickedBlock() == null ? null : event.getClickedBlock().getState();
        if (!(state instanceof Container container)) {
            plugin.messages().send(p, "sell-wand-container");
            return;
        }
        // only containers in a cube of the player's own team (no remote selling of raided loot)
        java.util.UUID owner = plugin.cubes().owner(com.dex.gencore.util.BlockPos.of(event.getClickedBlock()));
        java.util.UUID mine = plugin.clans().clanOf(p.getUniqueId());
        if (mine == null) mine = p.getUniqueId();
        if (owner == null || !owner.equals(mine)) {
            plugin.messages().send(p, "sell-wand-denied");
            plugin.sounds().error(p);
            return;
        }
        if (plugin.inCombat(p)) {
            plugin.messages().send(p, "sell-in-combat");
            plugin.sounds().error(p);
            return;
        }
        double mult = Math.max(0, plugin.cfg().num("sell-wand.multiplier", 1.0));
        GenService.Sale sale = plugin.genService().sellInventory(p, container.getInventory(), mult);
        if (sale.items() <= 0) {
            plugin.messages().send(p, "sell-nothing");
            return;
        }
        int left = plugin.items().wandUse(wand);
        if (left <= 0) {
            p.getInventory().setItemInMainHand(null);
            plugin.messages().send(p, "sell-wand-broken");
        }
        announce(p, sale);
    }
}
