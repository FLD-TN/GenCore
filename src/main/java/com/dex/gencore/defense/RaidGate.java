package com.dex.gencore.defense;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.api.CombatProvider;
import com.dex.gencore.season.Season;
import com.dex.gencore.season.WeekClock;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Whether a raid on a clan may happen now: not in peace or after the season, not while the clan has a shield
 * (shields stop working during End of the Week).
 */
public final class RaidGate {

    private final GenCorePlugin plugin;

    public RaidGate(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    /** {@code null} when allowed, else the message key to send. */
    public String blocked(UUID targetClan) {
        Season.Phase phase = plugin.season().phase();
        if (phase == Season.Phase.PEACE) return "raid-peace";
        if (phase == Season.Phase.ENDED) return "raid-ended";
        if (targetClan != null && plugin.season().defenses() && plugin.shields().active(targetClan)) return "raid-shield";
        if (targetClan != null && plugin.season().defenses() && newbieLeft(targetClan) > 0) return "raid-newbie";
        return null;
    }

    /**
     * Owner 30/11/2026: a clan of new players cannot be raided while EVERY member still has new player protection
     * (GenCombat) and at least one of them is online with it (logging off does not keep a base safe; an old clan
     * cannot hide behind one new member). The time left of the first one to run out, 0 = not protected.
     */
    public long newbieLeft(UUID clan) {
        CombatProvider cp = com.dex.gencore.api.GenMenuApi.combatProvider();
        if (cp == null || clan == null) return 0;
        java.util.Collection<UUID> members = plugin.clans().members(clan);
        if (members.isEmpty()) return 0;
        long min = Long.MAX_VALUE;
        boolean online = false;
        for (UUID m : members) {
            long left = cp.newbieLeft(m);
            if (left <= 0) return 0;
            min = Math.min(min, left);
            if (org.bukkit.Bukkit.getPlayer(m) != null) online = true;
        }
        return online ? min : 0;
    }

    /** Checks and tells the player why not; true when the raid may go on. */
    public boolean allow(Player p, UUID targetClan) {
        String why = blocked(targetClan);
        if (why == null) {
            // a protected new player raiding someone: warned the first time, then he loses the protection
            UUID mine = plugin.clans().clanOf(p.getUniqueId());
            CombatProvider cp = com.dex.gencore.api.GenMenuApi.combatProvider();
            if (targetClan != null && !targetClan.equals(mine) && cp != null && cp.newbieRaid(p)) return false;
            if (targetClan != null && !targetClan.equals(mine)) lastRaided.put(targetClan, System.currentTimeMillis());
            loseShieldRaiding(p, targetClan);
            return true;
        }
        long time = switch (why) {
            case "raid-shield" -> plugin.shields().activeLeft(targetClan);
            case "raid-newbie" -> newbieLeft(targetClan);
            default -> plugin.season().untilNextPhase();
        };
        plugin.messages().send(p, why, "time", WeekClock.duration(time));
        plugin.sounds().error(p);
        return false;
    }

    /**
     * {@code shield.lose-on-raid}: a clan that raids someone loses its own raid shield (it cannot hide behind a shield
     * while attacking). Pika's rule is not known; on by default, off in config.yml.
     */
    private void loseShieldRaiding(Player p, UUID targetClan) {
        if (targetClan == null || !plugin.cfg().bool("shield.lose-on-raid", true)) return;
        UUID mine = plugin.clans().clanOf(p.getUniqueId());
        if (mine == null || mine.equals(targetClan) || !plugin.shields().active(mine)) return;
        plugin.shields().stop(mine, (long) (plugin.more().shieldCooldownHours() * 3_600_000L));
        for (UUID m : plugin.clans().members(mine)) {
            Player o = org.bukkit.Bukkit.getPlayer(m);
            if (o != null) plugin.messages().send(o, "shield-lost-raiding", "player", p.getName());
        }
    }

    /** When each clan was last hit by a raid action (protection block, core, generator, turret, bomb). */
    private final java.util.Map<UUID, Long> lastRaided = new java.util.concurrent.ConcurrentHashMap<>();

    /** Milliseconds the clan stays "being raided" (no leave / kick / disband), 0 = not raided lately. */
    public long raidedLeft(UUID clan) {
        Long at = clan == null ? null : lastRaided.get(clan);
        if (at == null) return 0;
        long lock = (long) (plugin.cfg().num("clan-lock.raid-minutes", 10) * 60_000L);
        long left = at + lock - System.currentTimeMillis();
        if (left <= 0) lastRaided.remove(clan);
        return Math.max(0, left);
    }

    /** Protection blocks and cores only stop raiders while defenses work (not End of the Week). */
    public boolean defenses() {
        return plugin.season().defenses();
    }
}
