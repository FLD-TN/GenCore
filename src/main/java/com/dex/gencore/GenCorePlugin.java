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
import com.dex.gencore.menu.ClanTab;
import com.dex.gencore.menu.MenuRegistry;
import com.dex.gencore.menu.MyGensTab;
import com.dex.gencore.menu.RepairTab;
import com.dex.gencore.season.WeekClock;
import com.dex.gencore.shop.ShopConfig;
import com.dex.gencore.shop.ShopService;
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
import java.util.logging.Level;

/** GenPvP core: cubes and cores, generators, pickaxes, protection blocks, beacons, shop and the main menu. */
public final class GenCorePlugin extends JavaPlugin {

    private static volatile GenCorePlugin instance;

    private volatile Settings settings;
    private volatile Types types;
    private volatile Messages messages;
    private volatile Cfg gui;
    private volatile Cfg menuCfg;
    private volatile ShopConfig shop;
    private volatile WeekClock week;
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
    private Rules rules;
    private GenService genService;
    private CubeService cubeService;
    private ShopService shopService;
    private MenuRegistry menus;
    private PlayerListener playerListener;
    private Object papi;
    private final List<BukkitTask> tasks = new ArrayList<>();

    public static GenCorePlugin instance() {
        return instance;
    }

    @Override
    public void onEnable() {
        instance = this;
        if (!loadConfigs()) {
            getLogger().severe("Configuration error, GenCore is disabled");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        db = Database.open(new File(getDataFolder(), Database.FILE), getLogger());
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
        try {
            cubes.load(db.loadCubes());
            gens.load(db.loadGenerators());
            protections.load(db.loadProtection());
            beacons.load(db.loadBeacons());
            piles.load(db.loadPiles());
            Map<String, String> kv = db.loadKv();
            try {
                week.override(Integer.parseInt(kv.getOrDefault("week-override", "0")));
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

        hookMoney();
        rules = new Rules(this::settings, this::clans, cubes);
        genService = new GenService(this);
        cubeService = new CubeService(this);
        shopService = new ShopService(this);
        hookClans();

        menus = new MenuRegistry(this);
        menus.builtin("my-gens", MyGensTab::new);
        menus.builtin("repair", RepairTab::new);
        menus.builtin("clan", ClanTab::new);
        menus.rebuild();

        playerListener = new PlayerListener(this);
        var pm = getServer().getPluginManager();
        pm.registerEvents(new GuiListener(), this);
        pm.registerEvents(new BuildListener(this), this);
        pm.registerEvents(new DropListener(this), this);
        pm.registerEvents(playerListener, this);

        PlayerCommands player = new PlayerCommands(this);
        for (String c : List.of("menu", "gens", "genshop", "cube")) command(c, player);
        command("genadmin", new AdminCommand(this));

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
            ClanBridge bridge = com.dex.gencore.clan.GenClansBridge.create(this, cubeService::disbanded);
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

    @Override
    public void onDisable() {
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
        if (cubeService != null) cubeService.removeAllHolograms();
        if (papi != null) {
            try {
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

    /** Reads every file; on an error the previous configuration stays. */
    public boolean loadConfigs() {
        try {
            Cfg config = Cfg.load(this, "config.yml");
            Settings newSettings = Settings.from(config, getLogger());
            Types newTypes = Types.load(Cfg.load(this, "generators.yml"), Cfg.load(this, "pickaxes.yml"),
                    Cfg.load(this, "protection-blocks.yml"), getLogger());
            Messages newMessages = new Messages(Cfg.load(this, "messages.yml"));
            Cfg newGui = Cfg.load(this, "gui.yml");
            Cfg newMenu = Cfg.load(this, "menu.yml");
            ShopConfig newShop = ShopConfig.from(Cfg.load(this, "shop.yml"), getLogger());
            Cfg season = Cfg.load(this, "season.yml");
            WeekClock newWeek = WeekClock.from(season, System::currentTimeMillis, getLogger());
            if (week != null) newWeek.override(week.override());
            Cfg itemsCfg = Cfg.load(this, "items.yml");
            settings = newSettings;
            types = newTypes;
            messages = newMessages;
            gui = newGui;
            menuCfg = newMenu;
            shop = newShop;
            week = newWeek;
            items.configure(itemsCfg, newTypes, newSettings);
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

    /** {@code sell.combat-placeholder} (e.g. %deluxecombat_in_combat%) equals {@code sell.combat-value}. */
    public boolean inCombat(Player p) {
        String ph = settings.combatPlaceholder();
        if (ph.isBlank() || papi == null) return false;
        try {
            return com.dex.gencore.hook.PapiHook.apply(p, ph).trim().equalsIgnoreCase(settings.combatValue());
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ accessors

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

    public Cfg gui() {
        return gui;
    }

    public Cfg menuCfg() {
        return menuCfg;
    }

    public ShopConfig shop() {
        return shop;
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

    public GenService genService() {
        return genService;
    }

    public CubeService cubeService() {
        return cubeService;
    }

    public ShopService shopService() {
        return shopService;
    }

    public MenuRegistry menus() {
        return menus;
    }

    public PlayerListener playerListener() {
        return playerListener;
    }
}
