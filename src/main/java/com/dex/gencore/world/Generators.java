package com.dex.gencore.world;

import com.dex.gencore.storage.Database;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Placed generators. Main thread. */
public final class Generators {

    /** A generator in the world; {@code clan} is the clan of the player who placed it. */
    public static final class Placed {
        private final BlockPos pos;
        private String type;
        private int durability;
        private UUID owner;
        private final UUID clan;
        private final long placedAt;
        /** Offline Generator Upgrade applied (Pika): it keeps earning while its owner is offline. */
        private boolean offline;

        public Placed(BlockPos pos, String type, int durability, UUID owner, UUID clan, long placedAt) {
            this.pos = pos;
            this.type = type;
            this.durability = durability;
            this.owner = owner;
            this.clan = clan;
            this.placedAt = placedAt;
        }

        public BlockPos pos() {
            return pos;
        }

        public CubePos cube() {
            return pos.cube();
        }

        public String type() {
            return type;
        }

        public int durability() {
            return durability;
        }

        public UUID owner() {
            return owner;
        }

        public UUID clan() {
            return clan;
        }

        public long placedAt() {
            return placedAt;
        }

        public boolean offline() {
            return offline;
        }

        Database.GenRow row() {
            return new Database.GenRow(pos, type, durability, owner, clan, placedAt);
        }
    }

    private final Database db;
    private final Map<BlockPos, Placed> byPos = new HashMap<>();
    private final Map<CubePos, List<Placed>> byCube = new HashMap<>();
    private final Map<UUID, List<Placed>> byOwner = new HashMap<>();

    public Generators(Database db) {
        this.db = db;
    }

    public void load(List<Database.GenRow> rows) {
        for (Database.GenRow r : rows) {
            index(new Placed(r.pos(), r.type(), r.durability(), r.owner(), r.clan(), r.placedAt()));
        }
    }

    private void index(Placed p) {
        byPos.put(p.pos(), p);
        byCube.computeIfAbsent(p.cube(), k -> new ArrayList<>()).add(p);
        byOwner.computeIfAbsent(p.owner(), k -> new ArrayList<>()).add(p);
    }

    private void unindexOwner(Placed p) {
        List<Placed> o = byOwner.get(p.owner());
        if (o != null) {
            o.remove(p);
            if (o.isEmpty()) byOwner.remove(p.owner());
        }
    }

    /** Offline generation on / off (saved). */
    public void setOffline(Placed p, boolean on) {
        if (p.offline == on) return;
        p.offline = on;
        if (db != null) db.saveOfflineGen(p.pos(), on);
    }

    /** Start-up: the generators that have offline generation. */
    public void loadOffline(List<BlockPos> positions) {
        for (BlockPos pos : positions) {
            Placed p = byPos.get(pos);
            if (p != null) p.offline = true;
        }
    }

    /** Another member becomes the owner (the one who placed it left the clan). */
    public void changeOwner(Placed p, UUID owner) {
        unindexOwner(p);
        p.owner = owner;
        byOwner.computeIfAbsent(owner, k -> new ArrayList<>()).add(p);
        if (db != null) db.saveGenerator(p.row());
    }

    public Placed at(BlockPos pos) {
        return byPos.get(pos);
    }

    public List<Placed> in(CubePos cube) {
        List<Placed> l = byCube.get(cube);
        return l == null ? List.of() : List.copyOf(l);
    }

    public int countIn(CubePos cube) {
        List<Placed> l = byCube.get(cube);
        return l == null ? 0 : l.size();
    }

    /** Generators placed by a player (the rank limit counts these). */
    public List<Placed> ownedBy(UUID owner) {
        List<Placed> out = new ArrayList<>(byOwner.getOrDefault(owner, List.of()));
        out.sort(Comparator.comparingLong(Placed::placedAt));
        return out;
    }

    public int countOwnedBy(UUID owner) {
        List<Placed> l = byOwner.get(owner);
        return l == null ? 0 : l.size();
    }

    public Collection<Placed> all() {
        return byPos.values();
    }

    public Placed add(BlockPos pos, String type, int durability, UUID owner, UUID clan, long now) {
        Placed p = new Placed(pos, type, durability, owner, clan, now);
        index(p);
        if (db != null) db.saveGenerator(p.row());
        return p;
    }

    public Placed remove(BlockPos pos) {
        Placed p = byPos.remove(pos);
        if (p == null) return null;
        List<Placed> l = byCube.get(p.cube());
        if (l != null) {
            l.remove(p);
            if (l.isEmpty()) byCube.remove(p.cube());
        }
        unindexOwner(p);
        if (db != null) {
            db.deleteGenerator(pos);
            if (p.offline) db.saveOfflineGen(pos, false);
        }
        return p;
    }

    /** Upgrade: new type, durability capped by the caller. */
    public void change(Placed p, String type, int durability) {
        // owner 01/12/2026 (dupe fix): a generator picked up / stolen meanwhile is never written back
        if (byPos.get(p.pos()) != p) return;
        p.type = type;
        p.durability = durability;
        if (db != null) db.saveGenerator(p.row());
    }

    /** The oldest generator of a type in a cube (where its pile floats), {@code null} when none. */
    public Placed anchor(CubePos cube, String type) {
        Placed best = null;
        List<Placed> l = byCube.get(cube);
        if (l == null) return null;
        for (Placed p : l) {
            if (!p.type().equals(type)) continue;
            if (best == null || p.placedAt() < best.placedAt()) best = p;
        }
        return best;
    }

    public void clear() {
        byPos.clear();
        byCube.clear();
        byOwner.clear();
    }
}
