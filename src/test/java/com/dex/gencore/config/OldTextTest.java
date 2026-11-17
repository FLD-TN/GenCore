package com.dex.gencore.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Menus translated to Vietnamese: a server file still holding the English text of the last jar reads the new text. */
class OldTextTest {

    private static YamlConfiguration res(String name) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        try (var in = new InputStreamReader(OldTextTest.class.getClassLoader().getResourceAsStream(name),
                StandardCharsets.UTF_8)) {
            y.load(in);
        }
        return y;
    }

    @Test
    void untouchedEnglishReadsVietnameseHandEditedStays() throws Exception {
        YamlConfiguration server = new YamlConfiguration();
        // as the last jar wrote it
        server.set("menu.prev.name", "&a◀ Previous Page");
        server.set("settings.title", "Settings");
        server.set("my-gens.repair.lore", List.of("&fRestore the durability of the", "&fgenerators in your inventory.",
                "", "&eClick to open"));
        // changed by the owner
        server.set("confirm.title", "Chắc chưa?");
        Cfg c = new Cfg(server, res("gui.yml"));
        c.dropOldDefaults(Cfg.oldText(OldTextTest.class.getClassLoader().getResourceAsStream("old-text/gui.yml"),
                Logger.getAnonymousLogger()));
        assertEquals("&a◀ Trang trước", c.str("menu.prev.name", ""));
        assertEquals("Cài đặt", c.str("settings.title", ""));
        assertEquals("&fHồi độ bền cho các máy", c.list("my-gens.repair.lore").get(0));
        assertEquals("Chắc chưa?", c.str("confirm.title", ""));
    }

    @Test
    void everyOldTextFileReadsAndNoBundledTextIsStillOld() throws Exception {
        for (String f : List.of("gui.yml", "menu.yml", "messages.yml", "player/playtime.yml", "items/items.yml",
                "items/totems.yml", "items/bombs.yml", "items/tactical.yml")) {
            var old = Cfg.oldText(OldTextTest.class.getClassLoader().getResourceAsStream("old-text/" + f),
                    Logger.getAnonymousLogger());
            assertFalse(old.isEmpty(), f);
            YamlConfiguration now = res(f);
            for (var e : old.entrySet()) {
                assertFalse(String.valueOf(now.get(e.getKey())).equals(String.valueOf(e.getValue())),
                        f + " " + e.getKey() + " still holds the old text");
            }
        }
    }
}
