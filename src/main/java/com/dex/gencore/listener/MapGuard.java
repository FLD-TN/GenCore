package com.dex.gencore.listener;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.MapArea;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.world.WorldLoadEvent;

/**
 * The base world as a map, not a survival world:
 * <ul>
 *     <li>{@code world.block-portals}: nether / end portals do nothing (nobody goes through, no zombified piglins
 *     spawned by the portal blocks), so a decorative portal of the spawn stays harmless;</li>
 *     <li>{@code world.border}: the world border is set around the play area ({@code world.area} + padding).</li>
 * </ul>
 */
public final class MapGuard implements Listener {

    private final GenCorePlugin plugin;

    public MapGuard(GenCorePlugin plugin) {
        this.plugin = plugin;
        applyBorder(plugin);
    }

    private boolean guarded(World w) {
        if (w == null || !plugin.map().blockPortals()) return false;
        return plugin.rules().isBaseWorld(w.getName()) || plugin.settings().spawnWorld().equalsIgnoreCase(w.getName());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPortalSpawn(CreatureSpawnEvent event) {
        if (event.getSpawnReason() == CreatureSpawnEvent.SpawnReason.NETHER_PORTAL && guarded(event.getLocation().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerPortal(PlayerPortalEvent event) {
        if (guarded(event.getFrom().getWorld())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent event) {
        if (guarded(event.getFrom().getWorld())) event.setCancelled(true);
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        if (plugin.rules().isBaseWorld(event.getWorld().getName())) applyBorder(plugin);
    }

    /** Sets the border of the base world when {@code world.border.enabled} (nothing when the world is not loaded). */
    public static void applyBorder(GenCorePlugin plugin) {
        MapArea m = plugin.map();
        if (m == null || !m.setBorder()) return;
        World w = Bukkit.getWorld(plugin.settings().baseWorld());
        if (w == null) return;
        WorldBorder b = w.getWorldBorder();
        if (b.getCenter().getX() == m.centerX() && b.getCenter().getZ() == m.centerZ() && b.getSize() == m.borderSize()) return;
        b.setCenter(m.centerX(), m.centerZ());
        b.setSize(m.borderSize());
        plugin.getLogger().info("World border of " + w.getName() + ": centre " + m.centerX() + " " + m.centerZ()
                + ", size " + (int) m.borderSize());
    }
}
