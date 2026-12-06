package com.dex.gencore;

import com.dex.gencore.clan.ClanBridge;
import com.dex.gencore.clan.SoloBridge;
import com.dex.gencore.command.AdminCommand;
import com.dex.gencore.command.PlayerCommands;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.config.Messages;
import com.dex.gencore.config.Settings;
import com.dex.gencore.config.Types;
import com.dex.gencore.gen.GenService;
import com.dex.gencore.gen.Piles;
import com.dex.gencore.gui.Gui;
import com.dex.gencore.gui.GuiListener;
import com.dex.gencore.hook.Money;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.listener.BuildListener;
import com.dex.gencore.listener.DropListener;
import com.dex.gencore.listener.PlayerListener;
import com.dex.gencore.listener.WorldRulesListener;
import com.dex.gencore.menu.ClanTab;
import com.dex.gencore.menu.MenuRegistry;
import com.dex.gencore.menu.MyGensTab;
import com.dex.gencore.menu.RepairTab;
import com.dex.gencore.season.WeekClock;
import com.dex.gencore.storage.Database;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Sounds;
import com.dex.gencore.world.Beacons;
import com.dex.gencore.world.CubeService;
import com.dex.gencore.world.Cubes;
import com.dex.gencore.world.Generators;
import com.dex.gencore.world.Protections;
import com.dex.gencore.world.Rules;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/** GenPvP core: cubes and cores, generators, pickaxes, protection blocks, beacons, shop and the main menu. */
public final class GenCorePlugin extends JavaPlugin {

    private static volatile GenCorePlugin instance;

    private volatile Settings settings;
    private volatile com.dex.gencore.config.MapArea map;
    private com.dex.gencore.season.RestoreSpawn restoreSpawn;
    private volatile Types types;
    private volatile Messages messages;
    private volatile Cfg gui;
    private volatile Cfg menuCfg;
    private volatile Cfg soulsCfg;
    private volatile Cfg playtimeCfg;
    private volatile Cfg loadoutCfg;
    private final com.dex.gencore.menu.MenuCommands menuCommands = new com.dex.gencore.menu.MenuCommands(this);
    /** config.yml as read last (for settings without a typed field). */
    private volatile Cfg rawConfig;
    private volatile WeekClock week;
    private volatile com.dex.gencore.season.Season season;
    private volatile com.dex.gencore.config.MoreSettings more;
    private final GenItems items = new GenItems(this);
    private final Sounds sounds = new Sounds();

    private Database db;
    private Money money = Money.NONE;
    private ClanBridge clans = new SoloBridge();
    private Cubes cubes;
    private Generators gens;
    private Protections protections;
    private Beacons beacons;
    private Piles piles;
    private com.dex.gencore.world.PlayerData playerData;
    private com.dex.gencore.world.GenStorage genStorage;
    private com.dex.gencore.world.Shields shields;
    private com.dex.gencore.world.Turrets turrets;
    private com.dex.gencore.defense.TurretService turretService;
    private com.dex.gencore.defense.BombService bombs;
    private com.dex.gencore.defense.RaidGate raidGate;
    private com.dex.gencore.combat.CombatItems combatItems;
    private com.dex.gencore.gen.OfflineIncome offline;
    private com.dex.gencore.season.ResetService resetService;
    private final java.util.Map<String, String> kv = new java.util.HashMap<>();
    private com.dex.gencore.profile.Stats stats;
    private com.dex.gencore.profile.Profiles profiles;
    private final com.dex.gencore.profile.Xu xu = new com.dex.gencore.profile.Xu(this);
    private com.dex.gencore.feature.Souls souls;
    private com.dex.gencore.feature.Playtime playtime;
    private com.dex.gencore.feature.Deliveries deliveries;
    private com.dex.gencore.feature.PlayerVaults vaults;
    private com.dex.gencore.feature.ClickBlocks clickBlocks;
    private com.dex.gencore.feature.OfflineRaidLog offlineRaids;
    private com.dex.gencore.feature.Selling selling;
    private com.dex.gencore.feature.PlacedTotems placedTotems;
    private com.dex.gencore.feature.ItemStyle itemStyle;
    private final com.dex.gencore.feature.Consumables consumables = new com.dex.gencore.feature.Consumables(this);
    private Rules rules;
    private GenService genService;
    private CubeService cubeService;
    private MenuRegistry menus;
    private PlayerListener playerListener;
    private Object papi;
    private final List<BukkitTask> tasks = new ArrayList<>();

    public static GenCorePlugin instance() {
        return instance;
    }

    /**
     * World folder entries kept on a restore: {@code weekly-reset.keep} plus the player data folders, which are
     * always kept (the base world can be the main world, where Minecraft stores inventories and play time).
     */
    private static java.util.List<String> resetKeep(Cfg config) {
        java.util.List<String> keep = new java.util.ArrayList<>(com.dex.gencore.season.ResetService.DEFAULT_KEEP);
        for (String k : config.list("weekly-reset.keep")) if (!keep.contains(k)) keep.add(k);
        return keep;
    }

