package com.dex.gencore;

import com.dex.gencore.clan.SoloBridge;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.config.Settings;
import com.dex.gencore.config.Types;
import com.dex.gencore.gen.Piles;
import com.dex.gencore.season.WeekClock;
import com.dex.gencore.shop.ShopConfig;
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
        return Types.load(bundled("generators.yml"), bundled("pickaxes.yml"), bundled("protection-blocks.yml"), LOG);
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
        assertEquals(75_000, multiverse.income());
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
        assertEquals(5, s.dropInterval());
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
    void weeklyDiscount() {
        ShopConfig shop = ShopConfig.from(bundled("shop.yml"), LOG);
        ShopConfig.Category gens = shop.category("generators");
        assertNotNull(gens);
        // B71: no discount by default, base price everywhere
        ShopConfig.discounts = false;
        assertEquals(0, gens.discount(4));
        assertEquals(110_000_000_000d, gens.price(110_000_000_000d, 4), 1);
        // the weekly table still works when discounts are switched on
        java.util.TreeMap<Integer, Double> table = new java.util.TreeMap<>(java.util.Map.of(1, 0d, 2, 10d, 4, 30d));
        ShopConfig.Category weekly = new ShopConfig.Category(gens.id(), gens.type(), gens.name(), gens.icon(), gens.description(),
                table, gens.entries());
        ShopConfig.discounts = true;
        try {
            assertEquals(0, weekly.discount(1));
            assertEquals(10, weekly.discount(2));
            assertEquals(30, weekly.discount(9), "after the last key the last rate stays");
            assertEquals(77_000_000_000d, weekly.price(110_000_000_000d, 4), 1);
        } finally {
            ShopConfig.discounts = false;
        }
        ShopConfig.Category utility = shop.category("utility");
        assertTrue(utility.entries().stream().anyMatch(e -> e.kind() == ShopConfig.Kind.CORE));
        assertTrue(shop.category("combat").entries().stream().anyMatch(e -> e.material() == Material.IRON_SWORD));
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
    void spawnBorderAndRelations() {
        Settings s = Settings.from(bundled("config.yml"), LOG);
        Cubes cubes = new Cubes(null);
        Rules rules = new Rules(() -> s, SoloBridge::new, cubes);
        assertTrue(rules.inSpawn(new BlockPos("genpvp_base", 0, 70, 0)));
        assertFalse(rules.inSpawn(new BlockPos("genpvp_base", 200, 70, 0)));
        assertTrue(rules.cubeNearSpawn(new CubePos("genpvp_base", 4, 4, 0)), "x 64..79 is within the 32 buffer");
        assertFalse(rules.cubeNearSpawn(new CubePos("genpvp_base", 6, 4, 0)), "x 96.. is outside");
        assertTrue(rules.cubeInsideMap(new CubePos("genpvp_base", 20, 4, 20)));
        assertFalse(rules.cubeInsideMap(new CubePos("genpvp_base", 22, 4, 0)), "touches the 360 border");

        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        BlockPos core = new BlockPos("genpvp_base", 160, 70, 160);
        cubes.add(core.cube(), alice, core, 1);
        assertEquals(Rules.Relation.OWNER, rules.relation(alice, core.offset(1, 0, 0)));
        assertEquals(Rules.Relation.OUTSIDER, rules.relation(bob, core.offset(1, 0, 0)));
        assertEquals(Rules.Relation.UNCLAIMED, rules.relation(bob, new BlockPos("genpvp_base", 300, 70, 300)));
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
