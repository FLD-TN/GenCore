package com.dex.gencore.world;

import com.dex.gencore.clan.ClanBridge;
import com.dex.gencore.config.MapArea;
import com.dex.gencore.config.Settings;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;

import java.util.UUID;
import java.util.function.Supplier;

/** Where cubes may be claimed and how a player stands with the owner of a cube. */
public final class Rules {

    /** A player towards the clan owning a cube. */
    public enum Relation { UNCLAIMED, OWNER, ALLY, OUTSIDER }

    private final Supplier<Settings> settings;
    private final Supplier<MapArea> map;
    private final Supplier<ClanBridge> clans;
    private final Cubes cubes;

    public Rules(Supplier<Settings> settings, Supplier<MapArea> map, Supplier<ClanBridge> clans, Cubes cubes) {
        this.settings = settings;
        this.map = map;
        this.clans = clans;
        this.cubes = cubes;
    }

    public boolean isBaseWorld(String world) {
        return settings.get().baseWorld().equalsIgnoreCase(world);
    }

    public boolean inSpawn(BlockPos p) {
        return inSpawn(p, 0);
    }

    /** Inside the spawn box grown by {@code grow} blocks on x and z. */
    public boolean inSpawn(BlockPos p, int grow) {
        Settings s = settings.get();
        if (!s.spawnWorld().equalsIgnoreCase(p.world())) return false;
        return p.x() >= s.spawnMinX() - grow && p.x() <= s.spawnMaxX() + grow
                && p.z() >= s.spawnMinZ() - grow && p.z() <= s.spawnMaxZ() + grow
                && p.y() >= s.spawnMinY() && p.y() <= s.spawnMaxY();
    }

    /** Whether any block of the cube is in the spawn box grown by the buffer. */
    public boolean cubeNearSpawn(CubePos c) {
        Settings s = settings.get();
        if (!s.spawnWorld().equalsIgnoreCase(c.world())) return false;
        int grow = s.spawnBuffer();
        boolean x = c.minX() + 15 >= s.spawnMinX() - grow && c.minX() <= s.spawnMaxX() + grow;
        boolean z = c.minZ() + 15 >= s.spawnMinZ() - grow && c.minZ() <= s.spawnMaxZ() + grow;
        return x && z;
    }

    /**
     * Whether the cube lies fully inside the play area ({@code world.area}), keeping {@code border-margin-cubes}
     * cubes from the edge, between {@code min-y} and {@code max-y}.
     */
    public boolean cubeInsideMap(CubePos c) {
        return outsideReason(c) == null;
    }

    /** Why the cube cannot be claimed by its place: "border", "low", "high"; {@code null} when it is inside. */
    public String outsideReason(CubePos c) {
        MapArea m = map.get();
        int margin = m.borderMarginCubes() * 16;
        if (c.minX() < m.minX() + margin || c.minX() + 15 > m.maxX() - margin
                || c.minZ() < m.minZ() + margin || c.minZ() + 15 > m.maxZ() - margin) return "border";
        if (c.minY() < m.minY()) return "low";
        if (c.minY() + 15 > m.maxY()) return "high";
        return null;
    }

    /** The no-build area (KOTH...) the block is in, {@code null} when none. */
    public MapArea.Area areaAt(BlockPos p) {
        return areaAt(p, 0);
    }

    /** The no-build area grown by {@code grow} blocks on x and z the block is in, {@code null} when none. */
    public MapArea.Area areaAt(BlockPos p, int grow) {
        for (MapArea.Area a : map.get().areas()) {
            if (a.contains(p.world(), p.x(), p.y(), p.z(), grow)) return a;
        }
        return null;
    }

    /** Spawn or a no-build area: nothing is placed, broken or exploded here. */
    public boolean noBuild(BlockPos p) {
        return inSpawn(p) || areaAt(p) != null;
    }

    /** The no-build area (grown by its buffer) any block of the cube is in, {@code null} when none. */
    public MapArea.Area cubeNearArea(CubePos c) {
        for (MapArea.Area a : map.get().areas()) {
            if (!a.world().equalsIgnoreCase(c.world())) continue;
            int g = a.buffer();
            boolean x = c.minX() + 15 >= a.minX() - g && c.minX() <= a.maxX() + g;
            boolean z = c.minZ() + 15 >= a.minZ() - g && c.minZ() <= a.maxZ() + g;
            boolean y = c.minY() + 15 >= a.minY() && c.minY() <= a.maxY();
            if (x && z && y) return a;
        }
        return null;
    }

    public Relation relation(UUID player, BlockPos block) {
        UUID owner = cubes.owner(block);
        if (owner == null) return Relation.UNCLAIMED;
        return relationTo(player, owner);
    }

    /** A player towards a clan. */
    public Relation relationTo(UUID player, UUID clan) {
        UUID mine = clans.get().clanOf(player);
        if (mine == null) return Relation.OUTSIDER;
        if (mine.equals(clan)) return Relation.OWNER;
        return clans.get().isAlly(mine, clan) ? Relation.ALLY : Relation.OUTSIDER;
    }

    /** Whether a generator / protection block placed by {@code clan} works: its cube is still that clan's. */
    public boolean active(BlockPos block, UUID clan) {
        UUID owner = cubes.owner(block);
        return owner != null && owner.equals(clan);
    }
}
