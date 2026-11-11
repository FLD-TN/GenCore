package com.dex.gencore.world;

import com.dex.gencore.storage.Database;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Protection blocks and their remaining hits. Main thread. */
public final class Protections {

    public static final class Block {
        private final BlockPos pos;
        private final String type;
        private int hits;
        private final UUID clan;

        Block(BlockPos pos, String type, int hits, UUID clan) {
            this.pos = pos;
            this.type = type;
            this.hits = hits;
            this.clan = clan;
        }

        public BlockPos pos() {
            return pos;
        }

        public String type() {
            return type;
        }

        public int hits() {
            return hits;
        }

        public UUID clan() {
            return clan;
        }
    }

    /** Totals of a cube for the core overview. */
    public record Totals(int blocks, long hits, long maxHits) {
    }

    private final Database db;
    private final Map<BlockPos, Block> byPos = new HashMap<>();

    public Protections(Database db) {
        this.db = db;
    }

    public void load(List<Database.ProtectionRow> rows) {
        for (Database.ProtectionRow r : rows) byPos.put(r.pos(), new Block(r.pos(), r.type(), r.hits(), r.clan()));
    }

    public Block at(BlockPos pos) {
        return byPos.get(pos);
    }

    public Block add(BlockPos pos, String type, int hits, UUID clan) {
        Block b = new Block(pos, type, hits, clan);
        byPos.put(pos, b);
        if (db != null) db.saveProtection(new Database.ProtectionRow(pos, type, hits, clan));
        return b;
    }

    public void remove(BlockPos pos) {
        if (byPos.remove(pos) != null && db != null) db.deleteProtection(pos);
    }

    /** One hit off; returns the hits left (0 = the block breaks, it is removed). */
    public int hit(Block b, int amount) {
        b.hits = Math.max(0, b.hits - Math.max(1, amount));
        if (b.hits == 0) {
            remove(b.pos());
        } else if (db != null) {
            db.saveProtection(new Database.ProtectionRow(b.pos(), b.type(), b.hits(), b.clan()));
        }
        return b.hits;
    }

    /** Counts in a cube; {@code maxOf} gives the full hits of a type. */
    public Totals totals(CubePos cube, java.util.function.ToIntFunction<String> maxOf) {
        int n = 0;
        long hits = 0;
        long max = 0;
        for (Block b : byPos.values()) {
            if (!cube.contains(b.pos())) continue;
            n++;
            hits += b.hits();
            max += Math.max(b.hits(), maxOf.applyAsInt(b.type()));
        }
        return new Totals(n, hits, max);
    }

    public void clear() {
        byPos.clear();
    }
}
