package com.dex.gencore.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OldDefaultsTest {

    private static YamlConfiguration yaml(String s) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(s);
        return y;
    }

    private static YamlConfiguration bundled(String name) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        try (var in = new InputStreamReader(OldDefaultsTest.class.getClassLoader().getResourceAsStream(name),
                StandardCharsets.UTF_8)) {
            y.load(in);
        }
        return y;
    }

    @Test
    void oldTurretDamageReadsTheOwnersDamage() throws Exception {
        // turrets.yml of the first jar (wooden, netherite, flamethrower), of the Pika-damage jar (stone, iron);
        // diamond was changed by hand; golden holds the owner's 19/11 damage (doubled 06/12/2026)
        var server = yaml("turrets:\n  wooden: {damage: 2}\n  netherite: {damage: 3}\n  flamethrower: {damage: 5}\n"
                + "  stone: {damage: 2.5}\n  iron: {damage: 2.85}\n  diamond: {damage: 6}\n  golden: {damage: 3.25}\n");
        Cfg c = new Cfg(server, bundled("defense/turrets.yml"));
        c.dropOldDefaults(OldDefaults.of("turrets.yml"));
        assertEquals(3.5, c.num("turrets.wooden.damage", -1));
        assertEquals(4.5, c.num("turrets.stone.damage", -1));
        assertEquals(5.5, c.num("turrets.iron.damage", -1));
        assertEquals(6.5, c.num("turrets.golden.damage", -1));
        assertEquals(10.0, c.num("turrets.netherite.damage", -1));
        assertEquals(2.0, c.num("turrets.flamethrower.damage", -1));
        assertEquals(6.0, c.num("turrets.diamond.damage", -1));
        assertEquals(false, c.bool("turrets.flamethrower.for-sale", true));
    }

    @Test
    void oldTurretShopLayoutReadsTheLayoutWithoutFlamethrower() throws Exception {
        var server = yaml("shop-layouts:\n  shop-utility-turrets:\n    pages:\n      1:\n        12: wooden\n"
                + "        13: stone\n        14: iron\n        15: golden\n        16: diamond\n        22: netherite\n"
                + "        24: flamethrower\n        30: chest\n        31: hopper\n        32: scaffolding\n"
                + "        33: ladder\n        34: sign\n        40: core\n        41: beacon-personal\n");
        Cfg c = new Cfg(server, bundled("menu.yml"));
        c.dropOldDefaults(OldDefaults.of("menu.yml"));
        assertEquals("netherite", c.str("shop-layouts.shop-utility-turrets.pages.1.23", ""));
        assertEquals("", c.str("shop-layouts.shop-utility-turrets.pages.1.24", ""));
    }

    @Test
    void firstMapMainJarValuesReadAsNewDefaults() throws Exception {
        // config.yml as the first map-Main jar wrote it
        var server = yaml("world:\n  base: Main\n  area:\n    min-y: 84\n  border-margin-cubes: 1\n  border:\n    padding: 4\n"
                + "raid:\n  bombs-break-wild-blocks: true\n");
        Cfg c = new Cfg(server, bundled("config.yml"));
        c.dropOldDefaults(OldDefaults.of("config.yml"));
        assertEquals(64, c.integer("world.area.min-y", -1));
        assertEquals(0, c.integer("world.border-margin-cubes", -1));
        assertEquals(0, c.integer("world.border.padding", -1));
        assertEquals(false, c.bool("raid.bombs-break-wild-blocks", true));
    }

    @Test
    void mapMainMovedOntoChunks() throws Exception {
        // config.yml of the jar before the move (grid 9 4 1)
        var server = yaml("world:\n  grid-offset: {x: 9, y: 4, z: 1}\n  area:\n    min: {x: -263, z: -255}\n"
                + "    max: {x: 264, z: 272}\n    min-y: 68\n    max-y: 211\n"
                + "spawn:\n  min: {x: -23, y: -64, z: -15}\n  max: {x: 24, y: 320, z: 32}\n"
                + "no-build-areas:\n  koth:\n    name: 'khu KOTH'\n    min: {x: -23, y: -64, z: -111}\n"
                + "    max: {x: 24, y: 320, z: -64}\n    buffer: 16\n"
                + "  road-west:\n    name: 'đường chính'\n    min: {x: -263, y: -64, z: 1}\n    max: {x: -40, y: 99, z: 16}\n");
        Cfg c = new Cfg(server, bundled("config.yml"));
        c.dropOldDefaults(OldDefaults.of("config.yml"));
        MapArea m = MapArea.from(c, "Main");
        assertEquals(0, m.gridX());
        assertEquals(0, m.gridY());
        assertEquals(0, m.gridZ());
        assertEquals(-8.0, m.centerX());
        assertEquals(8.0, m.centerZ());
        assertEquals(64, c.integer("world.area.min-y", -1));
        assertEquals(207, c.integer("world.area.max-y", -1));
        assertEquals(-32, c.integer("spawn.min.x", 0));
        assertEquals(31, c.integer("spawn.max.z", 0));
        MapArea.Area koth = m.areas().stream().filter(x -> x.id().equals("koth")).findFirst().orElseThrow();
        assertEquals(-32, koth.minX());
        assertEquals(-65, koth.maxZ());
        assertEquals(0, koth.buffer(), "KOTH has no ring, cubes around it are claimable");
        MapArea.Area west = m.areas().stream().filter(x -> x.id().equals("road-west")).findFirst().orElseThrow();
        assertEquals(-272, west.minX());
        assertEquals(0, west.minZ());
        assertEquals(95, west.maxY());
    }

    @Test
    void anyOfSeveralOldValues() throws Exception {
        Cfg bundled = new Cfg(null, bundled("messages.yml"));
        List<String> now = bundled.list("no-prefix");
        for (String old : List.of("[cube-info-claimed, cube-info-free, cube-info-spawn, cube-info-border]",
                "[cube-info-claimed, cube-info-free, cube-info-spawn, cube-info-border, cube-info-area]")) {
            Cfg c = new Cfg(yaml("no-prefix: " + old + "\n"), bundled("messages.yml"));
            c.dropOldDefaults(OldDefaults.of("messages.yml"));
            assertEquals(now, c.list("no-prefix"), old);
        }
        // changed by hand: kept
        Cfg c = new Cfg(yaml("no-prefix: [cube-info-free]\n"), bundled("messages.yml"));
        c.dropOldDefaults(OldDefaults.of("messages.yml"));
        assertEquals(List.of("cube-info-free"), c.list("no-prefix"));
    }
}
