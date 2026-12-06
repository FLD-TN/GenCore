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
        return allow(p, targetClan, null, null);
    }

    /**
     * Same, and when allowed the raided clan is told what was hit ({@code what}, colours allowed) and where ({@code at},
     * the block itself; {@code null} = where the raider stands).
     */
    public boolean allow(Player p, UUID targetClan, com.dex.gencore.util.BlockPos at, String what) {
        String why = blocked(targetClan);
        if (why == null) {
            // owner 03/12/2026: a clan with its own shield on raids only after a Chủ / Phó Bang removes it in chat
            if (ownShieldStops(p, targetClan)) return false;
            // a protected new player raiding someone: warned the first time, then he loses the protection
            UUID mine = plugin.clans().clanOf(p.getUniqueId());
            CombatProvider cp = com.dex.gencore.api.GenMenuApi.combatProvider();
            if (targetClan != null && !targetClan.equals(mine) && cp != null && cp.newbieRaid(p)) return false;
            if (targetClan != null && !targetClan.equals(mine)) {
                lastRaided.put(targetClan, System.currentTimeMillis());
                alert(p, mine, targetClan, at, what);
            }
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

    /** "target|attacker player" -> when the raided clan was last told */
    private final java.util.Map<String, Long> alerted = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Owner 06/12/2026: a clan whose protection blocks, generators, cores, turrets... another clan hits is told in
     * chat (clan only) on EVERY hit, with what was hit and its coordinates ({@code raid-alert.cooldown-seconds} 0;
     * above 0 = at most once per raider per that many seconds).
     */
    private void alert(Player p, UUID attackerClan, UUID targetClan, com.dex.gencore.util.BlockPos at, String what) {
        if (!plugin.cfg().bool("raid-alert.enabled", true)) return;
        long now = System.currentTimeMillis();
        long cd = (long) (Math.max(0, plugin.cfg().num("raid-alert.cooldown-seconds", 0)) * 1000L);
        if (cd > 0) {
            String key = targetClan + "|" + p.getUniqueId();
            Long last = alerted.get(key);
            if (last != null && now - last < cd) return;
            alerted.put(key, now);
            if (alerted.size() > 512) alerted.values().removeIf(t -> now - t > cd);
        }
        if (at == null) at = com.dex.gencore.util.BlockPos.of(p.getLocation());
        if (what == null || what.isBlank()) what = plugin.messages().raw("raid-what-base");
        String msg = attackerClan == null ? "raid-alert-solo" : "raid-alert";
        for (UUID m : plugin.clans().members(targetClan)) {
            Player o = org.bukkit.Bukkit.getPlayer(m);
            if (o == null) continue;
            plugin.messages().send(o, msg, "player", p.getName(),
                    "clan", attackerClan == null ? "" : plugin.clans().name(attackerClan), "what", what,
                    "x", at.x(), "y", at.y(), "z", at.z());
            o.playSound(o.getLocation(), org.bukkit.Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 0.6f);
        }
    }

    /** A fixed label of messages.yml (raid-what-core, raid-what-block...). */
    public String what(String key) {
        return plugin.messages().raw("raid-what-" + key);
    }

    /** player -> when the shield prompt was last shown (breaking blocks fires every hit: one prompt per few seconds) */
    private final java.util.Map<UUID, Long> prompted = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * {@code shield.lose-on-raid}: a clan cannot hide behind its shield while attacking. Owner 03/12/2026: the shield
     * is no longer lost silently on the first hit; the raid is stopped and the chat asks to remove the shield first
     * (a button running {@code /gen xoakhien}, Chủ / Phó Bang only, like buying it). True when the raid is stopped.
     */
    private boolean ownShieldStops(Player p, UUID targetClan) {
        if (targetClan == null || !plugin.cfg().bool("shield.lose-on-raid", true)) return false;
        UUID mine = plugin.clans().clanOf(p.getUniqueId());
        if (mine == null || mine.equals(targetClan) || !plugin.shields().active(mine)) return false;
        long now = System.currentTimeMillis();
        Long last = prompted.get(p.getUniqueId());
        if (last == null || now - last > 3000L) {
            prompted.put(p.getUniqueId(), now);
            String left = WeekClock.duration(plugin.shields().activeLeft(mine));
            if (!plugin.clans().manages(p.getUniqueId())) {
                plugin.messages().send(p, "shield-raid-member", "time", left);
            } else {
                if (cooldownMs() > 0) {
                    plugin.messages().send(p, "shield-raid-confirm", "time", left, "cooldown", WeekClock.duration(cooldownMs()));
                } else {
                    plugin.messages().send(p, "shield-raid-confirm-nocd", "time", left);
                }
                net.kyori.adventure.text.Component button = plugin.messages().component("shield-raid-confirm-button");
                p.sendMessage(button
                        .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/gen xoakhien"))
                        .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(
                                plugin.messages().component("shield-raid-confirm-hover"))));
            }
            plugin.sounds().error(p);
        }
        return true;
    }

    private long cooldownMs() {
        return (long) (plugin.more().shieldCooldownHours() * 3_600_000L);
    }

    /**
     * {@code /gen xoakhien}: a Chủ / Phó Bang ends the clan's raid shield now (to raid); the shield cooldown starts,
     * the whole clan is told.
     */
    public void removeShieldToRaid(Player p) {
        UUID mine = plugin.clans().clanOf(p.getUniqueId());
        if (mine == null || !plugin.shields().active(mine)) {
            plugin.messages().send(p, "shield-raid-none");
            plugin.sounds().error(p);
            return;
        }
        if (!plugin.clans().manages(p.getUniqueId())) {
            plugin.messages().send(p, "shield-raid-member", "time", WeekClock.duration(plugin.shields().activeLeft(mine)));
            plugin.sounds().error(p);
            return;
        }
        plugin.shields().stop(mine, cooldownMs());
        prompted.remove(p.getUniqueId());
        for (UUID m : plugin.clans().members(mine)) {
            Player o = org.bukkit.Bukkit.getPlayer(m);
            if (o == null) continue;
            if (cooldownMs() > 0) plugin.messages().send(o, "shield-removed-raid", "player", p.getName(),
                    "cooldown", WeekClock.duration(cooldownMs()));
            else plugin.messages().send(o, "shield-removed-raid-nocd", "player", p.getName());
        }
        plugin.sounds().success(p);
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
