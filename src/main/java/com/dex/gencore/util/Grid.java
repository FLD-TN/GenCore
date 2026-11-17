package com.dex.gencore.util;

/**
 * Where the 16x16x16 cube grid starts ({@code world.grid-offset} of config.yml): a cube spans
 * {@code offset + 16k .. offset + 16k + 15} on each axis. 0 0 0 = cubes on chunk sections. Maps built on a shifted
 * grid (map Main: x 9, y 4, z 1) set it so the plugin's cubes match the cube shells of the map.
 */
public final class Grid {

    private static volatile int ox;
    private static volatile int oy;
    private static volatile int oz;

    private Grid() {
    }

    /** Offsets are kept in 0..15. */
    public static void set(int x, int y, int z) {
        ox = Math.floorMod(x, 16);
        oy = Math.floorMod(y, 16);
        oz = Math.floorMod(z, 16);
    }

    public static int x() {
        return ox;
    }

    public static int y() {
        return oy;
    }

    public static int z() {
        return oz;
    }

    public static int cubeX(int blockX) {
        return Math.floorDiv(blockX - ox, 16);
    }

    public static int cubeY(int blockY) {
        return Math.floorDiv(blockY - oy, 16);
    }

    public static int cubeZ(int blockZ) {
        return Math.floorDiv(blockZ - oz, 16);
    }
}
