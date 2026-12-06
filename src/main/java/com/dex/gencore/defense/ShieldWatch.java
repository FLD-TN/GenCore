package com.dex.gencore.defense;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.season.Season;
import com.dex.gencore.season.WeekClock;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Raid shield notices to the clan (owner 30/11/2026, clan only): a warning {@code shield.warn-minutes} before it ends,
 * a line when it ends by itself (with the cooldown), and at End of the Week every shield is switched off for good
 * (bought hours that reach into it are lost). Runs every second on the main thread. A shield lost by raiding has its
 * own message ({@code shield-lost-raiding}) and gets no "ended" line here.
 */
public final class ShieldWatch {

    /** A shield seen ending within this of its known end time ended by itself (not stopped early). */
    private static final long NATURAL_END_SLACK = 30_000L;

    private final GenCorePlugin plugin;
    /** Clan -> when its shield runs out, as last seen. */
    private final Map<UUID, Long> until = new HashMap<>();
    private final Set<UUID> warned = new HashSet<>();

    public ShieldWatch(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    public void tick() {
        long now = System.currentTimeMillis();
        // owner 06/12/2026: End of the Week is the raid window, shields keep working (only eotw-defenses-off cuts them)
        boolean eotw = plugin.season().eotwDefensesOff() && plugin.season().phase() == Season.Phase.EOTW;
        long warnMs = (long) (Math.max(0, plugin.cfg().num("shield.warn-minutes", 10)) * 60_000L);
        for (UUID clan : plugin.shields().clans()) {
            long left = plugin.shields().activeLeft(clan);
            Long known = until.get(clan);
            if (left > 0) {
                if (eotw) {
                    // End of the Week switches every shield off, whatever was bought; the next week starts fresh
                    plugin.shields().stop(clan, 0L);
                    until.remove(clan);
                    warned.remove(clan);
                    tell(clan, "shield-eotw-off");
                    continue;
                }
                long end = now + left;
                // bought more time: a new warning later
                if (known != null && end - known > 1000L && left > warnMs) warned.remove(clan);
                until.put(clan, end);
                if (warnMs > 0 && left <= warnMs && warned.add(clan)) {
                    tell(clan, "shield-ending", "time", WeekClock.duration(left));
                }
                continue;
            }
            if (known == null) continue;
            until.remove(clan);
            warned.remove(clan);
            if (known <= now + NATURAL_END_SLACK) {
                long cd = plugin.shields().cooldownLeft(clan);
                if (cd > 0) tell(clan, "shield-ended", "time", WeekClock.duration(cd));
                else tell(clan, "shield-ended-rebuy");
            }
        }
    }

    private void tell(UUID clan, String key, Object... ph) {
        for (UUID m : plugin.clans().members(clan)) {
            Player p = Bukkit.getPlayer(m);
            if (p != null) plugin.messages().send(p, key, ph);
        }
    }
}
