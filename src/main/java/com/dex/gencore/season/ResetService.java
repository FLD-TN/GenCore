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
            // closed for a reset before a restart: open again when it finished (not while one runs now)
            if (!resetting && !restartPending) afterStart();
            return;
        }
        resetDay(season, week, phase);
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

    // ------------------------------------------------------------------ reset day (owner 01/12/2026)

    /** kv: time the server was closed for the reset (whitelist on), empty when open. */
    private static final String LOCK = "reset-lock";
    /** kv: "template" when the reset restarts the server (the world is restored at start-up). */
    private static final String LOCK_MODE = "reset-lock-mode";
    /** kv: "1" when the whitelist was already on before the lock (then it stays on afterwards). */
    private static final String LOCK_WL = "reset-lock-whitelist";
    private net.kyori.adventure.bossbar.BossBar dayBar;
    private long lastSlot = Long.MIN_VALUE;

    /** A week whose end is a map reset (the reset runs when the next week begins). */
    private boolean resetAhead(Season season, int week, Season.Phase phase) {
        return plugin.more().resetEnabled() && phase != Season.Phase.ENDED && week + 1 <= season.weeks() + 1
                && resetDue(week + 1) && season.clock().started();
    }

    /**
     * The day of a map reset, from 00:00 (season.yml timezone): a countdown bossbar and a chat notice every
     * {@code weekly-reset.notice.every-minutes}; {@code warn-minutes} before it chat + title; staff are told when the
     * new map is not ready; {@code lock-seconds} before it everybody goes to spawn, is kicked and the whitelist goes on.
     */
    private void resetDay(Season season, int week, Season.Phase phase) {
        if (testAt > 0 && season.clock().now() >= testAt) {
            finishTest();
            return;
        }
        if (testAt <= 0 && !resetAhead(season, week, phase)) {
            hideDayBar();
            return;
        }
        long now = season.clock().now();
        boolean test = testAt > 0;
        long left = test ? testAt - now : season.clock().untilNextWeek();
        java.time.ZoneId zone = season.clock().zone();
        java.time.ZonedDateTime at = java.time.Instant.ofEpochMilli(now + left).atZone(zone);
        // a reset at 00:00 belongs to the day before (Sunday 24:00): its notices run that whole day
        long dayStart = java.time.Instant.ofEpochMilli(now + left - 1).atZone(zone).toLocalDate().atStartOfDay(zone)
                .toInstant().toEpochMilli();
        if (test) dayStart = testStart;
        long lockMs = Math.max(0, plugin.cfg().integer("weekly-reset.lock-seconds", 60)) * 1000L;
        String time = at.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
        String key = test ? "test" + testStart : String.valueOf(week);
        // staff: 60, 30 and 10 minutes before, when the new map would not be made
        for (int m : new int[]{60, 30, 10}) {
            if (left <= m * 60_000L && warned.add(key + ":ready" + m)) {
                String why = mapNotReady();
                if (why != null) staff("reset-not-ready", why);
            }
        }
        if (now < dayStart) {
            hideDayBar();
            return;
        }
        if (left > lockMs) {
            if (plugin.cfg().bool("weekly-reset.notice.bossbar", true)) {
                if (dayBar == null) {
                    dayBar = net.kyori.adventure.bossbar.BossBar.bossBar(net.kyori.adventure.text.Component.empty(), 1f,
                            net.kyori.adventure.bossbar.BossBar.Color.RED, net.kyori.adventure.bossbar.BossBar.Overlay.PROGRESS);
                }
                dayBar.name(plugin.messages().component("reset-bossbar", "time", time, "left", WeekClock.duration(left)));
                long span = Math.max(1, now + left - dayStart);
                dayBar.progress((float) Math.max(0, Math.min(1, (double) left / span)));
                for (Player p : Bukkit.getOnlinePlayers()) p.showBossBar(dayBar);
            }
            // chat every N minutes (also right away on the first second of the day / after a restart), until the
            // minute warnings take over
            int firstWarn = 0;
            for (int m : plugin.more().resetWarnMinutes()) if (m * 60_000L > lockMs) firstWarn = Math.max(firstWarn, m);
            long every = Math.max(1, plugin.cfg().integer("weekly-reset.notice.every-minutes", 30)) * 60_000L;
            long slot = left / every;
            if (slot != lastSlot && left > firstWarn * 60_000L + 30_000L) {
                plugin.messages().broadcast("reset-day", "time", time, "left", WeekClock.duration(left));
            }
            lastSlot = slot;
        } else {
            hideDayBar();
        }
        for (int m : plugin.more().resetWarnMinutes()) {
            // the last minute is the lock itself
            if (m * 60_000L <= lockMs) continue;
            if (left <= m * 60_000L && left > (m * 60_000L - 2000) && warned.add(key + ":" + m)) {
                plugin.messages().broadcast("reset-warning", "minutes", m);
                for (Player p : Bukkit.getOnlinePlayers()) plugin.messages().title(p, "reset-warning-title", "minutes", m);
            }
        }
        if (lockMs > 0 && left <= lockMs && warned.add(key + ":lock")) {
            String why = mapNotReady();
            if (why != null) {
                plugin.getLogger().severe("Map reset of week " + (week + 1) + " is not ready (" + why
                        + "): the map is NOT reset this time, the server stays open");
                staff("reset-not-ready-skip", why);
                return;
            }
            lock(true);
        }
    }

    // ------------------------------------------------------------------ test (/genadmin resetday test <minutes>)

    /** A test reset day running: the pretended reset time (epoch ms), 0 = none. */
    private long testAt;
    private long testStart;

    /**
     * Owner 01/12/2026: the reset day played now in {@code minutes} minutes (bossbar, notices, warnings, lock, then
     * a payout TEST that gives nothing, then a REAL map reset). The week and the real payouts are not touched.
     */
    public String startTest(int minutes) {
        if (resetting) return "Đang reset map, đợi xong đã";
        String why = mapNotReady();
        if (why != null) return "Map mới chưa sẵn sàng: " + why;
        hideDayBar();
        testStart = System.currentTimeMillis();
        testAt = testStart + Math.max(2, minutes) * 60_000L;
        plugin.getLogger().warning("Reset day TEST started: map reset in " + Math.max(2, minutes) + " minute(s)");
        return null;
    }

    public boolean testRunning() {
        return testAt > 0;
    }

    public long testLeft() {
        return testAt <= 0 ? 0 : Math.max(0, testAt - System.currentTimeMillis());
    }

    /** Stops a test before its end: the bar goes, the server opens again if the test closed it. */
    public void stopTest() {
        testAt = 0;
        hideDayBar();
        if (!resetting) unlock();
    }

    private void finishTest() {
        testAt = 0;
        hideDayBar();
        String cmd = plugin.cfg().str("weekly-reset.test-payout-command", "ge payout test").trim();
        if (!cmd.isEmpty()) {
            try {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.startsWith("/") ? cmd.substring(1) : cmd);
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("Test payout command failed: " + ex.getMessage());
            }
        }
        plugin.getLogger().warning("Reset day TEST: the map is reset now");
        reset(false);
    }

    private void hideDayBar() {
        if (dayBar == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(dayBar);
        dayBar = null;
        lastSlot = Long.MIN_VALUE;
    }

    private void staff(String key, String why) {
        plugin.getLogger().severe("Map reset: " + why);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("gencore.admin")) plugin.messages().send(p, key, "reason", why);
        }
    }

    /** Why the map could not be made new now (null = ready): GenMap ready, else the template world folder. */
    public String mapNotReady() {
        if (liveRegenerator() != null) return null;
        String mode = plugin.cfg().str("weekly-reset.mode", "auto").trim().toLowerCase(Locale.ROOT);
        if (mode.equals("genmap")) return "GenMap chưa sẵn sàng (/genmap learn)";
        File template = new File(plugin.getDataFolder(), plugin.more().resetTemplate() + File.separator
                + plugin.settings().baseWorld());
        if (!template.isDirectory()) return "GenMap chưa sẵn sàng và không có bản mẫu " + template.getPath();
        return null;
    }

    public boolean locked() {
        String v = plugin.kv(LOCK);
        return v != null && !v.isBlank();
    }

    /**
     * Closes the server for the reset: last notice, everybody to spawn, then (after 2 seconds when {@code delayed},
     * so the spawn teleport is done) everybody kicked except staff ({@code gencore.admin}) and the whitelist on.
     */
    private void lock(boolean delayed) {
        boolean wasLocked = locked();
        if (!wasLocked) {
            plugin.kv(LOCK_WL, Bukkit.hasWhitelist() ? "1" : "0");
            plugin.kv(LOCK, String.valueOf(System.currentTimeMillis()));
        }
        Bukkit.setWhitelist(true);
        if (delayed || !wasLocked) plugin.getLogger().info("Map reset: server closed (whitelist on), players sent to spawn and kicked");
        if (delayed) plugin.messages().broadcast("reset-final");
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (delayed) plugin.messages().title(p, "reset-final-title");
            if (!p.hasPermission("gencore.admin")) plugin.restoreSpawn().toSpawn(p);
        }
        Runnable kick = () -> {
            net.kyori.adventure.text.Component msg = plugin.messages().component("reset-kick");
            for (Player p : List.copyOf(Bukkit.getOnlinePlayers())) {
                if (!p.hasPermission("gencore.admin")) p.kick(msg);
            }
        };
        if (delayed) Bukkit.getScheduler().runTaskLater(plugin, kick, 40L);
        else kick.run();
    }

    /** Opens the server again after the reset: the whitelist goes off unless it was on before the lock. */
    public void unlock() {
        if (!locked()) return;
        boolean wasOn = "1".equals(plugin.kv(LOCK_WL));
        plugin.kv(LOCK, "");
        plugin.kv(LOCK_WL, "");
        plugin.kv(LOCK_MODE, "");
        if (!wasOn) Bukkit.setWhitelist(false);
        plugin.getLogger().info("Map reset done: server open again" + (wasOn ? " (the whitelist was on before, kept on)" : ""));
    }

    /**
     * Start-up: the server was closed for a reset that restarts it (template world). The world was restored after the
     * lock: open again; else the whitelist stays on (told in the console).
     */
    public void afterStart() {
        if (!locked()) return;
        long lockAt;
        try {
            lockAt = Long.parseLong(plugin.kv(LOCK).trim());
        } catch (NumberFormatException ex) {
            lockAt = 0;
        }
        // only the template path is finished by a restart; a GenMap reset cut by a crash stays closed
        if ("template".equals(plugin.kv(LOCK_MODE)) && lastRestore(plugin.getDataFolder()) >= lockAt) {
            unlock();
        } else {
            plugin.getLogger().severe("The server was closed for a map reset that did not finish: the whitelist stays on."
                    + " Check the map, then /whitelist off");
        }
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
                if (!regenerator.lastOk()) {
                    // the map data is wiped but the world was not made new: closed until staff look at it
                    plugin.getLogger().severe("GenMap could not make the new map"
                            + (locked() ? ": the server stays closed (whitelist on). Fix it, /genmap generate, then /whitelist off" : ""));
                    return;
                }
                // owner 01/12/2026: the server opens again weekly-reset.open-delay-seconds (60) after the last chunk
                int delay = Math.max(0, plugin.cfg().integer("weekly-reset.open-delay-seconds", 60));
                plugin.getLogger().info("Weekly reset: the map of week " + week + " is ready, server opens in " + delay + "s");
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!resetting) unlock();
                }, delay * 20L + 1);
            });
        } catch (RuntimeException ex) {
            // the map data is already wiped: the server stays closed (whitelist) until staff look at it
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "GenMap failed, the map stays as it is"
                    + (locked() ? "; the server stays closed (whitelist on) until it is fixed" : ""), ex);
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
        if (!season) {
            // owner 01/12/2026: nothing is wiped when the new map cannot be made (GenMap not ready, no template)
            String why = mapNotReady();
            if (why != null) {
                plugin.getLogger().severe("Map reset skipped, nothing was wiped: " + why);
                staff("reset-not-ready-skip", why);
                unlock();
                return;
            }
            // the lock of the last minute did not run (server started in the last minute, late catch-up): now
            if (plugin.cfg().integer("weekly-reset.lock-seconds", 60) > 0) lock(false);
        }
        resetting = true;
        if (!season && plugin.cfg().bool("weekly-reset.sell-piles", false)) sellPiles();
        boolean keepGens = !season && plugin.cfg().bool("weekly-reset.keep-generators", false);
        boolean mailGens = !season && !keepGens && plugin.cfg().bool("weekly-reset.mail-generators", true);
        int stored = 0;
        java.util.Map<java.util.UUID, java.util.List<org.bukkit.inventory.ItemStack>> mail = new java.util.HashMap<>();
        for (Generators.Placed g : java.util.List.copyOf(plugin.gens().all())) {
            if (keepGens) {
                plugin.genStorage().add(g.owner(), g.type(), g.durability(), 1);
                // the upgrade is not lost with the map: it comes back as its item, to put on a generator again
                if (g.offline()) plugin.deliveries().give(g.owner(), java.util.List.of(plugin.items().offlineUpgrade(1)));
            } else if (mailGens && g.owner() != null) {
                // owner 01/12/2026: generators nobody picked up in time go to the /mail of who placed them
                com.dex.gencore.config.Types.Generator type = plugin.types().generator(g.type());
                if (type != null) {
                    mail.computeIfAbsent(g.owner(), k -> new java.util.ArrayList<>())
                            .add(plugin.items().generator(type, g.durability(), g.offline()));
                }
            }
            stored++;
        }
        String from = plugin.gui().str("mail.from-reset", "&#FFD166Làm mới map");
        for (var e : mail.entrySet()) {
            for (java.util.List<org.bukkit.inventory.ItemStack> pack : packages(e.getValue())) {
                plugin.deliveries().mail(e.getKey(), from, pack);
            }
        }
        plugin.clearMap(season);
        if (!season) {
            if (plugin.cfg().bool("weekly-reset.clear-shields", true)) plugin.clearShields();
            if (plugin.cfg().bool("weekly-reset.clear-ground-items", true)) {
                org.bukkit.World w = Bukkit.getWorld(plugin.settings().baseWorld());
                if (w != null) {
                    for (org.bukkit.entity.Item i : w.getEntitiesByClass(org.bukkit.entity.Item.class)) {
                        // a floating name riding the item goes with it
                        for (org.bukkit.entity.Entity rider : List.copyOf(i.getPassengers())) {
                            if (rider instanceof org.bukkit.entity.Display) rider.remove();
                        }
                        i.remove();
                    }
                }
            }
        }
        Bukkit.getPluginManager().callEvent(new com.dex.gencore.api.event.MapResetEvent(season, plugin.settings().baseWorld()));
        plugin.getLogger().info((season ? "Season" : "Weekly") + " reset: " + stored + " generator(s) "
                + (keepGens ? "moved to storage" : mailGens ? "sent to their owners' /mail" : "removed"));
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
        if (locked()) plugin.kv(LOCK_MODE, "template");
        String kick = Text.legacy(plugin.more().resetKickMessage());
        for (Player p : Bukkit.getOnlinePlayers()) p.kickPlayer(kick);
        Bukkit.getScheduler().runTaskLater(plugin, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                plugin.more().resetRestartCommand()), 40L);
    }

    /**
     * Same items stacked, then packages of at most 27 stacks: a package is only taken from /mail when it all fits in
     * the inventory, so it must never be bigger than an inventory.
     */
    static java.util.List<java.util.List<org.bukkit.inventory.ItemStack>> packages(java.util.List<org.bukkit.inventory.ItemStack> items) {
        java.util.List<org.bukkit.inventory.ItemStack> stacks = new java.util.ArrayList<>();
        for (org.bukkit.inventory.ItemStack it : items) {
            int left = it.getAmount();
            for (org.bukkit.inventory.ItemStack s : stacks) {
                if (left <= 0) break;
                if (!s.isSimilar(it) || s.getAmount() >= s.getMaxStackSize()) continue;
                int add = Math.min(left, s.getMaxStackSize() - s.getAmount());
                s.setAmount(s.getAmount() + add);
                left -= add;
            }
            while (left > 0) {
                org.bukkit.inventory.ItemStack c = it.clone();
                int n = Math.min(left, Math.max(1, c.getMaxStackSize()));
                c.setAmount(n);
                stacks.add(c);
                left -= n;
            }
        }
        java.util.List<java.util.List<org.bukkit.inventory.ItemStack>> out = new java.util.ArrayList<>();
        for (int i = 0; i < stacks.size(); i += 27) out.add(new java.util.ArrayList<>(stacks.subList(i, Math.min(stacks.size(), i + 27))));
        return out;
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
