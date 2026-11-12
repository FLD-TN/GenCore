package com.dex.gencore.world;

import com.dex.gencore.storage.Database;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Kho máy: generators returned to their owner by the weekly map reset (durability kept), taken out again from the
 * menu. Main thread.
 */
public final class GenStorage {

    public record Entry(String type, int durability, int count) {
    }

    private final Database db;
    /** owner -> "type|durability" -> count */
    private final Map<UUID, Map<String, Integer>> stored = new HashMap<>();

    public GenStorage(Database db) {
        this.db = db;
    }

    public void load(List<Database.StoredGen> rows) {
        for (Database.StoredGen r : rows) {
            stored.computeIfAbsent(r.owner(), k -> new HashMap<>()).merge(key(r.type(), r.durability()), r.count(), Integer::sum);
        }
    }

    private static String key(String type, int durability) {
        return type + "|" + durability;
    }

    public void add(UUID owner, String type, int durability, int count) {
        int now = stored.computeIfAbsent(owner, k -> new HashMap<>()).merge(key(type, durability), count, Integer::sum);
        if (db != null) db.saveStored(new Database.StoredGen(owner, type, durability, now));
    }

    /** Takes one; false when there is none. */
    public boolean takeOne(UUID owner, String type, int durability) {
        Map<String, Integer> m = stored.get(owner);
        if (m == null) return false;
        String k = key(type, durability);
        Integer n = m.get(k);
        if (n == null || n <= 0) return false;
        int left = n - 1;
        if (left <= 0) m.remove(k);
        else m.put(k, left);
        if (db != null) db.saveStored(new Database.StoredGen(owner, type, durability, left));
        return true;
    }

    public List<Entry> of(UUID owner) {
        List<Entry> out = new ArrayList<>();
        Map<String, Integer> m = stored.get(owner);
        if (m == null) return out;
        for (Map.Entry<String, Integer> e : m.entrySet()) {
            String[] parts = e.getKey().split("\\|");
            out.add(new Entry(parts[0], Integer.parseInt(parts[1]), e.getValue()));
        }
        out.sort((a, b) -> a.type().equals(b.type()) ? b.durability() - a.durability() : a.type().compareTo(b.type()));
        return out;
    }

    public int count(UUID owner) {
        Map<String, Integer> m = stored.get(owner);
        if (m == null) return 0;
        int n = 0;
        for (int c : m.values()) n += c;
        return n;
    }

    public void clear() {
        stored.clear();
    }
}
