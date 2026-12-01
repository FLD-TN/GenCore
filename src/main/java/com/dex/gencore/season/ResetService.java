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
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
    /** A reset is running: no building until it is over. */
    private volatile boolean resetting;
    /** The template path kicked everybody and restarts the server: no logins until then. */
    private volatile boolean restartPending;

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
            catchUp(week, phase);
            return;
        }
        if (plugin.more().resetEnabled() && phase != Season.Phase.ENDED && resetDue(week + 1)) {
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
        // saved before anything else: the reset restarts the server
        if (week != oldWeek) plugin.kv(LAST_WEEK, String.valueOf(week));
        Bukkit.getPluginManager().callEvent(new SeasonPhaseEvent(oldWeek, week, oldPhase, phase));
        if (phase != oldPhase) {
            String key = "phase-" + phase.name().toLowerCase();
            plugin.messages().broadcast(key, "week", week,
                    "time", WeekClock.duration(season.untilNextPhase()));
            for (Player p : Bukkit.getOnlinePlayers()) plugin.messages().title(p, key + "-title", "week", week);
        }
        if (week > oldWeek && oldWeek >= 1 && plugin.more().resetEnabled() && week <= season.weeks() + 1
                && dueBetween(oldWeek, week)) {
            plugin.getLogger().info("Week " + oldWeek + " -> " + week + ": map reset (every " + everyWeeks() + " week(s))");
            reset(false);
        }
    }

    /** Week last handled ({@code kv}), so a rollover while the server was off is caught up at start-up. */
    private static final String LAST_WEEK = "last-week";

    /**
     * First check after start-up: the server was off when the week rolled over (maintenance, crash). The week change
     * is announced now ({@link SeasonPhaseEvent}: payouts of GenEvents) and the weekly reset runs late.
     */
    private void catchUp(int week, Season.Phase phase) {
        String saved = plugin.kv(LAST_WEEK);
        plugin.kv(LAST_WEEK, String.valueOf(week));
        int old;
        try {
            old = saved == null ? week : Integer.parseInt(saved.trim());
        } catch (NumberFormatException ex) {
            old = week;
        }
        if (old >= week) return;
        plugin.getLogger().warning("The week rolled over while the server was off (week " + old + " -> " + week
                + "): catching up");
        Bukkit.getPluginManager().callEvent(new SeasonPhaseEvent(old, week, phase, phase));
        if (old >= 1 && plugin.more().resetEnabled() && week <= plugin.season().weeks() + 1 && dueBetween(old, week)) {
            plugin.getLogger().info("Week " + old + " -> " + week + ": weekly map reset (late)");
            reset(false);
        }
    }

    /**
     * {@code weekly-reset.every-weeks} (owner 01/12/2026: every 2 weeks, with the clan top payouts): the map is reset
     * when week 1 + n x every-weeks begins (2: weeks 3, 5, 7...).
     */
    private int everyWeeks() {
        return Math.max(1, plugin.cfg().integer("weekly-reset.every-weeks", 2));
    }

    /** Whether the map is reset when this week begins. */
    private boolean resetDue(int week) {
        return week > 1 && (week - 1) % everyWeeks() == 0;
    }

    /** A reset week among old+1 .. week (several weeks may have passed while the server was off). */
    private boolean dueBetween(int old, int week) {
        for (int w = old + 1; w <= week; w++) if (resetDue(w)) return true;
        return false;
    }

    public boolean resetting() {
        return resetting;
    }

    public boolean restartPending() {
        return restartPending;
    }

    /**
     * {@code weekly-reset.mode}: auto (GenMap when it is installed and has learned its pieces, else the template),
     * genmap, template.
     */
    private com.dex.gencore.api.MapRegenerator liveRegenerator() {
        String mode = plugin.cfg().str("weekly-reset.mode", "auto").trim().toLowerCase(Locale.ROOT);
        if (mode.equals("template")) return null;
        com.dex.gencore.api.MapRegenerator r = com.dex.gencore.api.GenMenuApi.mapRegenerator();
        if (r != null && r.ready()) return r;
        if (mode.equals("genmap")) {
            plugin.getLogger().severe("weekly-reset.mode is genmap but GenMap is " + (r == null ? "not installed"
                    : "not ready (/genmap learn)") + ": using the template world");
        }
        return null;
    }

    /**
     * GenMap path: nobody is kicked, no restart. Players in the base world go to spawn and stay there (GenMap keeps
     * them in) while the map is rebuilt; building stays blocked until it is done.
     */
    private void liveReset(com.dex.gencore.api.MapRegenerator regenerator) {
        long now = System.currentTimeMillis();
        try {
            File restored = new File(plugin.getDataFolder(), RESTORED);
            Files.createDirectories(restored.getParentFile().toPath());
            Files.writeString(restored.toPath(), String.valueOf(now));
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not write " + RESTORED + ": " + ex.getMessage());
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getWorld().getName().equalsIgnoreCase(plugin.settings().baseWorld())
                    && !plugin.rules().inSpawn(com.dex.gencore.util.BlockPos.of(p.getLocation()))) {
                plugin.restoreSpawn().toSpawn(p);
            }
        }
        plugin.restoreSpawn().liveReset(now);
        int week = plugin.season().clock().week();
        try {
            regenerator.regenerate(week, () -> {
                resetting = false;
                plugin.getLogger().info("Weekly reset: the map of week " + week + " is ready");
            });
        } catch (RuntimeException ex) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "GenMap failed, the map stays as it is", ex);
            resetting = false;
        }
    }

    /** {@code weekly-reset.sell-piles} (off by default): drops still in the piles are sold for the owner of their generator (else the clan leader). */
    private void sellPiles() {
        double total = 0;
        for (com.dex.gencore.gen.Piles.Pile pile : java.util.List.copyOf(plugin.piles().all())) {
            com.dex.gencore.config.Types.Generator type = plugin.types().generator(pile.key().type());
            if (type == null || pile.count() <= 0) continue;
            Generators.Placed anchor = plugin.gens().anchor(pile.key().cube(), pile.key().type());
            java.util.UUID to = anchor != null ? anchor.owner() : null;
            if (to == null) {
                var claim = plugin.cubes().claim(pile.key().cube());
                var info = claim == null ? null : plugin.clans().info(claim.clan());
                to = info == null ? null : info.leader();
            }
            if (to == null) continue;
            double money = plugin.items().dropValue(type) * pile.count();
            plugin.money().give(Bukkit.getOfflinePlayer(to), money);
            total += money;
        }
        if (total > 0) plugin.getLogger().info("Reset: piles sold for " + total);
    }

    /**
     * Map data wiped (bases, protection blocks, turrets, cores, placed generators: Pika "World resets clear all
     * existing bases, generators, protections"), world restored after a restart. {@code weekly-reset.keep-generators}
     * (off by default): placed generators go back to their owners' storage instead.
     */
    public void reset(boolean season) {
        resetting = true;
        if (!season && plugin.cfg().bool("weekly-reset.sell-piles", false)) sellPiles();
        boolean keepGens = !season && plugin.cfg().bool("weekly-reset.keep-generators", false);
        int stored = 0;
        for (Generators.Placed g : java.util.List.copyOf(plugin.gens().all())) {
            if (keepGens) {
                plugin.genStorage().add(g.owner(), g.type(), g.durability(), 1);
                // the upgrade is not lost with the map: it comes back as its item, to put on a generator again
                if (g.offline()) plugin.deliveries().give(g.owner(), java.util.List.of(plugin.items().offlineUpgrade(1)));
            }
            stored++;
        }
        plugin.clearMap(season);
        plugin.getLogger().info((season ? "Season" : "Weekly") + " reset: " + stored + " generator(s) "
                + (keepGens ? "moved to storage" : "removed"));
        if (season) {
            com.dex.gencore.api.GenMenuApi.seasonEnded();
            for (String c : plugin.more().seasonEndCommands()) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c);
            }
        }
        com.dex.gencore.api.MapRegenerator live = liveRegenerator();
        if (live != null) {
            liveReset(live);
            return;
        }
        File template = new File(plugin.getDataFolder(), plugin.more().resetTemplate() + File.separator
                + plugin.settings().baseWorld());
        if (!template.isDirectory()) {
            plugin.getLogger().severe("No template " + template + ": the map data was reset but the world is kept as it is");
            resetting = false;
            return;
        }
        try {
            Files.writeString(new File(plugin.getDataFolder(), FLAG).toPath(), plugin.settings().baseWorld());
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not write " + FLAG + ": " + ex.getMessage());
            resetting = false;
            return;
        }
        restartPending = true;
        String kick = Text.legacy(plugin.more().resetKickMessage());
        for (Player p : Bukkit.getOnlinePlayers()) p.kickPlayer(kick);
        Bukkit.getScheduler().runTaskLater(plugin, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                plugin.more().resetRestartCommand()), 40L);
    }

    /**
     * Entries of a world folder that belong to players, not to the map: kept on a restore. When the base world is
     * the server's main world ({@code level-name}), Minecraft stores every player's inventory / position
     * ({@code playerdata}), play time ({@code stats}) and advancements there.
     */
    public static final List<String> DEFAULT_KEEP =
            List.of("playerdata", "stats", "advancements", "data", "datapacks", "paper-world.yml");
    /** Written after a restore: time of the restore (players are sent to spawn on their next join). */
    public static final String RESTORED = "data" + File.separator + "world-restored.txt";
    private static final int KEEP_BACKUPS = 3;

    /**
     * Start-up, before worlds load ({@code onLoad}): replaces the base world with the template when a reset left
     * the flag. Never deletes a world without a template to copy.
     */
    public static void restoreIfFlagged(File dataFolder, File worldContainer, String templateName, Logger log) {
        restoreIfFlagged(dataFolder, worldContainer, templateName, true, DEFAULT_KEEP, log);
    }

    /**
     * {@code clearHomes}: Essentials homes and last locations in the restored world are removed (they pointed at the old map).
     * {@code keep}: top level entries of the old world kept as they are (backup copy in data/reset-backup first).
     */
    public static void restoreIfFlagged(File dataFolder, File worldContainer, String templateName, boolean clearHomes,
                                        Collection<String> keep, Logger log) {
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
            Set<String> kept = new HashSet<>();
            for (String k : keep) if (k != null && !k.isBlank()) kept.add(k.trim().toLowerCase(Locale.ROOT));
            Set<String> present = new HashSet<>();
            if (target.exists()) {
                File[] children = target.listFiles();
                if (children != null) {
                    for (File c : children) {
                        if (kept.contains(c.getName().toLowerCase(Locale.ROOT))) present.add(c.getName().toLowerCase(Locale.ROOT));
                    }
                }
                if (!present.isEmpty()) {
                    Path backup = new File(dataFolder, "data" + File.separator + "reset-backup" + File.separator + world
                            + "-" + System.currentTimeMillis()).toPath();
                    // no backup = nothing is deleted
                    for (File c : children) {
                        if (present.contains(c.getName().toLowerCase(Locale.ROOT))) {
                            copy(c.toPath(), backup.resolve(c.getName()));
                        }
                    }
                    pruneBackups(backup.getParent(), world, log);
                }
                clearExcept(target.toPath(), present);
            }
            copyExcept(template.toPath(), target.toPath(), present);
            new File(target, "uid.dat").delete();
            log.info("Restored world " + world + " from " + template + (present.isEmpty() ? "" : " (kept " + present + ")"));
            File restored = new File(dataFolder, RESTORED);
            restored.getParentFile().mkdirs();
            Files.writeString(restored.toPath(), String.valueOf(System.currentTimeMillis()));
            if (clearHomes) clearEssentialsHomes(new File(dataFolder.getParentFile(), "Essentials/userdata"), world, log);
        } catch (IOException ex) {
            log.severe("Could not restore the world: " + ex.getMessage());
        } finally {
            flag.delete();
        }
    }

    /** Time of the last restore, 0 when none. */
    public static long lastRestore(File dataFolder) {
        File f = new File(dataFolder, RESTORED);
        if (!f.isFile()) return 0;
        try {
            return Long.parseLong(Files.readString(f.toPath()).trim());
        } catch (IOException | NumberFormatException ex) {
            return 0;
        }
    }

    /** Only the newest {@value #KEEP_BACKUPS} backups of {@code world} stay. */
    private static void pruneBackups(Path dir, String world, Logger log) {
        File[] all = dir.toFile().listFiles((d, n) -> n.startsWith(world + "-"));
        if (all == null || all.length <= KEEP_BACKUPS) return;
        java.util.Arrays.sort(all, java.util.Comparator.comparing(File::getName));
        for (int i = 0; i < all.length - KEEP_BACKUPS; i++) {
            try {
                delete(all[i].toPath());
            } catch (IOException ex) {
                log.warning("Could not delete old backup " + all[i] + ": " + ex.getMessage());
            }
        }
    }

    /** Deletes everything in {@code dir} except its top level entries named in {@code keep} (lower case). */
    static void clearExcept(Path dir, Set<String> keep) throws IOException {
        File[] children = dir.toFile().listFiles();
        if (children == null) return;
        for (File c : children) {
            if (keep.contains(c.getName().toLowerCase(Locale.ROOT))) continue;
            if (c.isDirectory()) delete(c.toPath());
            else Files.delete(c.toPath());
        }
    }

    /** Copies {@code from} into {@code to}, skipping top level entries named in {@code skip} (lower case). */
    static void copyExcept(Path from, Path to, Set<String> skip) throws IOException {
        Files.createDirectories(to);
        File[] children = from.toFile().listFiles();
        if (children == null) return;
        for (File c : children) {
            if (skip.contains(c.getName().toLowerCase(Locale.ROOT))) continue;
            copy(c.toPath(), to.resolve(c.getName()));
        }
    }

    /**
     * Essentials userdata (before Essentials loads): homes, the /back location and the logout location in
     * {@code world} are removed (Pika clears sethomes on the map reset).
     */
    static void clearEssentialsHomes(File userdata, String world, Logger log) {
        File[] files = userdata.listFiles((d, n) -> n.endsWith(".yml"));
        if (files == null) return;
        int homes = 0;
        for (File f : files) {
            try {
                org.bukkit.configuration.file.YamlConfiguration y =
                        org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(f);
                boolean changed = false;
                var hs = y.getConfigurationSection("homes");
                if (hs != null) {
                    for (String h : hs.getKeys(false)) {
                        if (inWorld(y, "homes." + h, world)) {
                            y.set("homes." + h, null);
                            homes++;
                            changed = true;
                        }
                    }
                }
                for (String k : new String[]{"lastlocation", "logoutlocation"}) {
                    if (inWorld(y, k, world)) {
                        y.set(k, null);
                        changed = true;
                    }
                }
                if (changed) y.save(f);
            } catch (Exception ex) {
                log.warning("Could not clear the homes of " + f.getName() + ": " + ex.getMessage());
            }
        }
        if (homes > 0) log.info("Removed " + homes + " Essentials home(s) in " + world);
    }

    private static boolean inWorld(org.bukkit.configuration.file.YamlConfiguration y, String path, String world) {
        return world.equalsIgnoreCase(y.getString(path + ".world-name", ""))
                || world.equalsIgnoreCase(y.getString(path + ".world", ""));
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
        if (!Files.isDirectory(from)) {
            if (!from.getFileName().toString().equals("session.lock")) {
                Files.createDirectories(to.getParent());
                Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
            }
            return;
        }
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
