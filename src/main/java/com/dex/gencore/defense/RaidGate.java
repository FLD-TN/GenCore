package com.dex.gencore.defense;

import com.dex.gencore.GenCorePlugin;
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
        return null;
    }

    /** Checks and tells the player why not; true when the raid may go on. */
    public boolean allow(Player p, UUID targetClan) {
        String why = blocked(targetClan);
        if (why == null) return true;
        plugin.messages().send(p, why, "time", WeekClock.duration(why.equals("raid-shield")
                ? plugin.shields().activeLeft(targetClan) : plugin.season().untilNextPhase()));
        plugin.sounds().error(p);
        return false;
    }

    /** Protection blocks and cores only stop raiders while defenses work (not End of the Week). */
    public boolean defenses() {
        return plugin.season().defenses();
    }
}
