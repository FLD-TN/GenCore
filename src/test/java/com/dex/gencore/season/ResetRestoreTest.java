package com.dex.gencore.season;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResetRestoreTest {

    private static final Logger LOG = Logger.getLogger("test");

    private static void write(Path p, String text) throws IOException {
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    @Test
    void restoreKeepsPlayerDataAndReplacesTheMap(@TempDir Path root) throws IOException {
        Path plugins = root.resolve("plugins");
        Path data = plugins.resolve("GenCore");
        Path worlds = root.resolve("server");
        Path world = worlds.resolve("genpvp_base");
        Path template = data.resolve("template").resolve("genpvp_base");

        write(world.resolve("level.dat"), "old-level");
        write(world.resolve("region/r.0.0.mca"), "old-map");
        write(world.resolve("playerdata/p1.dat"), "inventory");
        write(world.resolve("stats/p1.json"), "playtime");
        write(world.resolve("advancements/p1.json"), "adv");
        write(world.resolve("paper-world.yml"), "anti-xray");

        write(template.resolve("level.dat"), "new-level");
        write(template.resolve("region/r.1.1.mca"), "new-map");
        write(template.resolve("playerdata/builder.dat"), "builder");
        write(template.resolve("session.lock"), "lock");

        write(data.resolve(ResetService.FLAG), "genpvp_base");

        ResetService.restoreIfFlagged(data.toFile(), worlds.toFile(), "template", true,
                ResetService.DEFAULT_KEEP, LOG);

        // map from the template
        assertEquals("new-level", Files.readString(world.resolve("level.dat")));
        assertTrue(Files.exists(world.resolve("region/r.1.1.mca")));
        assertFalse(Files.exists(world.resolve("region/r.0.0.mca")));
        assertFalse(Files.exists(world.resolve("session.lock")));
        // player data of the old world
        assertEquals("inventory", Files.readString(world.resolve("playerdata/p1.dat")));
        assertFalse(Files.exists(world.resolve("playerdata/builder.dat")));
        assertEquals("playtime", Files.readString(world.resolve("stats/p1.json")));
        assertEquals("adv", Files.readString(world.resolve("advancements/p1.json")));
        assertEquals("anti-xray", Files.readString(world.resolve("paper-world.yml")));
        // flag used, restore time written, backup made
        assertFalse(Files.exists(data.resolve(ResetService.FLAG)));
        assertTrue(ResetService.lastRestore(data.toFile()) > 0);
        File[] backups = data.resolve("data/reset-backup").toFile().listFiles();
        assertEquals(1, backups == null ? 0 : backups.length);
        assertTrue(new File(backups[0], "playerdata/p1.dat").isFile());
    }

    @Test
    void noTemplateKeepsTheWorld(@TempDir Path root) throws IOException {
        Path data = root.resolve("plugins/GenCore");
        Path world = root.resolve("server/genpvp_base");
        write(world.resolve("region/r.0.0.mca"), "old-map");
        write(data.resolve(ResetService.FLAG), "genpvp_base");

        ResetService.restoreIfFlagged(data.toFile(), root.resolve("server").toFile(), "template", LOG);

        assertTrue(Files.exists(world.resolve("region/r.0.0.mca")));
        assertEquals(0, ResetService.lastRestore(data.toFile()));
    }
}
