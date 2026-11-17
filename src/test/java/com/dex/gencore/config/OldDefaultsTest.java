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
    void firstMapMainJarValuesReadAsNewDefaults() throws Exception {
        // config.yml as the first map-Main jar wrote it
        var server = yaml("world:\n  base: Main\n  area:\n    min-y: 84\n  border-margin-cubes: 1\n  border:\n    padding: 4\n"
                + "raid:\n  bombs-break-wild-blocks: true\n");
        Cfg c = new Cfg(server, bundled("config.yml"));
        c.dropOldDefaults(OldDefaults.of("config.yml"));
        assertEquals(68, c.integer("world.area.min-y", -1));
        assertEquals(0, c.integer("world.border-margin-cubes", -1));
        assertEquals(0, c.integer("world.border.padding", -1));
        assertEquals(false, c.bool("raid.bombs-break-wild-blocks", true));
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
