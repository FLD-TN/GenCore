package com.dex.gencore.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;

/** A block position by world name (stable across reloads and world restores). */
public record BlockPos(String world, int x, int y, int z) {

    public static BlockPos of(Block block) {
        return new BlockPos(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
    }

    public static BlockPos of(Location loc) {
        return new BlockPos(loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
    }

    /** {@code null} when the world is not loaded. */
    public Block block() {
        World w = Bukkit.getWorld(world);
        return w == null ? null : w.getBlockAt(x, y, z);
    }

    /** Centre of the block. */
    public Location center() {
        World w = Bukkit.getWorld(world);
        return w == null ? null : new Location(w, x + 0.5, y + 0.5, z + 0.5);
    }

    public boolean chunkLoaded() {
        World w = Bukkit.getWorld(world);
        return w != null && w.isChunkLoaded(x >> 4, z >> 4);
    }

    public BlockPos offset(int dx, int dy, int dz) {
        return new BlockPos(world, x + dx, y + dy, z + dz);
    }

    /** The cube this block belongs to. */
    public CubePos cube() {
        return new CubePos(world, Math.floorDiv(x, 16), Math.floorDiv(y, 16), Math.floorDiv(z, 16));
    }

    /** Whether the two blocks share a face. */
    public boolean touches(BlockPos o) {
        if (!world.equals(o.world)) return false;
        int d = Math.abs(x - o.x) + Math.abs(y - o.y) + Math.abs(z - o.z);
        return d == 1;
    }

    public String text() {
        return x + " " + y + " " + z;
    }
}
