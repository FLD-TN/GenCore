package com.dex.gencore.season;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.api.event.SeasonPhaseEvent;
import com.dex.gencore.util.Text;
import com.dex.gencore.world.Generators;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashSet;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Watches the week and the phase (announcements, {@link SeasonPhaseEvent}) and does the weekly map reset when
 * {@code weekly-reset.enabled}: placed generators go back to their owners' storage, the map data is wiped, players
 * are kicked and the server restarts; on the next start-up (before worlds load) the base world folder is replaced by
 * {@code plugins/GenCore/<weekly-reset.template>/<world>}.
 */
public final class ResetService {

    public static final String FLAG = "restore-world.flag";

    private final GenCorePlugin plugin;
    private int lastWeek = -1;
    private Season.Phase lastPhase;
    private final Set<String> warned = new HashSet<>();

    public ResetService(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    /** Every second. */
    public void watch() {
        Season season = plugin.season();
        int week = season.clock().week();
        Season.Phase phase = season.phase();
        if (lastWeek < 0) {
            lastWeek = week;
            lastPhase = phase;
            return;
        }
        if (plugin.more().resetEnabled() && phase != Season.Phase.ENDED) {
            long left = season.clock().untilNextWeek();
            for (int m : plugin.more().resetWarnMinutes()) {
                String key = week + ":" + m;
                if (left <= m * 60_000L && left > (m * 60_000L - 2000) && warned.add(key)) {
                    plugin.messages().broadcast("reset-warning", "minutes", m);
                }
            }
        }
        if (week == lastWeek && phase == lastPhase) return;
        int oldWeek = lastWeek;
        Season.Phase oldPhase = lastPhase;
        lastWeek = week;
        lastPhase = phase;
        Bukkit.getPluginManager().callEvent(new SeasonPhaseEvent(oldWeek, week, oldPhase, phase));
        if (phase != oldPhase) {
            String key = "phase-" + phase.name().toLowerCase();
            plugin.messages().broadcast(key, "week", week,
                    "time", WeekClock.duration(season.untilNextPhase()));
            for (Player p : Bukkit.getOnlinePlayers()) plugin.messages().title(p, key + "-title", "week", week);
        }
        if (week > oldWeek && oldWeek >= 1 && plugin.more().resetEnabled() && week <= season.weeks() + 1) {
            plugin.getLogger().info("Week " + oldWeek + " -> " + week + ": weekly map reset");
            reset(false);
        }
    }

    /** Generators back to storage, map data wiped, world restored after a restart. */
    public void reset(boolean season) {
        int stored = 0;
        for (Generators.Placed g : java.util.List.copyOf(plugin.gens().all())) {
            if (!season) plugin.genStorage().add(g.owner(), g.type(), g.durability(), 1);
            stored++;
        }
        plugin.clearMap(season);
        plugin.getLogger().info((season ? "Season" : "Weekly") + " reset: " + stored + " generator(s) "
                + (season ? "removed" : "moved to storage"));
        if (season) {
            for (String c : plugin.more().seasonEndCommands()) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c);
            }
        }
        File template = new File(plugin.getDataFolder(), plugin.more().resetTemplate() + File.separator
                + plugin.settings().baseWorld());
        if (!template.isDirectory()) {
            plugin.getLogger().severe("No template " + template + ": the map data was reset but the world is kept as it is");
            return;
        }
        try {
            Files.writeString(new File(plugin.getDataFolder(), FLAG).toPath(), plugin.settings().baseWorld());
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not write " + FLAG + ": " + ex.getMessage());
            return;
        }
        String kick = Text.legacy(plugin.more().resetKickMessage());
        for (Player p : Bukkit.getOnlinePlayers()) p.kickPlayer(kick);
        Bukkit.getScheduler().runTaskLater(plugin, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                plugin.more().resetRestartCommand()), 40L);
    }

    /**
     * Start-up, before worlds load ({@code onLoad}): replaces the base world with the template when a reset left
     * the flag. Never deletes a world without a template to copy.
     */
    public static void restoreIfFlagged(File dataFolder, File worldContainer, String templateName, Logger log) {
        File flag = new File(dataFolder, FLAG);
        if (!flag.exists()) return;
        try {
            String world = Files.readString(flag.toPath()).trim();
            File template = new File(dataFolder, templateName + File.separator + world);
            File target = new File(worldContainer, world);
            if (!template.isDirectory()) {
                log.severe("Reset flag found but no template " + template + ": world kept");
                return;
            }
            if (target.exists()) delete(target.toPath());
            copy(template.toPath(), target.toPath());
            new File(target, "uid.dat").delete();
            log.info("Restored world " + world + " from " + template);
        } catch (IOException ex) {
            log.severe("Could not restore the world: " + ex.getMessage());
        } finally {
            flag.delete();
        }
    }

    private static void delete(Path dir) throws IOException {
        Files.walkFileTree(dir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException exc) throws IOException {
                Files.delete(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void copy(Path from, Path to) throws IOException {
        Files.walkFileTree(from, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (!file.getFileName().toString().equals("session.lock")) {
                    Files.copy(file, to.resolve(from.relativize(file)), StandardCopyOption.REPLACE_EXISTING);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
