package com.dex.gencore.config;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertTrue;

class OldTextDotTest {
    @Test
    void dottedOldTextReplacesServerValue() throws Exception {
        java.io.File f = java.io.File.createTempFile("cfg", ".yml");
        java.nio.file.Files.writeString(f.toPath(), "weekly-reset:\n  enabled: false\n");
        Cfg c = Cfg.load(f, new ByteArrayInputStream("weekly-reset:\n  enabled: true\n".getBytes(StandardCharsets.UTF_8)),
                Logger.getLogger("t"));
        c.dropOldDefaults(Cfg.oldText(new ByteArrayInputStream("# x\nweekly-reset.enabled: false\n".getBytes(StandardCharsets.UTF_8)),
                Logger.getLogger("t")));
        assertTrue(c.bool("weekly-reset.enabled", false));
    }
}
