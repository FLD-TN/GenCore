package com.dex.gencore.profile;

import com.dex.gencore.storage.Database;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Lifetime numbers of every player (never wiped by a reset): kills, deaths, money earned, KOTH wins... Other
 * plugins add to them through {@link com.dex.gencore.api.GenMenuApi#addStat}. Main thread; saved at once.
 */
public final class Stats {

    public static final String KILLS = "kills";
    public static final String DEATHS = "deaths";
    public static final String MONEY_EARNED = "money-earned";
    public static final String DROPS_SOLD = "drops-sold";
    public static final String PLAYTIME = "playtime";
    public static final String SOULS_EARNED = "souls-earned";

    public record Entry(UUID player, double value) {
    }

    private final Database db;
    private final Map<UUID, Map<String, Double>> data = new HashMap<>();
    /** Changed values not written yet: written together every few seconds ({@link #flush}). */
    private final Map<UUID, Map<String, Double>> dirty = new HashMap<>();
    /** Daily / weekly / monthly copies ({@code stats.periods}); off = 7 times less memory and writes. */
    private static volatile boolean periods;

    public Stats(Database db) {
        this.db = db;
    }

    public static void periods(boolean on) {
        periods = on;
    }

    /**
     * Keys are interned (every row of the database is its own string otherwise: millions of copies of "kills").
     * Without periods the old period copies are not loaded and are deleted from the database.
     */
    public void load(Map<UUID, Map<String, Double>> rows) {
        boolean dropPeriods = false;
        for (Map.Entry<UUID, Map<String, Double>> e : rows.entrySet()) {
            Map<String, Double> m = new HashMap<>();
            for (Map.Entry<String, Double> s : e.getValue().entrySet()) {
                if (!periods && s.getKey().indexOf('@') >= 0) {
                    dropPeriods = true;
                    continue;
                }
                m.put(s.getKey().intern(), s.getValue());
            }
            if (!m.isEmpty()) data.put(e.getKey(), m);
        }
        if (dropPeriods && db != null) db.deletePeriodStats();
    }

    public double get(UUID p, String k) {
        Map<String, Double> m = data.get(p);
        if (m == null) return 0;
        Double v = m.get(k);
        return v == null ? 0 : v;
    }

    public double add(UUID p, String k, double amount) {
        double v = get(p, k) + amount;
        set(p, k, v);
        period(p, k, amount, false);
        return v;
    }

    /**
     * Daily / weekly / monthly copies of every stat ({@code <key>@day}, {@code @week}, {@code @month}) with the period
     * they belong to ({@code ...#id}); a new period starts again from 0. Read with {@link #period(UUID, String, String)}.
     */
    public static final String[] PERIODS = {"day", "week", "month"};

    public static long periodId(String period) {
        java.time.LocalDate d = java.time.LocalDate.now();
        return switch (period) {
            case "week" -> d.with(java.time.DayOfWeek.MONDAY).toEpochDay();
            case "month" -> d.getYear() * 12L + d.getMonthValue();
            default -> d.toEpochDay();
        };
    }

    private void period(UUID p, String k, double amount, boolean max) {
        if (!periods || k.indexOf('@') >= 0) return;
        for (String per : PERIODS) {
            String vk = k + "@" + per;
            String ik = vk + "#id";
            long id = periodId(per);
            double cur = (long) get(p, ik) == id ? get(p, vk) : 0;
            double nv = max ? Math.max(cur, amount) : cur + amount;
            if ((long) get(p, ik) != id) set(p, ik, id);
            if (nv != get(p, vk)) set(p, vk, nv);
        }
    }

    /** A stat in the current day / week / month ({@code null} or "lifetime" = lifetime). */
    public double period(UUID p, String k, String period) {
        if (period == null || period.equals("lifetime")) return get(p, k);
        return (long) get(p, k + "@" + period + "#id") == periodId(period) ? get(p, k + "@" + period) : 0;
    }

    public void set(UUID p, String k, double v) {
        String key = k.intern();
        data.computeIfAbsent(p, x -> new HashMap<>()).put(key, v);
        if (db != null) dirty.computeIfAbsent(p, x -> new HashMap<>()).put(key, v);
    }

    /** Writes the changed values in one transaction (every 5 seconds and at shutdown). */
    public void flush() {
        if (dirty.isEmpty() || db == null) return;
        Map<UUID, Map<String, Double>> copy = new HashMap<>(dirty);
        dirty.clear();
        db.saveStats(copy);
    }

    /** Keeps the highest value (highest kill streak...). */
    public void max(UUID p, String k, double v) {
        if (v > get(p, k)) set(p, k, v);
        period(p, k, v, true);
    }

    /** Highest values of a stat. */
    public List<Entry> top(String k, int limit) {
        List<Entry> out = new ArrayList<>();
        for (Map.Entry<UUID, Map<String, Double>> e : data.entrySet()) {
            Double v = e.getValue().get(k);
            if (v != null && v > 0) out.add(new Entry(e.getKey(), v));
        }
        out.sort((a, b) -> Double.compare(b.value(), a.value()));
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }

    /** Rank of a player in a stat (1 = best), 0 when they have none. */
    public int rank(UUID p, String k) {
        double mine = get(p, k);
        if (mine <= 0) return 0;
        int rank = 1;
        for (Map<String, Double> m : data.values()) {
            Double v = m.get(k);
            if (v != null && v > mine) rank++;
        }
        return rank;
    }
}
