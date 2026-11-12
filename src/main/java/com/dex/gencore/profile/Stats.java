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

    public Stats(Database db) {
        this.db = db;
    }

    public void load(Map<UUID, Map<String, Double>> rows) {
        data.putAll(rows);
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
        if (k.indexOf('@') >= 0) return;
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
        data.computeIfAbsent(p, x -> new HashMap<>()).put(k, v);
        if (db != null) db.saveStat(p, k, v);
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
