package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.util.Attackers;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Combat tag (Pika): a player hitting or hit by an enemy player is in combat for {@code combat.seconds}. Leaving
 * the game while in combat (quit, kick, timeout) kills them and drops their items; while in combat the shop,
 * selling, repairing, vaults, teleport commands and (optionally) elytras are off. Not counted while the server stops
 * or during a map reset.
 */
public final class CombatTag implements Listener {

    private final GenCorePlugin plugin;
    private final Map<UUID, Long> until = new HashMap<>();
    /** GenCombat (or another combat plugin) when installed: this tag then only forwards to it. */
    private static volatile com.dex.gencore.api.CombatProvider provider;

    public static void provider(com.dex.gencore.api.CombatProvider p) {
        provider = p;
    }

    public static com.dex.gencore.api.CombatProvider provider() {
        return provider;
    }

    public CombatTag(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg c() {
        return plugin.cfg();
    }

    public boolean enabled() {
        return c().bool("combat.enabled", true);
    }

    private long ms() {
        return Math.max(1, c().integer("combat.seconds", 15)) * 1000L;
    }

    public boolean tagged(Player p) {
        if (provider != null) return provider.inCombat(p);
        Long u = until.get(p.getUniqueId());
        return u != null && u > System.currentTimeMillis();
    }

    /** Seconds left (rounded up), 0 when not in combat. */
    public long secondsLeft(Player p) {
        if (provider != null) return provider.secondsLeft(p);
        Long u = until.get(p.getUniqueId());
        long left = u == null ? 0 : u - System.currentTimeMillis();
        return left <= 0 ? 0 : (left + 999) / 1000;
    }

    public void tag(Player p) {
        if (provider != null) return;
        if (!enabled() || p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) return;
        boolean was = tagged(p);
        until.put(p.getUniqueId(), System.currentTimeMillis() + ms());
        if (!was) plugin.messages().send(p, "combat-tagged", "seconds", ms() / 1000);
        if (p.isGliding() && c().bool("combat.no-elytra", true)) p.setGliding(false);
    }

    public void untag(Player p) {
        until.remove(p.getUniqueId());
    }

    /** Sends "you can't do that in combat" with the seconds left; true when blocked. */
    public boolean deny(Player p) {
        if (!tagged(p)) return false;
        plugin.messages().send(p, "combat-blocked", "seconds", secondsLeft(p));
        plugin.sounds().error(p);
        return true;
    }

    /** Every second: action bar countdown, end message. */
    public void tick() {
        if (provider != null) {
            until.clear();
            return;
        }
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<UUID, Long>> it = until.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Long> e = it.next();
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null) {
                it.remove();
                continue;
            }
            if (e.getValue() <= now) {
                it.remove();
                plugin.messages().send(p, "combat-untagged");
                continue;
            }
            plugin.messages().actionbar(p, "combat-actionbar", "seconds", (e.getValue() - now + 999) / 1000);
        }
    }

    // ------------------------------------------------------------------ listeners

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (provider != null) return;
        if (!(event.getEntity() instanceof Player victim)) return;
        Player attacker = Attackers.of(event.getDamager());
        if (attacker == null || attacker.equals(victim)) return;
        UUID a = plugin.clans().clanOf(attacker.getUniqueId());
        UUID v = plugin.clans().clanOf(victim.getUniqueId());
        if (a != null && v != null && plugin.clans().friendly(a, v)) return;
        tag(attacker);
        tag(victim);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        untag(event.getEntity());
    }

    /** Leaving in combat = death (items drop where they stood). */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        if (provider != null) return;
        Player p = event.getPlayer();
        boolean was = tagged(p);
        untag(p);
        if (!was || !enabled() || Bukkit.isStopping() || plugin.resetService().resetting()) return;
        if (p.isDead()) return;
        p.setHealth(0);
        plugin.messages().broadcast("combat-logged", "player", p.getName());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (provider != null) return;
        Player p = event.getPlayer();
        if (!tagged(p) || p.hasPermission("gencore.combat.bypass")) return;
        String cmd = event.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        int colon = cmd.indexOf(':');
        if (colon >= 0) cmd = cmd.substring(colon + 1);
        List<String> blocked = c().list("combat.blocked-commands");
        if (blocked.contains(cmd)) {
            event.setCancelled(true);
            deny(p);
        }
    }

    /** Teleport commands of other plugins (/spawn, /home, /tpa...). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (provider != null) return;
        if (event.getCause() != PlayerTeleportEvent.TeleportCause.COMMAND) return;
        Player p = event.getPlayer();
        if (tagged(p) && !p.hasPermission("gencore.combat.bypass")) {
            event.setCancelled(true);
            deny(p);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent event) {
        if (provider != null) return;
        if (!event.isGliding() || !(event.getEntity() instanceof Player p)) return;
        if (tagged(p) && c().bool("combat.no-elytra", true)) {
            event.setCancelled(true);
            plugin.messages().actionbar(p, "combat-no-elytra", "seconds", secondsLeft(p));
        }
    }
}
