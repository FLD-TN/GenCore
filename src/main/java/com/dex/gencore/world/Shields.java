package com.dex.gencore.world;

import com.dex.gencore.storage.Database;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Raid shields, one per clan: while active (and not End of the Week) the clan's cubes cannot be raided; PvP still
 * works. After it ends a cooldown runs before the next one can be bought. Main thread.
 */
public final class Shields {

    private final Database db;
    private final LongSupplier clock;
    private final Map<UUID, long[]> byClan = new HashMap<>();

    public Shields(Database db, LongSupplier clock) {
        this.db = db;
        this.clock = clock;
    }

    public void load(List<Database.ShieldRow> rows) {
        for (Database.ShieldRow r : rows) byClan.put(r.clan(), new long[]{r.activeUntil(), r.cooldownUntil()});
    }

    /** Every clan with a shield or a cooldown on record (a copy). */
    public java.util.Set<UUID> clans() {
        return new java.util.HashSet<>(byClan.keySet());
    }

    public boolean active(UUID clan) {
        long[] s = clan == null ? null : byClan.get(clan);
        return s != null && s[0] > clock.getAsLong();
    }

    public long activeLeft(UUID clan) {
        long[] s = byClan.get(clan);
        return s == null ? 0 : Math.max(0, s[0] - clock.getAsLong());
    }

    /** Milliseconds before a new shield can be bought (0 = now). */
    public long cooldownLeft(UUID clan) {
        long[] s = byClan.get(clan);
        if (s == null) return 0;
        long now = clock.getAsLong();
        if (s[0] > now) return s[0] - now + Math.max(0, s[1] - s[0]);
        return Math.max(0, s[1] - now);
    }

    /** Starts a shield for {@code ms}; the cooldown ends {@code cooldownMs} after it. */
    public void start(UUID clan, long ms, long cooldownMs) {
        long until = clock.getAsLong() + ms;
        long[] s = new long[]{until, until + cooldownMs};
        byClan.put(clan, s);
        if (db != null) db.saveShield(new Database.ShieldRow(clan, s[0], s[1]));
    }

    /** Pika: buying while a shield runs adds the time to it; otherwise a new shield starts. */
    public void extend(UUID clan, long ms, long cooldownMs) {
        long[] s = byClan.get(clan);
        long now = clock.getAsLong();
        if (s == null || s[0] <= now) {
            start(clan, ms, cooldownMs);
            return;
        }
        long until = s[0] + ms;
        long[] n = new long[]{until, until + cooldownMs};
        byClan.put(clan, n);
        if (db != null) db.saveShield(new Database.ShieldRow(clan, n[0], n[1]));
    }

    /** Ends a shield now (staff), keeping the cooldown from now. */
    public void stop(UUID clan, long cooldownMs) {
        long now = clock.getAsLong();
        long[] s = new long[]{now, now + cooldownMs};
        byClan.put(clan, s);
        if (db != null) db.saveShield(new Database.ShieldRow(clan, s[0], s[1]));
    }

    public void clear() {
        byClan.clear();
    }
}
