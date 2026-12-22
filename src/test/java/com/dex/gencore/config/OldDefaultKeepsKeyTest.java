package com.dex.gencore.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 22/12/2026: an old default inside a section reads the new value and its key stays in the section's keys(). */
class OldDefaultKeepsKeyTest {

    @Test
    void oldValueReadsNewAndKeyStays() throws Exception {
        YamlConfiguration server = new YamlConfiguration();
        server.loadFromString("enchant:\n  items:\n    crossbow: { quick_charge: 6, multishot: 1, piercing: 4 }\n");
        YamlConfiguration jar = new YamlConfiguration();
        jar.loadFromString("enchant:\n  items:\n    crossbow: { quick_charge: 2, multishot: 1, piercing: 5 }\n");
        Cfg c = new Cfg(server, jar);
        c.dropOldDefaults(Map.of("enchant.items.crossbow.quick_charge", 6));
        Cfg list = c.section("enchant.items.crossbow");
        assertTrue(list.keys().contains("quick_charge"));
        assertEquals(2, list.integer("quick_charge", 0));
        // changed by hand: stays
        assertEquals(4, list.integer("piercing", 0));
    }
}
