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
        return v;
    }

    public void set(UUID p, String k, double v) {
        data.computeIfAbsent(p, x -> new HashMap<>()).put(k, v);
        if (db != null) db.saveStat(p, k, v);
    }

    /** Keeps the highest value (highest kill streak...). */
    public void max(UUID p, String k, double v) {
        if (v > get(p, k)) set(p, k, v);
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
