package com.dex.gencore.season;

import com.dex.gencore.GenCorePlugin;
import io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

/**
 * After the base map was made new (template restore with a restart, or GenMap in place), a player's saved position,
 * homes and /back point at the old map:
 * <ul>
 *     <li>a player who logged out in the base world before the reset appears at the world spawn (chosen before they
 *     show up: never inside a new wall, never in the air);</li>
 *     <li>on that first join they are sent to the Essentials spawn ({@code weekly-reset.spawn-command}) and their
 *     Essentials homes / last location in the base world are removed.</li>
 * </ul>
 */
public final class RestoreSpawn implements Listener {

    static final String SEEN = "restore-seen";

    private final GenCorePlugin plugin;
    private volatile long restoredAt;

    public RestoreSpawn(GenCorePlugin plugin, long restoredAt) {
        this.plugin = plugin;
        this.restoredAt = restoredAt;
    }

    /** The map was made new now, while the server runs (GenMap): players online are already at spawn. */
    public void liveReset(long at) {
        restoredAt = at;
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.profiles().set(p.getUniqueId(), SEEN, at);
            clearHomes(p);
        }
    }

    private boolean enabled() {
        return restoredAt > 0 && plugin.cfg().bool("weekly-reset.spawn-after-restore", true);
    }

    private boolean base(World w) {
        return w != null && w.getName().equalsIgnoreCase(plugin.settings().baseWorld());
    }

    /** {@code weekly-reset.spawn-every-world}: players in other worlds (warzone...) go to spawn too. */
    private boolean everyWorld() {
        return plugin.cfg().bool("weekly-reset.spawn-every-world", true);
    }

    /** Async, before the player is in the world: last seen before the reset and in the base world = world spawn. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSpawnLocation(AsyncPlayerSpawnLocationEvent event) {
        if (!enabled() || event.isNewPlayer()) return;
        Location at = event.getSpawnLocation();
        if (at == null || (!base(at.getWorld()) && !everyWorld())) return;
        UUID id = event.getConnection().getProfile().getId();
        if (id == null) return;
        OfflinePlayer op = Bukkit.getOfflinePlayer(id);
        if (op.getLastSeen() >= restoredAt) return;
        World w = base(at.getWorld()) ? at.getWorld() : Bukkit.getWorld(plugin.settings().baseWorld());
        if (w == null) return;
        event.setSpawnLocation(w.getSpawnLocation().add(0.5, 0, 0.5));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (!enabled()) return;
        Player p = event.getPlayer();
        UUID u = p.getUniqueId();
        if (plugin.profiles().getLong(u, SEEN, 0) >= restoredAt) return;
        plugin.profiles().set(u, SEEN, restoredAt);
        clearHomes(p);
        if (!base(p.getWorld()) && !everyWorld()) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) toSpawn(p);
        }, 2L);
    }

    public void toSpawn(Player p) {
        String cmd = plugin.cfg().str("weekly-reset.spawn-command", "spawn %player%").trim();
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        if (!cmd.isEmpty() && Bukkit.getPluginManager().isPluginEnabled("Essentials")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("%player%", p.getName()));
            return;
        }
        World w = Bukkit.getWorld(plugin.settings().baseWorld());
        if (w != null) p.teleport(w.getSpawnLocation().add(0.5, 0, 0.5));
    }

    /**
     * Essentials is running (its user files cannot be edited now): homes and the /back location in the base world are
     * removed through its own API (reflection, no hard dependency). Nothing happens without Essentials.
     */
    private void clearHomes(Player p) {
        if (!plugin.cfg().bool("weekly-reset.clear-essentials-homes", true)) return;
        var ess = Bukkit.getPluginManager().getPlugin("Essentials");
        if (ess == null || !ess.isEnabled()) return;
        try {
            Object user = ess.getClass().getMethod("getUser", UUID.class).invoke(ess, p.getUniqueId());
            if (user == null) return;
            Class<?> c = user.getClass();
            Method homes = c.getMethod("getHomes");
            Method home = c.getMethod("getHome", String.class);
            Method del = c.getMethod("delHome", String.class);
            for (Object name : List.copyOf((List<?>) homes.invoke(user))) {
                Object loc = home.invoke(user, String.valueOf(name));
                if (loc instanceof Location l && base(l.getWorld())) del.invoke(user, String.valueOf(name));
            }
            Object last = c.getMethod("getLastLocation").invoke(user);
            if (last instanceof Location l && base(l.getWorld())) {
                World w = l.getWorld();
                c.getMethod("setLastLocation", Location.class).invoke(user, w.getSpawnLocation());
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            plugin.getLogger().fine("Essentials homes of " + p.getName() + " not cleared: " + ex);
        }
    }
}
