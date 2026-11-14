package com.dex.gencore.gen;

import com.dex.gencore.storage.Database;
import com.dex.gencore.util.CubePos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Generator drops waiting to be picked up: one pile per cube and generator type, any size (the item entity only
 * shows it). Counts are saved every few seconds, entities are never saved (they are spawned again when needed).
 */
public final class Piles {

    public record Key(CubePos cube, String type) {
    }

    public static final class Pile {
        private final Key key;
        private long count;
        UUID entity;
        /** Last place the pile floated (block above its anchor), {@code null} until shown once. */
        org.bukkit.Location lastLocation;
        /** Entity and count the floating name was last built for. */
        UUID namedFor;
        long namedCount = -1;

        Pile(Key key, long count) {
            this.key = key;
            this.count = count;
        }

        public Key key() {
            return key;
        }

        public long count() {
            return count;
        }

        public UUID entity() {
            return entity;
        }
    }

    private final Database db;
    private final Map<Key, Pile> piles = new HashMap<>();
    private final Map<UUID, Pile> byEntity = new HashMap<>();
    private final Set<Key> dirty = new HashSet<>();

    public Piles(Database db) {
        this.db = db;
    }

    public void load(List<Database.PileRow> rows) {
        for (Database.PileRow r : rows) {
            if (r.count() > 0) piles.put(new Key(r.cube(), r.type()), new Pile(new Key(r.cube(), r.type()), r.count()));
        }
    }

    public Pile get(Key key) {
        return piles.get(key);
    }

    public Pile byEntity(UUID entity) {
        return entity == null ? null : byEntity.get(entity);
    }

    public java.util.Collection<Pile> all() {
        return piles.values();
    }

    /** Adds up to {@code amount} without going over {@code cap}; returns how many were added. */
    public long add(Key key, long amount, long cap) {
        Pile p = piles.computeIfAbsent(key, k -> new Pile(k, 0));
        long room = Math.max(0, cap - p.count);
        long added = Math.min(room, Math.max(0, amount));
        if (added > 0) {
            p.count += added;
            dirty.add(key);
        }
        return added;
    }

    public boolean full(Key key, long cap) {
        Pile p = piles.get(key);
        return p != null && p.count >= cap;
    }

    /** Takes up to {@code amount}; returns how many were taken. An empty pile is dropped. */
    public long take(Pile p, long amount) {
        long taken = Math.min(p.count, Math.max(0, amount));
        if (taken <= 0) return 0;
        p.count -= taken;
        dirty.add(p.key);
        if (p.count <= 0) {
            piles.remove(p.key);
            if (p.entity != null) byEntity.remove(p.entity);
        }
        return taken;
    }

    void entity(Pile p, UUID entity) {
        if (p.entity != null) byEntity.remove(p.entity);
        p.entity = entity;
        if (entity != null) byEntity.put(entity, p);
    }

    /** Saves the changed counts. */
    public void flush() {
        if (dirty.isEmpty() || db == null) {
            dirty.clear();
            return;
        }
        List<Database.PileRow> rows = new ArrayList<>();
        for (Key k : dirty) {
            Pile p = piles.get(k);
            rows.add(new Database.PileRow(k.cube(), k.type(), p == null ? 0 : p.count));
        }
        dirty.clear();
        db.savePiles(rows);
    }

    public void clear() {
        piles.clear();
        byEntity.clear();
        dirty.clear();
    }
}