    /** Before worlds load: a weekly / season reset left a flag, the base world is replaced by its template. */
    @Override
    public void onLoad() {
        // files of the old flat layout go to their sub folders first
        com.dex.gencore.config.ConfigLayout.migrate(getDataFolder(), getLogger());
        try {
            Cfg config = Cfg.load(this, "config.yml");
            com.dex.gencore.season.ResetService.restoreIfFlagged(getDataFolder(), getServer().getWorldContainer(),
                    config.str("weekly-reset.template", "template"),
                    config.bool("weekly-reset.clear-essentials-homes", true), resetKeep(config), getLogger());
        } catch (Throwable t) {
            getLogger().log(Level.SEVERE, "World restore failed", t);
        }
    }

    @Override
    public void onEnable() {
        instance = this;
        if (!loadConfigs()) {
            getLogger().severe("Configuration error, GenCore is disabled");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        db = Database.open(new File(getDataFolder(), com.dex.gencore.config.ConfigLayout.DATABASE), getLogger());
        if (db == null) {
            getLogger().severe("The database is unavailable, GenCore is disabled");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        cubes = new Cubes(db);
        gens = new Generators(db);
        protections = new Protections(db);
        beacons = new Beacons(db);
        piles = new Piles(db);
        playerData = new com.dex.gencore.world.PlayerData(db);
        genStorage = new com.dex.gencore.world.GenStorage(db);
        shields = new com.dex.gencore.world.Shields(db, System::currentTimeMillis);
        turrets = new com.dex.gencore.world.Turrets(db);
        bombs = new com.dex.gencore.defense.BombService(this);
        stats = new com.dex.gencore.profile.Stats(db);
        profiles = new com.dex.gencore.profile.Profiles(db);
        deliveries = new com.dex.gencore.feature.Deliveries(this);
        try {
            stats.load(db.loadStats());
            profiles.load(db.loadProfiles());
            deliveries.load(db.loadMail());
            cubes.load(db.loadCubes());
            gens.load(db.loadGenerators());
            gens.loadOffline(db.loadOfflineGens());
            protections.load(db.loadProtection());
            beacons.load(db.loadBeacons());
            piles.load(db.loadPiles());
            playerData.load(db.loadPlayerData());
            genStorage.load(db.loadStorage());
            shields.load(db.loadShields());
            turrets.load(db.loadTurrets());
            bombs.loadMines(db.loadMines());
            Map<String, String> loadedKv = db.loadKv();
            for (Map.Entry<String, String> e : loadedKv.entrySet()) {
                if (!e.getValue().isEmpty()) kv.put(e.getKey(), e.getValue());
            }
            try {
                week.override(Integer.parseInt(loadedKv.getOrDefault("week-override", "0")));
                String ph = loadedKv.getOrDefault("phase-override", "");
                try {
                    com.dex.gencore.season.Season.force(ph.isBlank() ? null
                            : com.dex.gencore.season.Season.Phase.valueOf(ph));
                } catch (IllegalArgumentException ignored) {
                    com.dex.gencore.season.Season.force(null);
                }
            } catch (NumberFormatException ignored) {
                // automatic week
            }
        } catch (SQLException ex) {
            getLogger().log(Level.SEVERE, "Could not load the data, GenCore is disabled", ex);
            db.close();
            db = null;
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getLogger().info("Loaded " + cubes.all().size() + " cube(s), " + gens.all().size() + " generator(s)");
        checkGrid();

        hookMoney();
        rules = new Rules(this::settings, this::map, this::clans, cubes);
        genService = new GenService(this);
        cubeService = new CubeService(this);
        raidGate = new com.dex.gencore.defense.RaidGate(this);
        turretService = new com.dex.gencore.defense.TurretService(this);
        combatItems = new com.dex.gencore.combat.CombatItems(this);
        genService.addBoost(combatItems::moneyMultiplier);
        offline = new com.dex.gencore.gen.OfflineIncome(this);
        resetService = new com.dex.gencore.season.ResetService(this);
        hookClans();

        menus = new MenuRegistry(this);
        menus.builtin("my-gens", MyGensTab::new);
        menus.builtin("repair", RepairTab::new);
        menus.builtin("clan", ClanTab::new);
        menus.builtin("gen-storage", com.dex.gencore.menu.StorageTab::new);
        souls = new com.dex.gencore.feature.Souls(this);
        playtime = new com.dex.gencore.feature.Playtime(this);
        vaults = new com.dex.gencore.feature.PlayerVaults(this);
        itemStyle = new com.dex.gencore.feature.ItemStyle(this);
        menus.builtin("playtime", p -> playtime.tab());
        // owner 02/12/2026: player vaults off = no Kho đồ tab and /pv left to AxVaults
        if (vaults.enabled()) menus.builtin("vaults", p -> vaults.tab());
        menus.rebuild();

        playerListener = new PlayerListener(this);
        var pm = getServer().getPluginManager();
        pm.registerEvents(new GuiListener(), this);
        pm.registerEvents(new BuildListener(this), this);
        pm.registerEvents(new DropListener(this), this);
        pm.registerEvents(playerListener, this);
        pm.registerEvents(new WorldRulesListener(this), this);
        pm.registerEvents(new com.dex.gencore.listener.BombListener(this), this);
        pm.registerEvents(new com.dex.gencore.listener.TurretListener(this), this);
        pm.registerEvents(combatItems, this);
        pm.registerEvents(offline, this);
        pm.registerEvents(souls, this);
        pm.registerEvents(deliveries, this);
        pm.registerEvents(new com.dex.gencore.listener.DamageBonusListener(this), this);
        pm.registerEvents(vaults, this);
        clickBlocks = new com.dex.gencore.feature.ClickBlocks(this);
        offlineRaids = new com.dex.gencore.feature.OfflineRaidLog(this);
        pm.registerEvents(offlineRaids, this);
        pm.registerEvents(clickBlocks, this);
        pm.registerEvents(new com.dex.gencore.listener.VanillaBlock(this), this);
        pm.registerEvents(itemStyle, this);
        pm.registerEvents(new com.dex.gencore.feature.StatsListener(this), this);
        pm.registerEvents(new com.dex.gencore.feature.ItemNames(this), this);
        pm.registerEvents(new com.dex.gencore.listener.ContainerReach(this), this);
        pm.registerEvents(new com.dex.gencore.listener.MapGuard(this), this);
        pm.registerEvents(menuCommands, this);
        restoreSpawn = new com.dex.gencore.season.RestoreSpawn(this,
                com.dex.gencore.season.ResetService.lastRestore(getDataFolder()));
        pm.registerEvents(restoreSpawn, this);
        // Pika item browser (/items): its own group in the menu switcher
        menus.register(cfg().str("library.group", "library"), new com.dex.gencore.menu.LibraryTab(this));

        PlayerCommands player = new PlayerCommands(this);
        for (String c : List.of("menu", "genshop", "offline", "items")) command(c, player);
        command("genadmin", new AdminCommand(this));
        // owner 03/12/2026: /gen sell = the generator in hand back for 20 % of its shop price
        command("gen", new com.dex.gencore.command.GenCommand(this));
        command("settings", com.dex.gencore.gui.SettingsMenu.command(this));
        // owner 01/12/2026: /mail back for now (packages the server keeps: Cứ Điểm apples, generators of a map reset)
        command("mail", com.dex.gencore.feature.MailMenu.command(this));
        // owner 01/12/2026: jar only, no hand edits: GenCore's player commands added to CommandWhitelist once
        getServer().getScheduler().runTaskLater(this, this::allowCommands, 40L);
        if (vaults.enabled()) {
            command("playervault", vaults);
        } else {
            releaseCommand("playervault");
            pm.registerEvents(new org.bukkit.event.Listener() {
                @org.bukkit.event.EventHandler
                public void onLoad(org.bukkit.event.server.ServerLoadEvent e) {
                    giveAliasAway("pv");
                }
            }, this);
        }
        command("pvadmin", vaults.adminCommand());
        placedTotems = new com.dex.gencore.feature.PlacedTotems(this);
        placedTotems.start();
        selling = new com.dex.gencore.feature.Selling(this);
        getServer().getPluginManager().registerEvents(selling, this);
        command("sell", selling);

        startTasks();
        if (pm.isPluginEnabled("PlaceholderAPI")) hookPapi();
        for (Player p : Bukkit.getOnlinePlayers()) playerListener.giveMenuItem(p);
        getLogger().info("GenCore " + getPluginMeta().getVersion() + " enabled (week " + week.week() + ")");
    }

    private void hookMoney() {
        try {
            Money m = com.dex.gencore.hook.VaultMoney.create();
            if (m == null) {
                getLogger().severe("Vault has no economy plugin (EssentialsX...): nothing can be bought or sold");
            } else {
                money = m;
            }
        } catch (Throwable t) {
            getLogger().log(Level.SEVERE, "Could not hook into Vault", t);
        }
    }

    private void hookClans() {
        if (!getServer().getPluginManager().isPluginEnabled("GenClans")) {
            getLogger().warning("GenClans is not installed: every player is a clan of one (test mode)");
            return;
        }
        try {
            ClanBridge bridge = com.dex.gencore.clan.GenClansBridge.create(this, cubeService::disbanded,
                    player -> playerData.set(player, com.dex.gencore.world.PlayerData.CLAN_JOINED,
                            System.currentTimeMillis()));
            com.dex.gencore.clan.GenClansBridge.onLeave(this::memberLeft);
            com.dex.gencore.clan.GenClansBridge.actionGuard((p, ids) -> clanActionBlocked(p, ids[0], ids[1]));
            if (bridge == null) getLogger().warning("GenClans has no ClanService: every player is a clan of one");
            else {
                clans = bridge;
                getLogger().info("Hooked into GenClans");
            }
        } catch (Throwable t) {
            getLogger().log(Level.WARNING, "Could not hook into GenClans", t);
        }
    }

    private void hookPapi() {
        try {
            com.dex.gencore.hook.PapiHook hook = new com.dex.gencore.hook.PapiHook(this);
            if (hook.register()) {
                papi = hook;
                getLogger().info("Registered PlaceholderAPI expansion 'genpvp'");
            }
        } catch (Throwable t) {
            getLogger().log(Level.WARNING, "Could not register the PlaceholderAPI expansion", t);
        }
    }

    private void startTasks() {
        for (BukkitTask t : tasks) t.cancel();
        tasks.clear();
        long interval = settings.dropInterval() * 20L;
        tasks.add(getServer().getScheduler().runTaskTimer(this, genService::produce, interval, interval));
        tasks.add(getServer().getScheduler().runTaskTimer(this, genService::syncEntities, 40L, 40L));
        tasks.add(getServer().getScheduler().runTaskTimer(this, cubeService::syncHolograms, 20L, 100L));
        tasks.add(getServer().getScheduler().runTaskTimer(this, piles::flush, 200L, 200L));
        tasks.add(getServer().getScheduler().runTaskTimer(this, turretService::tick, 5L, 5L));
        tasks.add(getServer().getScheduler().runTaskTimer(this, turretService::syncHolograms, 30L, 100L));
        tasks.add(getServer().getScheduler().runTaskTimer(this, resetService::watch, 20L, 20L));
        // raid shield: warning before it ends, ended, switched off at End of the Week (clan only)
        com.dex.gencore.defense.ShieldWatch shieldWatch = new com.dex.gencore.defense.ShieldWatch(this);
        tasks.add(getServer().getScheduler().runTaskTimer(this, shieldWatch::tick, 40L, 20L));
        eotwBar = new com.dex.gencore.season.EotwBar(this);
        tasks.add(getServer().getScheduler().runTaskTimer(this, eotwBar::tick, 40L, 20L));
        tasks.add(getServer().getScheduler().runTaskTimer(this, playtime::tick, 1200L, 1200L));
        tasks.add(getServer().getScheduler().runTaskTimer(this, vaults::saveAll, 6000L, 6000L));
        tasks.add(getServer().getScheduler().runTaskTimer(this, this::validateBlocks, 1200L, 20L));
        tasks.add(getServer().getScheduler().runTaskTimer(this, () -> db.warnBacklog(), 1200L, 1200L));
        tasks.add(getServer().getScheduler().runTaskTimer(this, stats::flush, 100L, 100L));
    }

    /** Takes one of GenCore's commands (and its aliases) out of the command map, so another plugin can have them. */
    private void releaseCommand(String name) {
        PluginCommand c = getCommand(name);
        if (c == null) return;
        var map = getServer().getCommandMap();
        map.getKnownCommands().values().removeIf(v -> v == c);
        c.unregister(map);
    }

    /**
     * After every plugin is enabled: a label GenCore gave up ({@code pv}) goes to the other plugin that also asked
     * for it (AxVaults: its command was only reachable as {@code axvaults:pv} while GenCore held it).
     */
    private void giveAliasAway(String label) {
        var known = getServer().getCommandMap().getKnownCommands();
        if (known.get(label) instanceof PluginCommand pc && pc.getPlugin() != this) return;
        if (known.get(label) != null && !(known.get(label) instanceof PluginCommand)) return;
        for (var e : known.entrySet()) {
            if (e.getValue() instanceof PluginCommand pc && pc.getPlugin() != this
                    && (pc.getName().equalsIgnoreCase(label) || pc.getAliases().stream().anyMatch(label::equalsIgnoreCase))) {
                known.put(label, pc);
                getLogger().info("/" + label + " -> " + pc.getPlugin().getName() + " (player-vaults.enabled: false)");
                try {
                    getServer().getClass().getMethod("syncCommands").invoke(getServer());
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // players get the new list when they join
                }
                return;
            }
        }
    }

    private void command(String name, TabExecutor executor) {
        PluginCommand c = getCommand(name);
        if (c == null) {
            getLogger().severe("Command /" + name + " missing from plugin.yml");
            return;
        }
        c.setExecutor(executor);
        c.setTabCompleter(executor);
    }

    /** End of the Week boss bar (owner 06/12/2026). */
    private com.dex.gencore.season.EotwBar eotwBar;

    @Override
    public void onDisable() {
        if (eotwBar != null) eotwBar.hide();
        if (placedTotems != null) placedTotems.stop();
        for (BukkitTask t : tasks) t.cancel();
        tasks.clear();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Gui) p.closeInventory();
        }
        if (piles != null) {
            for (Piles.Pile pile : piles.all()) {
                Entity e = pile.entity() == null ? null : Bukkit.getEntity(pile.entity());
                if (e != null) e.remove();
            }
            piles.flush();
        }
        if (vaults != null) vaults.saveAll();
        if (offlineRaids != null) offlineRaids.save();
        if (stats != null) stats.flush();
        if (cubeService != null) cubeService.removeAllHolograms();
        if (turretService != null) turretService.removeAllHolograms();
        if (combatItems != null) combatItems.clearTemporary();
        if (papi != null) {
            try {
                ((com.dex.gencore.hook.PapiHook) papi).stopCache();
                ((com.dex.gencore.hook.PapiHook) papi).unregister();
            } catch (Throwable ignored) {
                // PlaceholderAPI already gone
            }
        }
        if (db != null) {
            db.close();
            db = null;
        }
        instance = null;
    }

    /**
     * data/grid-offset.txt keeps the grid the cubes were claimed on: a different grid with claimed cubes is told in the
     * console (the cubes are now somewhere else of the map).
     */
    private void checkGrid() {
        java.io.File f = new java.io.File(getDataFolder(), "data/grid-offset.txt");
        String now = com.dex.gencore.util.Grid.x() + " " + com.dex.gencore.util.Grid.y() + " "
                + com.dex.gencore.util.Grid.z();
        try {
            if (f.isFile()) {
                String was = java.nio.file.Files.readString(f.toPath()).trim();
                if (!was.equals(now) && !cubes.all().isEmpty()) {
                    getLogger().severe("world.grid-offset is " + now + " but the " + cubes.all().size()
                            + " claimed cube(s) were made on " + was + ": put the old offset back or reset the map");
                    return;
                }
            }
            java.nio.file.Files.createDirectories(f.getParentFile().toPath());
            java.nio.file.Files.writeString(f.toPath(), now);
        } catch (java.io.IOException ex) {
            getLogger().warning("Cannot write data/grid-offset.txt: " + ex.getMessage());
        }
    }

    /** Reads every file; on an error the previous configuration stays. */
    public boolean loadConfigs() {
        try {
            Cfg config = Cfg.load(this, "config.yml");
            Settings newSettings = Settings.from(config, getLogger());
            Types newTypes = Types.load(Cfg.load(this, com.dex.gencore.config.ConfigLayout.GENERATORS),
                    Cfg.load(this, com.dex.gencore.config.ConfigLayout.PICKAXES),
                    Cfg.load(this, com.dex.gencore.config.ConfigLayout.PROTECTION_BLOCKS), getLogger());
            Messages newMessages = new Messages(Cfg.load(this, "messages.yml"));
            Cfg newGui = Cfg.load(this, "gui.yml");
            Cfg newMenu = Cfg.load(this, "menu.yml");
            Cfg newSouls = loadSouls();
            Cfg newPlaytime = Cfg.load(this, com.dex.gencore.config.ConfigLayout.PLAYTIME);
            Cfg newLoadout = Cfg.load(this, com.dex.gencore.config.ConfigLayout.LOADOUT);
            com.dex.gencore.profile.Stats.periods(config.bool("stats.periods", false));
            com.dex.gencore.profile.Stats.cacheSeconds(config.integer("stats.top-cache-seconds", 30));
            Cfg season = Cfg.load(this, com.dex.gencore.config.ConfigLayout.SEASON);
            WeekClock newWeek = WeekClock.from(season, System::currentTimeMillis, getLogger());
            if (week != null) newWeek.override(week.override());
            Cfg itemsCfg = Cfg.load(this, com.dex.gencore.config.ConfigLayout.ITEMS);
            com.dex.gencore.config.Extras newExtras = com.dex.gencore.config.Extras.load(
                    Cfg.load(this, com.dex.gencore.config.ConfigLayout.TURRETS),
                    Cfg.load(this, com.dex.gencore.config.ConfigLayout.BOMBS),
                    Cfg.load(this, com.dex.gencore.config.ConfigLayout.TOTEMS),
                    Cfg.load(this, com.dex.gencore.config.ConfigLayout.TACTICAL), config,
                    getLogger());
            com.dex.gencore.config.MoreSettings newMore = com.dex.gencore.config.MoreSettings.from(config);
            com.dex.gencore.config.MapArea newMap = com.dex.gencore.config.MapArea.from(config, newSettings.baseWorld());
            // a new grid while cubes are claimed would move every cube: kept until the next start
            if (map != null && cubes != null && !cubes.all().isEmpty() && !newMap.sameGrid(map)) {
                getLogger().warning("world.grid-offset changed while cubes are claimed: the old grid stays until"
                        + " the server restarts (do it on the weekly reset)");
                newMap = newMap.withGrid(map);
            }
            com.dex.gencore.season.Season newSeason = com.dex.gencore.season.Season.from(season, newWeek);
            settings = newSettings;
            map = newMap;
            com.dex.gencore.util.Grid.set(newMap.gridX(), newMap.gridY(), newMap.gridZ());
            types = newTypes;
            messages = newMessages;
            gui = newGui;
            menuCfg = newMenu;
            soulsCfg = newSouls;
            playtimeCfg = newPlaytime;
            loadoutCfg = newLoadout;
            rawConfig = config;
            week = newWeek;
            items.configure(itemsCfg, newTypes, newSettings, newExtras);
            more = newMore;
            this.season = newSeason;
            sounds.configure(config);
            Numbers.shortFrom(newSettings.shortNumbersFrom());
            if (types.generators().isEmpty()) getLogger().warning("generators.yml has no generator");
            return true;
        } catch (RuntimeException ex) {
            getLogger().log(Level.SEVERE, "Configuration error", ex);
            return false;
        }
    }

    public boolean reload() {
        int oldInterval = settings.dropInterval();
        boolean ok = loadConfigs();
        if (ok) {
            menus.rebuild();
            menuCommands.register();
            com.dex.gencore.listener.MapGuard.applyBorder(this);
            if (settings.dropInterval() != oldInterval) startTasks();
        }
        return ok;
    }

    // ------------------------------------------------------------------ rules needing the player

    /** Highest {@code gencore.gens.limit.<n>} the player has, at least {@code generators.default-limit}. */
    public int genLimit(Player p) {
        int limit = settings.defaultGenLimit();
        for (PermissionAttachmentInfo info : p.getEffectivePermissions()) {
            if (!info.getValue()) continue;
            String perm = info.getPermission();
            if (!perm.startsWith("gencore.gens.limit.")) continue;
            try {
                limit = Math.max(limit, Integer.parseInt(perm.substring("gencore.gens.limit.".length())));
            } catch (NumberFormatException ignored) {
                // not a number
            }
        }
        return limit;
    }

    /**
     * Every minute: generators / cores whose block is gone or changed (another plugin cancelled the place after us,
     * WorldEdit, a rollback...) are forgotten, so no "ghost" keeps dropping or can be picked up twice; protection
     * blocks that became air too. Only loaded chunks are looked at.
     */
    /** Positions still to look at in this round of {@link #validateBlocks} (a few hundred per second). */
    private final java.util.ArrayDeque<com.dex.gencore.util.BlockPos> toValidate = new java.util.ArrayDeque<>();
    private int validatedRemoved;

    private void validateBlocks() {
        if (toValidate.isEmpty()) {
            if (validatedRemoved > 0) {
                getLogger().warning("Removed " + validatedRemoved + " registered block(s) whose block was gone");
            }
            validatedRemoved = 0;
            for (var g : gens.all()) toValidate.add(g.pos());
            for (var c : cubes.all()) toValidate.add(c.core());
            for (var pb : protections.all()) toValidate.add(pb.pos());
            return;
        }
        int budget = Math.max(50, cfg().integer("validate.blocks-per-second", 400));
        while (budget-- > 0 && !toValidate.isEmpty()) {
            com.dex.gencore.util.BlockPos pos = toValidate.poll();
            if (!pos.chunkLoaded()) continue;
            var b = pos.block();
            if (b == null) continue;
            var g = gens.at(pos);
            if (g != null) {
                Types.Generator type = types.generator(g.type());
                if (type != null && b.getType() != type.block() && ghost(b)) {
                    gens.remove(pos);
                    validatedRemoved++;
                }
                continue;
            }
            var core = cubes.coreAt(pos);
            if (core != null) {
                if (b.getType() != settings.coreMaterial() && ghost(b)) {
                    cubeService.remove(core, false);
                    validatedRemoved++;
                }
                continue;
            }
            if (protections.at(pos) != null && b.getType().isAir()) {
                protections.remove(pos);
                validatedRemoved++;
            }
        }
    }

    /** Nothing stands there (air, water, grass...): a config change of the block type never removes real ones. */
    private static boolean ghost(org.bukkit.block.Block b) {
        return b.getType().isAir() || b.isLiquid() || !b.getType().isSolid();
    }

    /**
     * A member left their clan (or was kicked, or the clan was disbanded): their generators in its cubes come off
     * the map and go back to them, in PvP too (owner 22/11/2026): into the inventory when online (the rest drops at
     * their feet), on their next join when offline. With weekly-reset.keep-generators they go to Kho máy instead.
     * An Offline Upgrade on a generator comes back as its item.
     */
    public void memberLeft(UUID player, UUID clan) {
        int stored = 0;
        boolean toStorage = cfg().bool("weekly-reset.keep-generators", false);
        List<org.bukkit.inventory.ItemStack> back = new java.util.ArrayList<>();
        for (com.dex.gencore.world.Generators.Placed g : List.copyOf(gens.ownedBy(player))) {
            if (!clan.equals(g.clan())) continue;
            gens.remove(g.pos());
            var b = g.pos().block();
            if (b != null) b.setType(org.bukkit.Material.AIR, false);
            if (toStorage) {
                genStorage.add(player, g.type(), g.durability(), 1);
            } else {
                var type = types.generator(g.type());
                if (type != null) back.add(items.generator(type, g.durability()));
            }
            if (g.offline()) back.add(items.offlineUpgrade(1));
            stored++;
        }
        if (!back.isEmpty()) deliveries.give(player, back);
        Player p = Bukkit.getPlayer(player);
        if (p != null && stored > 0) messages.send(p, toStorage ? "gens-to-storage-left" : "gens-to-inventory-left",
                "count", stored);
    }

    /**
     * Leaving / kicking / disbanding while it would save generators from a raid (owner 01/12/2026): the player (or the
     * kicked member) in combat, or the clan raided within {@code clan-lock.raid-minutes}. True = blocked (told why).
     */
    public boolean clanActionBlocked(Player p, UUID clan, UUID target) {
        if (inCombat(p)) {
            messages.send(p, "clan-action-combat");
            return true;
        }
        Player t = target == null ? null : Bukkit.getPlayer(target);
        if (t != null && inCombat(t)) {
            messages.send(p, "clan-action-target-combat", "player", t.getName());
            return true;
        }
        long left = raidGate.raidedLeft(clan);
        if (left > 0) {
            messages.send(p, "clan-action-raided", "time", com.dex.gencore.season.WeekClock.duration(left));
            return true;
        }
        return false;
    }

    /** "Not while in combat" with the seconds left; true when the player is in combat. */
    public boolean denyInCombat(Player p) {
        var provider = com.dex.gencore.api.GenMenuApi.combatProvider();
        if (provider != null ? !provider.blocksMenus(p) : !inCombat(p)) return false;
        messages.send(p, "combat-blocked", "seconds", provider != null ? provider.secondsLeft(p) : 0);
        sounds.error(p);
        return true;
    }

    public com.dex.gencore.feature.Consumables consumables() {
        return consumables;
    }

    /**
     * In combat: GenCore's own combat tag, or {@code sell.combat-placeholder} (e.g. %deluxecombat_in_combat%)
     * equal to {@code sell.combat-value} when another combat plugin is used.
     */
    public boolean inCombat(Player p) {
        var provider = com.dex.gencore.api.GenMenuApi.combatProvider();
        if (provider != null) return provider.inCombat(p);
        String ph = settings.combatPlaceholder();
        if (ph.isBlank() || papi == null) return false;
        try {
            return com.dex.gencore.hook.PapiHook.apply(p, ph).trim().equalsIgnoreCase(settings.combatValue());
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ accessors

    public com.dex.gencore.config.MoreSettings more() {
        return more;
    }

    public com.dex.gencore.season.Season season() {
        return season;
    }

    public com.dex.gencore.world.PlayerData playerData() {
        return playerData;
    }

    public com.dex.gencore.world.GenStorage genStorage() {
        return genStorage;
    }

    public com.dex.gencore.world.Shields shields() {
        return shields;
    }

    public com.dex.gencore.world.Turrets turrets() {
        return turrets;
    }

    public com.dex.gencore.defense.TurretService turretService() {
        return turretService;
    }

    public com.dex.gencore.defense.BombService bombs() {
        return bombs;
    }

    public com.dex.gencore.defense.RaidGate raidGate() {
        return raidGate;
    }

    public com.dex.gencore.combat.CombatItems combatItems() {
        return combatItems;
    }

    public com.dex.gencore.gen.OfflineIncome offline() {
        return offline;
    }

    public com.dex.gencore.season.ResetService resetService() {
        return resetService;
    }

    public boolean papiEnabled() {
        return papi != null;
    }

    /** Saved key / value; {@code null} removes. */
    public String kv(String key) {
        return kv.get(key);
    }

    public void kv(String key, String value) {
        if (value == null) kv.remove(key);
        else kv.put(key, value);
        if (db != null) db.saveKv(key, value == null ? "" : value);
    }

    /**
     * A new map (weekly reset) or a new season: every world-bound thing is forgotten; the season also loses the
     * generator storage, shields and player data.
     */
    public void clearMap(boolean wholeSeason) {
        for (Piles.Pile pile : piles.all()) {
            Entity e = pile.entity() == null ? null : Bukkit.getEntity(pile.entity());
            if (e != null) {
                // owner 01/12/2026: the floating name riding the pile went on living in the air until a restart
                for (Entity rider : java.util.List.copyOf(e.getPassengers())) rider.remove();
                e.remove();
            }
        }
        removeLoosePileEntities();
        cubeService.removeAllHolograms();
        turretService.removeAllHolograms();
        combatItems.clearTemporary();
        cubes.clear();
        gens.clear();
        protections.clear();
        beacons.clear();
        piles.clear();
        turrets.clear();
        bombs.clearMines();
        if (placedTotems != null) placedTotems.clear();
        if (offlineRaids != null) offlineRaids.clear();
        if (wholeSeason) {
            genStorage.clear();
            playerData.clear();
            shields.clear();
            kv.clear();
            week.override(0);
            db.wipeSeason();
        } else {
            db.wipeMap();
        }
    }

    /**
     * {@code command-whitelist.add}: player commands GenCore added later (/mail) put into the CommandWhitelist group
     * {@code command-whitelist.group} when missing there, through its own {@code /cw add} (its config keeps the rest).
     */
    private void allowCommands() {
        var cw = getServer().getPluginManager().getPlugin("CommandWhitelist");
        if (cw == null || !cw.isEnabled()) return;
        String group = cfg().str("command-whitelist.group", "default");
        org.bukkit.configuration.file.YamlConfiguration y = org.bukkit.configuration.file.YamlConfiguration
                .loadConfiguration(new java.io.File(cw.getDataFolder(), "config.yml"));
        if (!y.isConfigurationSection("groups." + group)) return;
        java.util.List<String> has = new java.util.ArrayList<>();
        for (String c : y.getStringList("groups." + group + ".commands")) has.add(c.toLowerCase(java.util.Locale.ROOT));
        for (String c : cfg().list("command-whitelist.add")) {
            String cmd = c.trim().toLowerCase(java.util.Locale.ROOT);
            if (cmd.startsWith("/")) cmd = cmd.substring(1);
            if (cmd.isEmpty() || has.contains(cmd)) continue;
            getServer().dispatchCommand(getServer().getConsoleSender(), "commandwhitelist add " + group + " " + cmd);
            getLogger().info("CommandWhitelist: /" + cmd + " allowed for group " + group);
        }
    }

    /**
     * Every drop pile item and pile name still in a loaded chunk of the base world (one whose pile was lost, a name
     * left without its item): removed with the map.
     */
    private void removeLoosePileEntities() {
        org.bukkit.World w = Bukkit.getWorld(settings.baseWorld());
        if (w == null) return;
        org.bukkit.NamespacedKey pileItem = new org.bukkit.NamespacedKey("gencore", "pile");
        org.bukkit.NamespacedKey pileName = new org.bukkit.NamespacedKey("gencore", "pile-name");
        int n = 0;
        for (Entity e : w.getEntities()) {
            var pdc = e.getPersistentDataContainer();
            if (pdc.has(pileName) || (e instanceof org.bukkit.entity.Item && pdc.has(pileItem))) {
                for (Entity rider : java.util.List.copyOf(e.getPassengers())) rider.remove();
                e.remove();
                n++;
            }
        }
        if (n > 0) getLogger().info("Map reset: removed " + n + " loose drop pile item(s) / name(s)");
    }

    /** Map reset (owner 01/12/2026): every running shield and shield cooldown is removed. */
    public void clearShields() {
        shields.clear();
        db.clearShields();
    }

    public com.dex.gencore.season.RestoreSpawn restoreSpawn() {
        return restoreSpawn;
    }

    /** Play area, grid offset, no-build areas, border and portals of the base world. */
    public com.dex.gencore.config.MapArea map() {
        return map;
    }

    public Settings settings() {
        return settings;
    }

    public Types types() {
        return types;
    }

    public GenItems items() {
        return items;
    }

    public Messages messages() {
        return messages;
    }

    public Cfg cfg() {
        return rawConfig;
    }

    public Cfg gui() {
        return gui;
    }

    /** kits.yml */

    /**
     * souls.yml; on the first start after the Soul Shop moved to GenShop, the earn part of the old soulshop.yml of
     * this folder is taken over.
     */
    private Cfg loadSouls() {
        java.io.File f = new java.io.File(getDataFolder(), com.dex.gencore.config.ConfigLayout.SOULS);
        java.io.File old = new java.io.File(getDataFolder(), "soulshop.yml");
        if (!f.exists() && old.isFile()) {
            var y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(old);
            if (y.isConfigurationSection("earn")) {
                var out = new org.bukkit.configuration.file.YamlConfiguration();
                for (String k : y.getConfigurationSection("earn").getKeys(true)) {
                    if (!y.isConfigurationSection("earn." + k)) out.set("earn." + k, y.get("earn." + k));
                }
                try {
                    java.nio.file.Files.createDirectories(f.getParentFile().toPath());
                    out.save(f);
                } catch (java.io.IOException ex) {
                    getLogger().warning("Cannot write souls.yml: " + ex.getMessage());
                }
            }
        }
        return Cfg.load(this, com.dex.gencore.config.ConfigLayout.SOULS);
    }

    public Cfg soulsCfg() {
        return soulsCfg;
    }

    public Cfg playtimeCfg() {
        return playtimeCfg;
    }

    public Cfg loadoutCfg() {
        return loadoutCfg;
    }

    public com.dex.gencore.profile.Stats stats() {
        return stats;
    }

    public com.dex.gencore.profile.Profiles profiles() {
        return profiles;
    }

    public com.dex.gencore.profile.Xu xu() {
        return xu;
    }

    public com.dex.gencore.feature.Souls souls() {
        return souls;
    }

    public com.dex.gencore.feature.Playtime playtime() {
        return playtime;
    }

    /** Items owed to a player (now when online, else on the next join) and the /mail packages. */
    public com.dex.gencore.feature.Deliveries deliveries() {
        return deliveries;
    }

    public com.dex.gencore.feature.OfflineRaidLog offlineRaids() {
        return offlineRaids;
    }

    public com.dex.gencore.feature.ClickBlocks clickBlocks() {
        return clickBlocks;
    }

    public com.dex.gencore.feature.PlayerVaults vaults() {
        return vaults;
    }

    public com.dex.gencore.feature.ItemStyle itemStyle() {
        return itemStyle;
    }


    public Cfg menuCfg() {
        return menuCfg;
    }


    public WeekClock week() {
        return week;
    }

    public Sounds sounds() {
        return sounds;
    }

    public Database db() {
        return db;
    }

    public Money money() {
        return money;
    }

    public ClanBridge clans() {
        return clans;
    }

    public Cubes cubes() {
        return cubes;
    }

    public Generators gens() {
        return gens;
    }

    public Protections protections() {
        return protections;
    }

    public Beacons beacons() {
        return beacons;
    }

    public Piles piles() {
        return piles;
    }

    public Rules rules() {
        return rules;
    }

    public com.dex.gencore.feature.PlacedTotems placedTotems() {
        return placedTotems;
    }

    public com.dex.gencore.feature.Selling selling() {
        return selling;
    }

    public GenService genService() {
        return genService;
    }

    public CubeService cubeService() {
        return cubeService;
    }


    public MenuRegistry menus() {
        return menus;
    }

    public PlayerListener playerListener() {
        return playerListener;
    }
}
