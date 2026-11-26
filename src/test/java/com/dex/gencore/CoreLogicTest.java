package com.dex.gencore;

import com.dex.gencore.clan.SoloBridge;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.config.Settings;
import com.dex.gencore.config.Types;
import com.dex.gencore.gen.Piles;
import com.dex.gencore.season.WeekClock;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.world.Cubes;
import com.dex.gencore.world.Generators;
import com.dex.gencore.world.Rules;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreLogicTest {

    private static final Logger LOG = Logger.getLogger("test");

    private static Cfg bundled(String name) {
        return Cfg.load(new File("does-not-exist-" + name), CoreLogicTest.class.getClassLoader().getResourceAsStream(name), LOG);
    }

    private static Types types() {
        return Types.load(bundled("generators/generators.yml"), bundled("generators/pickaxes.yml"), bundled("defense/protection-blocks.yml"), LOG);
    }

    @Test
    void numbers() {
        Numbers.shortFrom(1_000_000);
        assertEquals("1.250", Numbers.grouped(1250));
        assertEquals("999.999", Numbers.format(999_999));
        assertEquals("2,5M", Numbers.format(2_500_000));
        assertEquals("80,3B", Numbers.format(80_300_000_000d));
        assertEquals("110B", Numbers.format(110_000_000_000d));
        assertEquals("10T", Numbers.format(10_000_000_000_000d));
        assertEquals("3,75", Numbers.format(3.75));
        assertEquals("93.750$", Numbers.money(93_750));
        Numbers.shortFrom(0);
        assertEquals("1.000.000", Numbers.format(1_000_000));
        Numbers.shortFrom(1_000_000);
    }

    @Test
    void bundledTables() {
        Types t = types();
        assertEquals(34, t.generators().size());
        assertEquals("cobble", t.generators().get(0).id());
        Types.Generator multiverse = t.generator("multiverse");
        assertEquals(34, multiverse.tier());
        assertEquals(56_250, multiverse.income()); // 75% of the old table (owner 26/11/2026)
        assertEquals(110_000_000_000d, multiverse.price());
        assertEquals(5, multiverse.unlockWeek());
        assertEquals(3, multiverse.durability());
        assertEquals(Material.PEARLESCENT_FROGLIGHT, multiverse.block());
        assertNull(t.next(multiverse));
        assertEquals(t.generator("coal"), t.next(t.generator("cobble")));

        assertEquals(7, t.pickaxes().size());
        assertEquals(t.generator("iron_block").tier(), t.pickaxe("wooden").maxTier());
        assertEquals(t.generator("quartz_block").tier(), t.pickaxe("iron").maxTier());
        assertEquals(Integer.MAX_VALUE, t.pickaxe("netherite").maxTier());
        // the balanced table only grows
        int last = 0;
        for (Types.Pickaxe p : t.pickaxes()) {
            assertTrue(p.maxTier() > last, p.id());
            last = p.maxTier();
        }
        assertEquals(26, t.protections().size()); // 14 blocks + pressure plate, slab, doors, trapdoors, button, 6 gates
        assertEquals(300, t.protection("lime_concrete").hits());
        assertEquals(2500, t.protection("lime_concrete").price());
    }

    @Test
    void serverValuesWinOverBundled() {
        Cfg merged = Cfg.load(new File("nope"), CoreLogicTest.class.getClassLoader().getResourceAsStream("config.yml"), LOG);
        assertEquals(4, merged.integer("drops.amount", 0), "bundled value when the server file lacks it");
        Settings s = Settings.from(merged, LOG);
        assertEquals(8, s.dropInterval()); // Pika: 8 s x4 (owner 26/11/2026)
        assertEquals(8, s.gensPerCube());
        assertEquals(100, s.corePrice(0));
        assertEquals(800, s.corePrice(3));
        assertEquals(0.55, s.repairPercent(), 1e-9);

        org.bukkit.configuration.file.YamlConfiguration file = new org.bukkit.configuration.file.YamlConfiguration();
        file.set("drops.amount", 8);
        org.bukkit.configuration.file.YamlConfiguration jar = new org.bukkit.configuration.file.YamlConfiguration();
        jar.set("drops.amount", 4);
        jar.set("drops.interval-seconds", 5);
        Cfg both = new Cfg(file, jar);
        assertEquals(8, both.integer("drops.amount", 0), "the server's value wins");
        assertEquals(5, both.integer("drops.interval-seconds", 0), "missing on the server: the jar's");
        assertEquals(7, both.integer("drops.missing", 7), "missing everywhere: the code's");
    }

    @Test
    void weekClock() {
        AtomicLong now = new AtomicLong(1_000_000);
        WeekClock w = new WeekClock(1_000_000, now::get);
        assertEquals(1, w.week());
        now.addAndGet(WeekClock.WEEK_MS - 1);
        assertEquals(1, w.week());
        now.addAndGet(1);
        assertEquals(2, w.week());
        assertEquals(WeekClock.WEEK_MS, w.untilNextWeek());
        w.override(5);
        assertEquals(5, w.week());
        now.set(0);
        w.override(0);
        assertEquals(1, w.week(), "before the season starts");
        assertEquals("2 ngày 3 giờ", WeekClock.duration((2 * 86400 + 3 * 3600 + 59) * 1000L));
    }

    @Test
    void pilesCapAndTake() {
        Piles piles = new Piles(null);
        Piles.Key k = new Piles.Key(new CubePos("w", 0, 4, 0), "coal");
        assertEquals(4, piles.add(k, 4, 10));
        assertEquals(4, piles.add(k, 4, 10));
        assertEquals(2, piles.add(k, 4, 10), "only up to the cap");
        assertTrue(piles.full(k, 10));
        Piles.Pile p = piles.get(k);
        assertEquals(6, piles.take(p, 6));
        assertEquals(4, p.count());
        assertEquals(4, piles.take(p, 64));
        assertNull(piles.get(k), "an empty pile is dropped");
    }

    @Test
    void cubeCoordinates() {
        BlockPos b = new BlockPos("w", -1, 70, 31);
        assertEquals(new CubePos("w", -1, 4, 1), b.cube());
        assertTrue(b.cube().contains(new BlockPos("w", -16, 64, 16)));
        assertFalse(b.cube().contains(new BlockPos("w", 0, 64, 16)));
        assertTrue(new BlockPos("w", 0, 0, 0).touches(new BlockPos("w", 0, 1, 0)));
        assertFalse(new BlockPos("w", 0, 0, 0).touches(new BlockPos("w", 1, 1, 0)));
    }

    @Test
    void shiftedGrid() {
        // a map whose cubes start at x 9, y 4, z 1 (map Main before it was moved onto chunks)
        com.dex.gencore.util.Grid.set(9, 4, 1);
        try {
            CubePos c = new BlockPos("w", 9, 84, 1).cube();
            assertEquals(new CubePos("w", 0, 5, 0), c);
            assertEquals(9, c.minX());
            assertEquals(84, c.minY());
            assertEquals(1, c.minZ());
            assertEquals(c, new BlockPos("w", 24, 99, 16).cube(), "last block of the same cube");
            assertEquals(new CubePos("w", -1, 4, -1), new BlockPos("w", 8, 83, 0).cube());
            assertTrue(c.contains(new BlockPos("w", 24, 99, 16)));
            assertFalse(c.contains(new BlockPos("w", 25, 99, 16)));
        } finally {
            com.dex.gencore.util.Grid.set(0, 0, 0);
        }
    }

    @Test
    void spawnBorderAndRelations() {
        Settings s = Settings.from(bundled("config.yml"), LOG);
        com.dex.gencore.config.MapArea m = com.dex.gencore.config.MapArea.from(bundled("config.yml"), s.baseWorld());
        assertEquals("Main", s.baseWorld());
        Cubes cubes = new Cubes(null);
        Rules rules = new Rules(() -> s, () -> m, SoloBridge::new, cubes);
        com.dex.gencore.util.Grid.set(m.gridX(), m.gridY(), m.gridZ());
        try {
            assertEquals(0, m.gridX(), "cubes on chunks");
            assertTrue(rules.inSpawn(new BlockPos("Main", 1, 92, 15)));
            assertFalse(rules.inSpawn(new BlockPos("Main", 200, 92, 0)));
            // spawn x -32..15 = cubes -2..0; the 16 buffer = the blue ring (cube 1, x 16..31), not cube 2
            assertTrue(rules.cubeNearSpawn(new CubePos("Main", 1, 5, 0)));
            assertFalse(rules.cubeNearSpawn(new CubePos("Main", 2, 5, 0)));
            // the ring: no building, but not spawn (PvP there)
            assertFalse(rules.inSpawn(new BlockPos("Main", 30, 90, 0)));
            assertEquals("khu quanh spawn", rules.areaAt(new BlockPos("Main", 30, 90, 0)).name());
            assertNotNull(rules.cubeNearArea(new CubePos("Main", 1, 5, 0)));
            assertNull(rules.cubeNearArea(new CubePos("Main", 2, 5, 1)), "first base cube outside the ring, beside the east road");
            assertNotNull(rules.cubeNearArea(new CubePos("Main", 2, 5, 0)), "x 32..47 z 0..15 is the east road");
            // 33 x 33 cubes, edge cubes too (margin 0); cube layers y 64..207 (sunken cubes of the ground layer)
            assertTrue(rules.cubeInsideMap(new CubePos("Main", 14, 5, 14)), "x 224..239, z 224..239");
            assertTrue(rules.cubeInsideMap(new CubePos("Main", 15, 5, 0)), "edge cube x 240..255");
            assertTrue(rules.cubeInsideMap(new CubePos("Main", -17, 5, -16)), "corner cube x -272.., z -256..");
            assertEquals("border", rules.outsideReason(new CubePos("Main", 16, 5, 0)), "x 256.. is past the edge");
            assertEquals("border", rules.outsideReason(new CubePos("Main", 0, 5, -17)));
            assertTrue(rules.cubeInsideMap(new CubePos("Main", 3, 4, 3)), "ground layer y 64..79 (sunken cubes)");
            assertEquals("low", rules.outsideReason(new CubePos("Main", 3, 3, 3)), "y 48..63");
            assertTrue(rules.cubeInsideMap(new CubePos("Main", 3, 12, 3)), "top layer y 192..207");
            assertEquals("high", rules.outsideReason(new CubePos("Main", 3, 13, 3)), "above the map");
            // KOTH x -32..15, z -112..-65, no buffer: the cubes around it are claimable
            assertEquals("khu KOTH", rules.areaAt(new BlockPos("Main", 0, 90, -80)).name());
            // roads x -16..-1: ground + the corridor y 80..95 only; cubes beside and above stay claimable
            assertTrue(rules.noBuild(new BlockPos("Main", -8, 90, 150)), "south road corridor");
            assertTrue(rules.noBuild(new BlockPos("Main", 200, 79, 8)), "east road surface");
            assertFalse(rules.noBuild(new BlockPos("Main", -8, 96, 150)), "cube floor above the road");
            assertFalse(rules.noBuild(new BlockPos("Main", 0, 90, 150)), "cube beside the road");
            assertNotNull(rules.cubeNearArea(new CubePos("Main", -1, 5, 8)), "the road cube itself");
            assertNull(rules.cubeNearArea(new CubePos("Main", -1, 6, 8)), "cube above the road");
            assertNull(rules.cubeNearArea(new CubePos("Main", 0, 5, 8)), "cube beside the road");
            assertTrue(rules.noBuild(new BlockPos("Main", 0, 90, -80)));
            assertTrue(rules.noBuild(new BlockPos("Main", -8, 90, -40)), "north road between spawn and KOTH");
            assertTrue(rules.noBuild(new BlockPos("Main", -8, 90, -200)), "north road behind KOTH to the edge");
            assertFalse(rules.noBuild(new BlockPos("Main", -8, 100, -200)), "cubes above it stay");
            assertFalse(rules.noBuild(new BlockPos("Main", 100, 90, -40)));
            assertNotNull(rules.cubeNearArea(new CubePos("Main", 0, 5, -5)), "the KOTH cube itself");
            assertNull(rules.cubeNearArea(new CubePos("Main", 0, 5, -4)), "cube just south of KOTH");
            assertNull(rules.cubeNearArea(new CubePos("Main", 1, 5, -6)), "cube just east of KOTH");
            assertNull(rules.cubeNearArea(new CubePos("Main", -3, 5, -6)), "cube just west of KOTH");
            assertNull(rules.cubeNearArea(new CubePos("Main", 0, 5, -8)), "cube just north of KOTH");
            assertEquals(-8.0, m.centerX());
            assertEquals(8.0, m.centerZ());
            assertEquals(528.0, m.borderSize(), "flush with the outer cubes x -272..255");
        } finally {
            com.dex.gencore.util.Grid.set(0, 0, 0);
        }

        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        BlockPos core = new BlockPos("Main", 160, 70, 160);
        cubes.add(core.cube(), alice, core, 1);
        assertEquals(Rules.Relation.OWNER, rules.relation(alice, core.offset(1, 0, 0)));
        assertEquals(Rules.Relation.OUTSIDER, rules.relation(bob, core.offset(1, 0, 0)));
        assertEquals(Rules.Relation.UNCLAIMED, rules.relation(bob, new BlockPos("Main", 300, 70, 300)));
        assertTrue(rules.active(core.offset(2, 2, 2), alice));
        assertFalse(rules.active(core.offset(2, 2, 2), bob));
        cubes.remove(core.cube());
        assertFalse(rules.active(core.offset(2, 2, 2), alice), "no core, nothing works");
    }

    @Test
    void generatorIndex() {
        Generators gens = new Generators(null);
        UUID owner = UUID.randomUUID();
        BlockPos a = new BlockPos("w", 1, 64, 1);
        BlockPos b = new BlockPos("w", 2, 64, 1);
        gens.add(b, "coal", 3, owner, owner, 20);
        gens.add(a, "coal", 3, owner, owner, 10);
        gens.add(new BlockPos("w", 3, 64, 1), "iron", 3, owner, owner, 5);
        assertEquals(3, gens.countIn(a.cube()));
        assertEquals(3, gens.countOwnedBy(owner));
        assertEquals(a, gens.anchor(a.cube(), "coal").pos(), "the oldest generator holds the pile");
        gens.remove(a);
        assertEquals(b, gens.anchor(a.cube(), "coal").pos());
        gens.change(gens.at(b), "iron", 2);
        assertNull(gens.anchor(a.cube(), "coal"));
        assertEquals(2, gens.at(b).durability());
    }
}
