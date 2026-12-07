package com.dex.gencore.listener;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.gen.GenService;
import com.dex.gencore.gen.Piles;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.util.Numbers;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.Map;

/** Generator drops: piles picked up by players and hoppers, selling with a right click, no crafting with them. */
public final class DropListener implements Listener {

    private final GenCorePlugin plugin;
    /** player -> last pickup that did not fit (full inventory): the event fires every tick while standing on it. */
    private final java.util.Map<java.util.UUID, Long> full = new java.util.HashMap<>();

    public DropListener(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Owner 06/12/2026: anyone picks up any generator's drops, own clan or not, in every phase (config.yml
     * drops.anyone-pickup, default true). false = old rule: another team's drops only while that team can be raided
     * (not in peace, not shielded), allies never, /pvp off never.
     */
    private boolean mayTake(Player p, Piles.Pile pile) {
        if (plugin.cfg().bool("drops.anyone-pickup", true)) return true;
        var claim = plugin.cubes().claim(pile.key().cube());
        if (claim == null) return true;
        java.util.UUID mine = plugin.clans().clanOf(p.getUniqueId());
        if (claim.clan().equals(mine)) return true;
        if (mine != null && plugin.clans().friendly(mine, claim.clan())) return false;
        // /pvp off cannot raid, so no enemy drops either (owner 06/12/2026)
        if (com.dex.gencore.api.GenMenuApi.pvpOff(p)) return false;
        return plugin.raidGate().blocked(claim.clan()) == null;
    }

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        full.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPickup(EntityPickupItemEvent event) {
        Item item = event.getItem();
        if (!plugin.genService().isPileEntity(item)) return;
        event.setCancelled(true);
        if (!(event.getEntity() instanceof Player p)) return;
        Piles.Pile pile = plugin.genService().pileOf(item);
        if (pile == null) {
            item.remove();
            return;
        }
        if (!mayTake(p, pile)) return;
        Long last = full.get(p.getUniqueId());
        if (last != null && System.currentTimeMillis() - last < 1000) return;
        // /sell auto: the pile is sold instead of picked up (not while in combat)
        if (plugin.selling() != null && plugin.selling().auto(p) && !plugin.inCombat(p)) {
            com.dex.gencore.gen.GenService.Sale sale = plugin.genService().sellPile(p, pile);
            if (sale.items() > 0) plugin.selling().autoSold(p, sale);
            return;
        }
        if (plugin.genService().pickUp(p, pile) > 0) {
            plugin.sounds().pickup(p);
            full.remove(p.getUniqueId());
        } else {
            full.put(p.getUniqueId(), System.currentTimeMillis());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onHopper(InventoryPickupItemEvent event) {
        Item item = event.getItem();
        if (!plugin.genService().isPileEntity(item)) return;
        event.setCancelled(true);
        Piles.Pile pile = plugin.genService().pileOf(item);
        if (pile == null) return;
        Inventory inv = event.getInventory();
        // any hopper (or hopper minecart) takes the drops, like vanilla (owner 19/11/2026)
        var anchor = plugin.gens().anchor(pile.key().cube(), pile.key().type());
        if (anchor == null) return;
        int room = room(inv, plugin.items().drop(plugin.types().generator(pile.key().type()), 1));
        ItemStack stack = plugin.genService().hopperTake(pile, room);
        if (stack != null) {
            Map<Integer, ItemStack> left = inv.addItem(stack);
            // should never happen (room was counted): give the rest back
            for (ItemStack l : left.values()) plugin.piles().add(pile.key(), l.getAmount(), Long.MAX_VALUE);
        }
    }

    private static int room(Inventory inv, ItemStack like) {
        int room = 0;
        for (ItemStack s : inv.getStorageContents()) {
            if (s == null || s.getType().isAir()) room += like.getMaxStackSize();
            else if (s.isSimilar(like)) room += Math.max(0, s.getMaxStackSize() - s.getAmount());
            if (room >= 64) return 64;
        }
        return room;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onMerge(ItemMergeEvent event) {
        if (plugin.genService().isPileEntity(event.getEntity()) || plugin.genService().isPileEntity(event.getTarget())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDespawn(ItemDespawnEvent event) {
        if (plugin.genService().isPileEntity(event.getEntity())) event.setCancelled(true);
    }

    /** Right click with drops in hand sells the stack; shift + right click sells every drop of the inventory. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onSell(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = event.getPlayer();
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (!plugin.items().is(hand, GenItems.Kind.DROP)) return;
        event.setCancelled(true);
        if (plugin.inCombat(p)) {
            plugin.messages().send(p, "sell-in-combat", "seconds", com.dex.gencore.api.GenMenuApi.combatSecondsLeft(p));
            plugin.sounds().error(p);
            return;
        }
        boolean all = p.isSneaking() && plugin.settings().sellAllOnSneak();
        GenService.Sale sale = plugin.genService().sell(p, all);
        if (sale.items() <= 0) return;
        plugin.selling().announce(p, sale);
    }

    /**
     * Drops that are usable vanilla items (ender pearl, wind charge, snowball, eye of ender, food, wheat...) are only
     * for selling (owner 26/11/2026): the off hand cannot throw / eat / compost them (the main hand sells them).
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onUseOffHand(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.OFF_HAND) return;
        if (plugin.items().is(event.getPlayer().getInventory().getItemInOffHand(), GenItems.Kind.DROP)) {
            event.setCancelled(true);
        }
    }

    /** Feeding / breeding animals with a drop (wheat, melon...), either hand. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onUseOnEntity(org.bukkit.event.player.PlayerInteractEntityEvent event) {
        ItemStack held = event.getHand() == EquipmentSlot.OFF_HAND
                ? event.getPlayer().getInventory().getItemInOffHand()
                : event.getPlayer().getInventory().getItemInMainHand();
        if (plugin.items().is(held, GenItems.Kind.DROP)) event.setCancelled(true);
    }

    /** A dispenser / dropper shooting a drop (wind charge, snowball...). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDispense(org.bukkit.event.block.BlockDispenseEvent event) {
        if (plugin.items().is(event.getItem(), GenItems.Kind.DROP)) event.setCancelled(true);
    }

    /** Brewing with a drop as the ingredient (magma cream, glowstone dust, phantom membrane...). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBrew(org.bukkit.event.inventory.BrewEvent event) {
        if (plugin.items().is(event.getContents().getIngredient(), GenItems.Kind.DROP)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCraft(PrepareItemCraftEvent event) {
        for (ItemStack s : event.getInventory().getMatrix()) {
            if (s != null && plugin.items().kind(s) != null && plugin.items().kind(s) != GenItems.Kind.PICKAXE) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSmelt(FurnaceSmeltEvent event) {
        if (plugin.items().is(event.getSource(), GenItems.Kind.DROP)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFuel(FurnaceBurnEvent event) {
        if (plugin.items().is(event.getFuel(), GenItems.Kind.DROP)) event.setCancelled(true);
    }
}
