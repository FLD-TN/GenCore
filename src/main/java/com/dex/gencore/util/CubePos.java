package com.dex.gencore.util;

import org.bukkit.Location;
import org.bukkit.block.Block;

/**
 * A 16x16x16 cube, per world: block coordinates minus the grid offset ({@link Grid}), divided by 16 (rounded down).
 */
public record CubePos(String world, int x, int y, int z) {

    public static CubePos of(Block block) {
        return BlockPos.of(block).cube();
    }

    public static CubePos of(Location loc) {
        return BlockPos.of(loc).cube();
    }

    public int minX() {
        return x * 16 + Grid.x();
    }

    public int minY() {
        return y * 16 + Grid.y();
    }

    public int minZ() {
        return z * 16 + Grid.z();
    }

    /** Whether the block is inside this cube. */
    public boolean contains(BlockPos b) {
        return b.world().equals(world) && Grid.cubeX(b.x()) == x && Grid.cubeY(b.y()) == y
                && Grid.cubeZ(b.z()) == z;
    }

    /** "x y z" of the cube's lowest corner, for messages. */
    public String text() {
        return minX() + " " + minY() + " " + minZ();
    }
}
