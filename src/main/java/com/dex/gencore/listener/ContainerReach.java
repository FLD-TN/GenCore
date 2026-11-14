package com.dex.gencore.listener;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Pika: containers (chests, hoppers, barrels, shulkers, furnaces...) open only from close by
 * ({@code container-reach.max-distance}, eyes to block centre) and only when nothing solid is in between, so loot
 * cannot be taken through walls / gaps of a base or from outside a shielded cube (vanilla checks only ~4.5 blocks and
 * no walls; hacked clients send the open packet for hidden chests).
 */
public final class ContainerReach implements Listener {

    private final GenCorePlugin plugin;
    /** player -> last message time (no spam) */
    private final Map<UUID, Long> told = new HashMap<>();

    public ContainerReach(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg c() {
        return plugin.cfg();
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = false)
    public void onOpen(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        Block block = event.getClickedBlock();
        if (block == null || !c().bool("container-reach.enabled", true)) return;
        if (!(block.getState(false) instanceof Container)) return;
        Player p = event.getPlayer();
        // sneaking with a block in hand places it, nothing opens
        if (p.isSneaking() && !p.getInventory().getItemInMainHand().getType().isAir()) return;
        if (p.hasPermission("gencore.container.bypass")) return;
        if (c().bool("container-reach.base-world-only", true) && !plugin.rules().isBaseWorld(block.getWorld().getName())) {
            return;
        }
        Location eye = p.getEyeLocation();
        Location centre = block.getLocation().add(0.5, 0.5, 0.5);
        double max = c().num("container-reach.max-distance", 3.0);
        double dist = eye.distance(centre);
        if (dist > max) {
            deny(event, p, "container-too-far");
            return;
        }
        if (c().bool("container-reach.line-of-sight", true) && !seen(eye, centre, dist, block)) {
            deny(event, p, "container-not-visible");
        }
    }

    /** The first block hit on the way from the eyes to the centre is this container (or its double chest half). */
    private static boolean seen(Location eye, Location centre, double dist, Block target) {
        Vector dir = centre.toVector().subtract(eye.toVector());
        if (dir.lengthSquared() < 0.0001) return true;
        RayTraceResult hit = eye.getWorld().rayTraceBlocks(eye, dir.normalize(), dist + 0.5,
                FluidCollisionMode.NEVER, true);
        if (hit == null || hit.getHitBlock() == null) return true;
        Block b = hit.getHitBlock();
        if (b.equals(target)) return true;
        // the other half of the same double chest
        if (b.getState(false) instanceof org.bukkit.block.Chest a && target.getState(false) instanceof org.bukkit.block.Chest t
                && a.getInventory().getHolder() instanceof DoubleChest da && t.getInventory().getHolder() instanceof DoubleChest dt) {
            return da.getLocation().equals(dt.getLocation());
        }
        return false;
    }

    private void deny(PlayerInteractEvent event, Player p, String key) {
        event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        long now = System.currentTimeMillis();
        Long last = told.get(p.getUniqueId());
        if (last == null || now - last > 1500) {
            if (told.size() > 500) told.clear();
            told.put(p.getUniqueId(), now);
            plugin.messages().actionbar(p, key);
        }
    }

    public void forget(UUID id) {
        told.remove(id);
    }
}
