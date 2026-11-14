package com.dex.gencore.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class NewDefaultsTest {

    private static YamlConfiguration yaml(String s) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(s);
        return y;
    }

    @Test
    void addedEntryShowsUpInAServerSection() throws Exception {
        var server = yaml("items:\n  tower:\n    name: T\n");
        var bundled = yaml("items:\n  tower:\n    name: B\n  cookie:\n    name: C\n  other:\n    name: O\n");
        Cfg c = new Cfg(server, bundled);
        c.addNewDefaults(List.of("items.cookie"));
        // the server list stays whole, plus the new entry only (not "other")
        assertEquals(List.of("tower", "cookie"), c.keys("items"));
        assertEquals("C", c.section("items.cookie").str("name", ""));
        assertEquals("T", c.section("items.tower").str("name", ""));
    }

    @Test
    void removedDefaultsHidesIt() throws Exception {
        var server = yaml("removed-defaults: [cookie]\nitems:\n  tower:\n    name: T\n");
        var bundled = yaml("items:\n  tower:\n    name: B\n  cookie:\n    name: C\n");
        Cfg c = new Cfg(server, bundled);
        c.addNewDefaults(List.of("items.cookie"));
        assertEquals(List.of("tower"), c.keys("items"));
    }

    @Test
    void nestedSectionKeepsTheAddition() throws Exception {
        var server = yaml("categories:\n  items:\n    entries:\n      totem:\n        price: 1\n");
        var bundled = yaml("categories:\n  items:\n    entries:\n      totem:\n        price: 2\n      pet-box:\n        price: 200\n");
        Cfg c = new Cfg(server, bundled);
        c.addNewDefaults(List.of("categories.items.entries.pet-box"));
        Cfg cat = c.section("categories.items");
        assertNotNull(cat);
        assertEquals(List.of("totem", "pet-box"), cat.keys("entries"));
        assertEquals(200, cat.section("entries.pet-box").integer("price", 0));
    }
}
