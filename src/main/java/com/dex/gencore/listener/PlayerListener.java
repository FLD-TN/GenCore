package com.dex.gencore.listener;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.world.Beacons;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.UUID;

/**
 * The fixed menu item (hotbar slot 9 by default): given on join, respawn and world change, never moved, dropped
 * or lost. Also respawn beacons and no PvP in spawn.
 */
public final class PlayerListener implements Listener {

    private final GenCorePlugin plugin;

    public PlayerListener(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isMenu(ItemStack item) {
        return plugin.items().is(item, GenItems.Kind.MENU);
    }

    /** Puts the menu item in its slot (moving what was there) and removes copies elsewhere. */
    public void giveMenuItem(Player p) {
        PlayerInventory inv = p.getInventory();
        if (plugin.profiles().has(p.getUniqueId(), com.dex.gencore.gui.SettingsMenu.NO_MENU_ITEM)) {
            // turned off in /settings: no menu item at all (/menu still works)
            for (int i = 0; i < inv.getSize(); i++) if (isMenu(inv.getItem(i))) inv.setItem(i, null);
            return;
        }
        int slot = plugin.items().menuSlot();
        for (int i = 0; i < inv.getSize(); i++) {
            if (i != slot && isMenu(inv.getItem(i))) inv.setItem(i, null);
        }
        ItemStack current = inv.getItem(slot);
        if (isMenu(current)) {
            inv.setItem(slot, plugin.items().menuItem());
            return;
        }
        inv.setItem(slot, plugin.items().menuItem());
        if (current != null && !current.getType().isAir()) {
            for (ItemStack left : inv.addItem(current).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
    }

    /** A map reset is running (players were kicked, the server restarts): nobody joins until it is back. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPreLogin(org.bukkit.event.player.AsyncPlayerPreLoginEvent event) {
        if (plugin.resetService() != null && plugin.resetService().resetting()) {
            event.disallow(org.bukkit.event.player.AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    com.dex.gencore.util.Text.color(plugin.more().resetKickMessage()));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        giveMenuItem(event.getPlayer());
        com.dex.gencore.menu.EnchantTab.recover(plugin, event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        plugin.menus().forget(event.getPlayer());
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        giveMenuItem(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        if (event.getAction() == Action.PHYSICAL) return;
        if (!isMenu(event.getItem())) return;
        event.setCancelled(true);
        if (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            plugin.menus().open(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrop(PlayerDropItemEvent event) {
        if (isMenu(event.getItemDrop().getItemStack())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (isMenu(event.getMainHandItem()) || isMenu(event.getOffHandItem())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player p)) return;
        boolean menuItem = isMenu(event.getCurrentItem()) || isMenu(event.getCursor());
        if (event.getClick() == ClickType.NUMBER_KEY) {
            menuItem |= isMenu(p.getInventory().getItem(event.getHotbarButton()));
        }
        if (event.getClick() == ClickType.SWAP_OFFHAND) menuItem |= isMenu(p.getInventory().getItemInOffHand());
        if (!menuItem) return;
        event.setCancelled(true);
        // clicking it in the player's own inventory screen opens the menu too
        if ((event.getAction() == InventoryAction.PICKUP_HALF || event.getAction() == InventoryAction.PICKUP_ALL)
                && isMenu(event.getCurrentItem())
                && event.getView().getTopInventory().getType() == org.bukkit.event.inventory.InventoryType.CRAFTING) {
            plugin.getServer().getScheduler().runTask(plugin, () -> plugin.menus().open(p));
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrag(InventoryDragEvent event) {
        if (isMenu(event.getOldCursor())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(this::isMenu);
    }

    // ------------------------------------------------------------------ respawn beacons

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        plugin.getServer().getScheduler().runTask(plugin, () -> giveMenuItem(p));
        Location at = beacon(plugin.beacons().personal(p.getUniqueId()), p);
        if (at == null) {
            UUID clan = plugin.clans().clanOf(p.getUniqueId());
            if (clan != null) at = beacon(plugin.beacons().clan(clan), p);
        }
        if (at != null) event.setRespawnLocation(at);
    }

    /** Above a beacon that still stands in a cube of the player's clan, else {@code null}. */
    private Location beacon(Beacons.Beacon b, Player p) {
        if (b == null) return null;
        Block block = b.pos().block();
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        if (block == null || clan == null || !plugin.rules().active(b.pos(), clan)) return null;
        Location at = block.getLocation().add(0.5, 1, 0.5);
        at.setYaw(p.getLocation().getYaw());
        return at;
    }

    // ------------------------------------------------------------------ spawn

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPvp(EntityDamageByEntityEvent event) {
        if (!plugin.settings().spawnNoPvp() || !(event.getEntity() instanceof Player victim)) return;
        // arrows, potions, lingering clouds, tamed pets, lit TNT: the player behind them
        Player attacker = com.dex.gencore.util.Attackers.of(event.getDamager());
        if (attacker == null || attacker.equals(victim)) return;
        // no hitting from inside spawn either (safe zone camping)
        if (plugin.rules().inSpawn(BlockPos.of(victim.getLocation()))
                || plugin.rules().inSpawn(BlockPos.of(attacker.getLocation()))) {
            event.setCancelled(true);
            return;
        }
        // peace and after the season: no PvP in the base world
        if (plugin.rules().isBaseWorld(victim.getWorld().getName()) && !plugin.season().pvp()) {
            event.setCancelled(true);
            plugin.messages().actionbar(attacker, "pvp-peace");
        }
    }
}
