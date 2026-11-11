package com.dex.gencore.world;

import com.dex.gencore.clan.ClanBridge;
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
    private final Supplier<ClanBridge> clans;
    private final Cubes cubes;

    public Rules(Supplier<Settings> settings, Supplier<ClanBridge> clans, Cubes cubes) {
        this.settings = settings;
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

    /** Whether the cube lies fully inside the map, keeping {@code border-margin-cubes} cubes from the edge. */
    public boolean cubeInsideMap(CubePos c) {
        Settings s = settings.get();
        int r = s.mapRadius() - s.borderMarginCubes() * 16;
        int minX = s.mapCenterX() - r;
        int maxX = s.mapCenterX() + r;
        int minZ = s.mapCenterZ() - r;
        int maxZ = s.mapCenterZ() + r;
        return c.minX() >= minX && c.minX() + 15 < maxX && c.minZ() >= minZ && c.minZ() + 15 < maxZ;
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
