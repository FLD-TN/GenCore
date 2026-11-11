package com.dex.gencore.world;

import com.dex.gencore.storage.Database;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Claimed cubes and their cores. Main thread. */
public final class Cubes {

    /** A cube owned by a clan through the core at {@code core}. */
    public record Claim(CubePos cube, UUID clan, BlockPos core, long claimedAt) {
    }

    private final Database db;
    private final Map<CubePos, Claim> claims = new HashMap<>();
    private final Map<BlockPos, Claim> byCore = new HashMap<>();

    public Cubes(Database db) {
        this.db = db;
    }

    public void load(List<Database.CubeRow> rows) {
        for (Database.CubeRow r : rows) put(new Claim(r.cube(), r.clan(), r.core(), r.claimedAt()));
    }

    private void put(Claim c) {
        claims.put(c.cube(), c);
        byCore.put(c.core(), c);
    }

    public Claim claim(CubePos cube) {
        return claims.get(cube);
    }

    /** The owner of the cube holding this block, {@code null} when unclaimed. */
    public UUID owner(BlockPos block) {
        Claim c = claims.get(block.cube());
        return c == null ? null : c.clan();
    }

    public Claim coreAt(BlockPos block) {
        return byCore.get(block);
    }

    public Claim add(CubePos cube, UUID clan, BlockPos core, long now) {
        Claim c = new Claim(cube, clan, core, now);
        put(c);
        if (db != null) db.saveCube(new Database.CubeRow(cube, clan, core, now));
        return c;
    }

    public Claim remove(CubePos cube) {
        Claim c = claims.remove(cube);
        if (c == null) return null;
        byCore.remove(c.core());
        if (db != null) db.deleteCube(cube);
        return c;
    }

    public int count(UUID clan) {
        int n = 0;
        for (Claim c : claims.values()) if (c.clan().equals(clan)) n++;
        return n;
    }

    public List<Claim> of(UUID clan) {
        List<Claim> out = new ArrayList<>();
        for (Claim c : claims.values()) if (c.clan().equals(clan)) out.add(c);
        return out;
    }

    public Collection<Claim> all() {
        return claims.values();
    }

    public void clear() {
        claims.clear();
        byCore.clear();
    }
}
