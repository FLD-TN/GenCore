package com.dex.gencore.util;

import org.bukkit.Location;
import org.bukkit.block.Block;

/** A 16x16x16 cube: block coordinates divided by 16 (rounded down), per world. */
public record CubePos(String world, int x, int y, int z) {

    public static CubePos of(Block block) {
        return BlockPos.of(block).cube();
    }

    public static CubePos of(Location loc) {
        return BlockPos.of(loc).cube();
    }

    public int minX() {
        return x * 16;
    }

    public int minY() {
        return y * 16;
    }

    public int minZ() {
        return z * 16;
    }

    /** Whether the block is inside this cube. */
    public boolean contains(BlockPos b) {
        return b.world().equals(world) && Math.floorDiv(b.x(), 16) == x && Math.floorDiv(b.y(), 16) == y
                && Math.floorDiv(b.z(), 16) == z;
    }

    /** "x y z" of the cube's lowest corner, for messages. */
    public String text() {
        return minX() + " " + minY() + " " + minZ();
    }
}
