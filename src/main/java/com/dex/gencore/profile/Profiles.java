package com.dex.gencore.profile;

import com.dex.gencore.storage.Database;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Lifetime text values of every player (never wiped by a reset): owned and selected cosmetics, kill streaks,
 * bounties... Other plugins use it through {@link com.dex.gencore.api.GenMenuApi#profile}. Main thread.
 */
public final class Profiles {

    private final Database db;
    private final Map<UUID, Map<String, String>> data = new HashMap<>();

    public Profiles(Database db) {
        this.db = db;
    }

    /** Players having a key, cached per key until that key changes (bounty list, team permissions...). */
    private final Map<String, Map<UUID, String>> withKeyCache = new HashMap<>();

    /** Keys interned (each database row is its own string otherwise). */
    public void load(Map<UUID, Map<String, String>> rows) {
        for (Map.Entry<UUID, Map<String, String>> e : rows.entrySet()) {
            Map<String, String> m = new HashMap<>();
            for (Map.Entry<String, String> s : e.getValue().entrySet()) m.put(s.getKey().intern(), s.getValue());
            data.put(e.getKey(), m);
        }
    }

    public String get(UUID p, String k) {
        Map<String, String> m = data.get(p);
        return m == null ? null : m.get(k);
    }

    public long getLong(UUID p, String k, long fallback) {
        String v = get(p, k);
        if (v == null) return fallback;
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException ex) {
            try {
                return (long) Double.parseDouble(v.trim());
            } catch (NumberFormatException ex2) {
                return fallback;
            }
        }
    }

    public boolean has(UUID p, String k) {
        return get(p, k) != null;
    }

    /** {@code null} removes. */
    public void set(UUID p, String k, Object v) {
        if (v == null) {
            Map<String, String> m = data.get(p);
            if (m == null || m.remove(k) == null) return;
        } else {
            data.computeIfAbsent(p, x -> new HashMap<>()).put(k.intern(), String.valueOf(v));
        }
        withKeyCache.remove(k);
        if (db != null) db.saveProfile(p, k, v == null ? null : String.valueOf(v));
    }

    /** Every player having a value for {@code k}. */
    public Map<UUID, String> withKey(String k) {
        Map<UUID, String> cached = withKeyCache.get(k);
        if (cached != null) return new LinkedHashMap<>(cached);
        Map<UUID, String> out = new LinkedHashMap<>();
        for (Map.Entry<UUID, Map<String, String>> e : data.entrySet()) {
            String v = e.getValue().get(k);
            if (v != null) out.put(e.getKey(), v);
        }
        withKeyCache.put(k.intern(), out);
        return new LinkedHashMap<>(out);
    }

    /** Every key of a player starting with {@code prefix} (prefix removed). */
    public Map<String, String> startingWith(UUID p, String prefix) {
        Map<String, String> out = new LinkedHashMap<>();
        Map<String, String> m = data.get(p);
        if (m == null) return out;
        for (Map.Entry<String, String> e : m.entrySet()) {
            if (e.getKey().startsWith(prefix)) out.put(e.getKey().substring(prefix.length()), e.getValue());
        }
        return out;
    }

    /** Removes every key starting with {@code prefix} of a player. */
    public void clearPrefix(UUID p, String prefix) {
        for (String k : startingWith(p, prefix).keySet()) set(p, prefix + k, null);
    }
}
