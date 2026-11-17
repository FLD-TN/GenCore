package com.dex.gencore.world;

import com.dex.gencore.storage.Database;
import com.dex.gencore.util.BlockPos;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Respawn beacons: one personal per player (the clan kind was removed 18/11, clan home lives in GenClans). Main thread. */
public final class Beacons {

    public enum Kind { PERSONAL, CLAN }

    public record Beacon(Kind kind, UUID owner, BlockPos pos) {
    }

    private final Database db;
    private final Map<UUID, Beacon> personal = new HashMap<>();
    private final Map<UUID, Beacon> clan = new HashMap<>();
    private final Map<BlockPos, Beacon> byPos = new HashMap<>();

    public Beacons(Database db) {
        this.db = db;
    }

    public void load(List<Database.BeaconRow> rows) {
        for (Database.BeaconRow r : rows) {
            Kind k;
            try {
                k = Kind.valueOf(r.kind());
            } catch (IllegalArgumentException ex) {
                continue;
            }
            if (k == Kind.CLAN) {
                // team respawn beacons were removed (18/11): forget the old rows
                if (db != null) db.deleteBeacon(k.name(), r.owner());
                continue;
            }
            index(new Beacon(k, r.owner(), r.pos()));
        }
    }

    private void index(Beacon b) {
        (b.kind() == Kind.PERSONAL ? personal : clan).put(b.owner(), b);
        byPos.put(b.pos(), b);
    }

    public Beacon at(BlockPos pos) {
        return byPos.get(pos);
    }

    public Beacon personal(UUID player) {
        return personal.get(player);
    }

    public Beacon clan(UUID clanId) {
        return clan.get(clanId);
    }

    /** Places a beacon; returns the one it replaces (same kind and owner), or {@code null}. */
    public Beacon set(Kind kind, UUID owner, BlockPos pos) {
        Beacon old = (kind == Kind.PERSONAL ? personal : clan).get(owner);
        if (old != null) byPos.remove(old.pos());
        Beacon b = new Beacon(kind, owner, pos);
        index(b);
        if (db != null) db.saveBeacon(new Database.BeaconRow(kind.name(), owner, pos));
        return old;
    }

    public Beacon remove(BlockPos pos) {
        Beacon b = byPos.remove(pos);
        if (b == null) return null;
        (b.kind() == Kind.PERSONAL ? personal : clan).remove(b.owner());
        if (db != null) db.deleteBeacon(b.kind().name(), b.owner());
        return b;
    }

    public void clear() {
        personal.clear();
        clan.clear();
        byPos.clear();
    }
}
