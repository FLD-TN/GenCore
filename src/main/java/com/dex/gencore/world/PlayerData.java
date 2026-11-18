package com.dex.gencore.world;

import com.dex.gencore.storage.Database;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Small per-player values (offline time owed, free offline percent, clan join time...). Main thread; saved at once.
 */
public final class PlayerData {

    public static final String OFFLINE_SECONDS = "offline-seconds";
    public static final String OFFLINE_BONUS = "offline-bonus";
    public static final String CLAN_JOINED = "clan-joined";
    public static final String QUIT_AT = "quit-at";

    private final Database db;
    private final Map<UUID, Map<String, String>> data = new HashMap<>();

    public PlayerData(Database db) {
        this.db = db;
    }

    public void load(Map<UUID, Map<String, String>> rows) {
        data.putAll(rows);
    }

    public String get(UUID p, String k) {
        Map<String, String> m = data.get(p);
        return m == null ? null : m.get(k);
    }

    public long getLong(UUID p, String k, long fallback) {
        String v = get(p, k);
        if (v == null) return fallback;
        try {
            return Long.parseLong(v);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    public void set(UUID p, String k, Object v) {
        if (v == null) {
            Map<String, String> m = data.get(p);
            if (m != null) m.remove(k);
        } else {
            data.computeIfAbsent(p, x -> new HashMap<>()).put(k, String.valueOf(v));
        }
        if (db != null) db.savePlayerData(p, k, v == null ? null : String.valueOf(v));
    }

    public void clear() {
        data.clear();
    }

    /** Every player with a value for {@code k} (copy). */
    public Map<UUID, String> withKey(String k) {
        Map<UUID, String> out = new HashMap<>();
        for (Map.Entry<UUID, Map<String, String>> e : data.entrySet()) {
            String v = e.getValue().get(k);
            if (v != null) out.put(e.getKey(), v);
        }
        return out;
    }
}
