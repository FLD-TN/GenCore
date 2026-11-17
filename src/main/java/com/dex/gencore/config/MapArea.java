package com.dex.gencore.config;

import java.util.ArrayList;
import java.util.List;

/**
 * The map part of {@code config.yml}: cube grid offset, the play area (block coordinates, cubes must lie fully
 * inside), no-build areas (KOTH...), the world border and nether / end portals of the base world.
 */
public record MapArea(int gridX, int gridY, int gridZ,
                      int minX, int minZ, int maxX, int maxZ, int minY, int maxY, int borderMarginCubes,
                      boolean setBorder, int borderPadding, boolean blockPortals, List<Area> areas) {

    /** A box where nothing is built, broken or claimed (cubes touching it grown by {@code buffer} neither). */
    public record Area(String id, String name, String world, int minX, int minY, int minZ, int maxX, int maxY,
                       int maxZ, int buffer) {

        public boolean contains(String w, int x, int y, int z, int grow) {
            return world.equalsIgnoreCase(w) && x >= minX - grow && x <= maxX + grow && z >= minZ - grow
                    && z <= maxZ + grow && y >= minY && y <= maxY;
        }
    }

    public static MapArea from(Cfg c, String baseWorld) {
        // older configs: center + size-chunks (square around the center)
        int r = Math.max(1, c.integer("world.size-chunks", 45)) * 8;
        int cx = c.integer("world.center-x", 0);
        int cz = c.integer("world.center-z", 0);
        int x1 = c.integer("world.area.min.x", cx - r);
        int x2 = c.integer("world.area.max.x", cx + r - 1);
        int z1 = c.integer("world.area.min.z", cz - r);
        int z2 = c.integer("world.area.max.z", cz + r - 1);
        int y1 = c.integer("world.area.min-y", -64);
        int y2 = c.integer("world.area.max-y", 319);
        List<Area> areas = new ArrayList<>();
        for (String id : c.keys("no-build-areas")) {
            String p = "no-build-areas." + id + ".";
            int ax1 = c.integer(p + "min.x", 0);
            int ay1 = c.integer(p + "min.y", -64);
            int az1 = c.integer(p + "min.z", 0);
            int ax2 = c.integer(p + "max.x", 0);
            int ay2 = c.integer(p + "max.y", 319);
            int az2 = c.integer(p + "max.z", 0);
            areas.add(new Area(id, c.str(p + "name", id), c.str(p + "world", baseWorld),
                    Math.min(ax1, ax2), Math.min(ay1, ay2), Math.min(az1, az2),
                    Math.max(ax1, ax2), Math.max(ay1, ay2), Math.max(az1, az2),
                    Math.max(0, c.integer(p + "buffer", 0))));
        }
        return new MapArea(c.integer("world.grid-offset.x", 0), c.integer("world.grid-offset.y", 0),
                c.integer("world.grid-offset.z", 0),
                Math.min(x1, x2), Math.min(z1, z2), Math.max(x1, x2), Math.max(z1, z2),
                Math.min(y1, y2), Math.max(y1, y2), Math.max(0, c.integer("world.border-margin-cubes", 0)),
                c.bool("world.border.enabled", true), Math.max(0, c.integer("world.border.padding", 0)),
                c.bool("world.block-portals", true), List.copyOf(areas));
    }

    public boolean sameGrid(MapArea o) {
        return Math.floorMod(gridX - o.gridX, 16) == 0 && Math.floorMod(gridY - o.gridY, 16) == 0
                && Math.floorMod(gridZ - o.gridZ, 16) == 0;
    }

    /** This one with the grid offset of {@code o}. */
    public MapArea withGrid(MapArea o) {
        return new MapArea(o.gridX, o.gridY, o.gridZ, minX, minZ, maxX, maxZ, minY, maxY, borderMarginCubes,
                setBorder, borderPadding, blockPortals, areas);
    }

    /** Centre of the play area (world border). */
    public double centerX() {
        return (minX + maxX + 1) / 2.0;
    }

    public double centerZ() {
        return (minZ + maxZ + 1) / 2.0;
    }

    /** Side of the world border: the longer side of the play area plus the padding on both sides. */
    public double borderSize() {
        return Math.max(maxX - minX + 1, maxZ - minZ + 1) + 2.0 * borderPadding;
    }
}
