package com.dex.gencore.config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Where GenCore's files live in its folder (sorted by topic so the folder stays easy to read):
 * <pre>
 * config.yml, messages.yml, gui.yml, menu.yml   main files
 * generators/   generators.yml, pickaxes.yml
 * defense/      protection-blocks.yml, turrets.yml
 * items/        items.yml, bombs.yml, tactical.yml, totems.yml
 * season/       season.yml
 * player/       loadout.yml, playtime.yml, souls.yml
 * data/         gencore.db, totems-active.yml (written by the plugin, not edited by hand)
 * </pre>
 * Files of an older version still in the folder root are moved to their place on start (nothing is rewritten).
 */
public final class ConfigLayout {

    private ConfigLayout() {
    }

    public static final String GENERATORS = "generators/generators.yml";
    public static final String PICKAXES = "generators/pickaxes.yml";
    public static final String PROTECTION_BLOCKS = "defense/protection-blocks.yml";
    public static final String TURRETS = "defense/turrets.yml";
    public static final String ITEMS = "items/items.yml";
    public static final String BOMBS = "items/bombs.yml";
    public static final String TACTICAL = "items/tactical.yml";
    public static final String TOTEMS = "items/totems.yml";
    public static final String SEASON = "season/season.yml";
    public static final String LOADOUT = "player/loadout.yml";
    public static final String PLAYTIME = "player/playtime.yml";
    public static final String SOULS = "player/souls.yml";
    public static final String DATABASE = "data/gencore.db";
    public static final String TOTEMS_ACTIVE = "data/totems-active.yml";

    /** old name in the folder root -> new place */
    private static final Map<String, String> MOVES = new LinkedHashMap<>();

    static {
        for (String p : new String[]{GENERATORS, PICKAXES, PROTECTION_BLOCKS, TURRETS, ITEMS, BOMBS, TACTICAL, TOTEMS,
                SEASON, LOADOUT, PLAYTIME, SOULS, DATABASE, TOTEMS_ACTIVE}) {
            MOVES.put(p.substring(p.indexOf('/') + 1), p);
        }
        // the database keeps its journal files next to it
        MOVES.put("gencore.db-wal", "data/gencore.db-wal");
        MOVES.put("gencore.db-shm", "data/gencore.db-shm");
        MOVES.put("gencore.db-journal", "data/gencore.db-journal");
    }

    /** Moves files of the old flat layout into their folders (only when the new place is still empty). */
    public static void migrate(File folder, Logger log) {
        if (folder == null || !folder.isDirectory()) return;
        int moved = 0;
        for (Map.Entry<String, String> e : MOVES.entrySet()) {
            File old = new File(folder, e.getKey());
            File now = new File(folder, e.getValue());
            if (!old.isFile() || now.exists()) continue;
            try {
                Files.createDirectories(now.getParentFile().toPath());
                Files.move(old.toPath(), now.toPath());
                moved++;
            } catch (IOException ex) {
                log.warning("Cannot move " + e.getKey() + " to " + e.getValue() + ": " + ex.getMessage());
            }
        }
        if (moved > 0) log.info("Sorted " + moved + " files of the GenCore folder into sub folders");
    }
}
