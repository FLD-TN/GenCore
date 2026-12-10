package com.dex.gencore.menu;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * The groups of the main menu ({@code menu.yml}) and the tabs they hold. Built-in tab ids: {@code my-gens},
 * {@code repair}, {@code clan}, {@code shop:<category>}, {@code cmd:<id>} (a command of another plugin).
 * Other plugins add tabs at run time ({@link #register}).
 */
public final class MenuRegistry {

    /** {@code hidden}: not in the menu (switch button), opened only by command (/gens). */
    public record Group(String id, String name, List<MenuTab> tabs, boolean hidden) {
        public Group(String id, String name, List<MenuTab> tabs) {
            this(id, name, tabs, false);
        }
    }

    /** Team order of menu.yml 0.3.0 (team-shop was merged into team-manage, team-cosmetics is new). */
    private static final List<String> OLD_TEAM_ORDER = List.of("team-members", "team-shop", "team-manage",
            "team-logs", "team-top", "team-payouts");
    private static final List<String> TEAM_ORDER_065 = List.of("team-members", "team-manage", "team-logs",
            "team-cosmetics", "team-top", "team-payouts");
    /** Team Cosmetics removed (B69). */
    private static final List<String> TEAM_ORDER = List.of("team-members", "team-manage", "team-logs",
            "team-top", "team-payouts");

    /** Loadout of menu.yml 0.3.0; Pika: Kits, Classes, Playtime Rewards, (Mail - removed), Player Vaults. */
    private static final List<String> OLD_LOADOUT = List.of("kits", "playtime", "mail", "vaults", "gen-storage",
            "my-gens");
    private static final List<String> LOADOUT_030 = List.of("kits", "classes", "playtime", "vaults", "my-gens",
            "gen-storage");
    private static final List<String> LOADOUT_040 = List.of("kits", "classes", "playtime", "vaults");
    /** Playtime Rewards moved to Progression, pets out of the menu (owner, 19/11/2026). */
    private static final List<String> LOADOUT = List.of("kits", "classes", "vaults");
    /** Tabs that must stay reachable by command even when no group of menu.yml lists them. */
    private static final List<String> COMMAND_TABS = List.of("my-gens", "gen-storage");

    /** Pika Progression: Levels, Killstreak, Daily Kill Challenge, Flips, Bounties, Profile. */
    private static final List<String> OLD_PROGRESSION = List.of("level", "killstreak", "flips", "daily-kill", "bounty",
            "profile");
    private static final List<String> PROGRESSION_040 = List.of("level", "killstreak", "daily-kill", "flips", "bounty",
            "profile");
    /** Killstreak removed (kill rewards get farmed with alts), Playtime Rewards in its place (owner, 19/11/2026). */
    private static final List<String> PROGRESSION = List.of("level", "playtime", "daily-kill", "flips", "bounty",
            "profile");

    private static final List<String> OLD_GOLDSHOP = List.of("xushop:ranks", "xushop:classes", "xushop:items");
    /** Pika Goldshop: Ranks, Classes, Cosmetics (+ our items). */
    private static final List<String> GOLDSHOP_064 = List.of("xushop:ranks", "xushop:classes", "cosmetic-shop",
            "xushop:items");
    private static final List<String> GOLDSHOP = List.of("xushop:ranks", "cosmetic-shop", "xushop:passes",
            "xushop:classes", "xushop:items");

    private final GenCorePlugin plugin;
    /** tab id -> factory (tabs are rebuilt on reload). */
    private final Map<String, Function<GenCorePlugin, MenuTab>> builtins = new LinkedHashMap<>();
    /** group id -> tabs added by other plugins, in registration order. */
    private final Map<String, List<MenuTab>> external = new LinkedHashMap<>();
    private final Map<UUID, String> lastGroup = new HashMap<>();
    private List<Group> groups = List.of();

    public MenuRegistry(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    public void builtin(String id, Function<GenCorePlugin, MenuTab> factory) {
        builtins.put(id, factory);
    }

    /** Old group ids (0.2.0) keep working for the plugins' configs: progress, clan, xushop, base, other. */
    public String alias(String groupId) {
        String a = plugin.menuCfg().str("aliases." + groupId, "");
        if (!a.isBlank()) return a;
        return switch (groupId) {
            case "progress" -> "progression";
            case "clan" -> "team";
            case "xushop" -> "goldshop";
            case "base" -> "shop";
            case "other" -> "loadout";
            default -> groupId;
        };
    }

    /** Adds a tab to a group (created when missing, after the groups of menu.yml). */
    public void register(String groupId, MenuTab tab) {
        groupId = alias(groupId);
        external.computeIfAbsent(groupId, k -> new ArrayList<>()).removeIf(t -> t.id().equals(tab.id()));
        external.get(groupId).add(tab);
        rebuild();
    }

    public void unregister(String tabId) {
        for (List<MenuTab> l : external.values()) l.removeIf(t -> t.id().equals(tabId));
        rebuild();
    }

    private MenuTab externalTab(String id) {
        for (List<MenuTab> l : external.values()) for (MenuTab t : l) if (t.id().equals(id)) return t;
        return null;
    }

    /** Ids of tabs that come from other plugins (no warning when they are not installed). */
    private static java.util.Set<String> pluginTabIds() {
        return java.util.Set.of("kits", "classes", "enchant", "repair", "soul-shop", "playtime", "vaults",
                "cosmetic-shop", "pets");
    }

    /** Reads menu.yml again. */
    public void rebuild() {
        Cfg cfg = plugin.menuCfg();
        MenuFrame.loadFrame(cfg, plugin.getLogger());
        List<Group> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        // ids menu.yml lists in some group's "tabs" (a tab of another plugin goes there, not to its own group)
        java.util.Set<String> listedAnywhere = new java.util.HashSet<>();
        for (String gid : cfg.keys("groups")) {
            Cfg g = cfg.section("groups." + gid);
            if (g != null) listedAnywhere.addAll(g.list("tabs"));
        }
        for (String gid : cfg.keys("groups")) {
            Cfg g = cfg.section("groups." + gid);
            if (g == null) continue;
            List<MenuTab> tabs = new ArrayList<>();
            List<String> order = g.list("order");
            if (gid.equals("team") && (order.equals(OLD_TEAM_ORDER) || order.equals(TEAM_ORDER_065))) order = TEAM_ORDER;
            if (gid.equals("progression") && (order.equals(OLD_PROGRESSION) || order.equals(PROGRESSION_040))) {
                order = PROGRESSION;
            }
            List<String> tabIds = g.list("tabs");
            if (gid.equals("goldshop") && (tabIds.equals(OLD_GOLDSHOP) || tabIds.equals(GOLDSHOP_064))) tabIds = GOLDSHOP;
            if (gid.equals("loadout") && (tabIds.equals(OLD_LOADOUT) || tabIds.equals(LOADOUT_030)
                    || tabIds.equals(LOADOUT_040))) {
                tabIds = LOADOUT;
            }
            java.util.Set<String> placed = new java.util.HashSet<>();
            for (String tid : tabIds) {
                // a tab another plugin registered under that id (GenKits "kits", GenPlayTime "playtime") takes
                // this place, before GenCore's own tab of that id
                MenuTab t = externalTab(tid);
                if (t == null) t = make(tid);
                if (t != null) {
                    tabs.add(t);
                    placed.add(t.id());
                } else if (!pluginTabIds().contains(tid) && !tid.startsWith("shop:") && !tid.startsWith("xushop:")) {
                    plugin.getLogger().warning("[menu.yml] group " + gid + ": unknown tab '" + tid + "'");
                }
            }
            // tabs of other plugins: here unless menu.yml lists them in another group
            for (MenuTab t : external.getOrDefault(gid, List.of())) {
                if (!placed.contains(t.id()) && !listedAnywhere.contains(t.id())) tabs.add(t);
            }
            tabs.removeIf(t -> hidden(t.id()));
            if (!order.isEmpty()) {
                // "order": tab ids (built-in or of other plugins) in the wanted order, the others after them
                List<MenuTab> sorted = new ArrayList<>();
                for (String id : order) {
                    for (MenuTab t : tabs) if (t.id().equals(id) && !sorted.contains(t)) sorted.add(t);
                }
                for (MenuTab t : tabs) if (!sorted.contains(t)) sorted.add(t);
                tabs = sorted;
            }
            if (tabs.size() > MenuFrame.TAB_SLOTS.length) {
                plugin.getLogger().warning("[menu.yml] group " + gid + " has more than 6 tabs, the rest are hidden");
                tabs = new ArrayList<>(tabs.subList(0, MenuFrame.TAB_SLOTS.length));
            }
            if (!tabs.isEmpty()) out.add(new Group(gid, g.str("name", gid), List.copyOf(tabs), g.bool("hidden", false)));
            seen.add(gid);
        }
        for (Map.Entry<String, List<MenuTab>> e : external.entrySet()) {
            if (seen.contains(e.getKey()) || e.getValue().isEmpty()) continue;
            // a group only other code adds tabs to (Item Library): its name from menu.yml (bundled) when there
            out.add(new Group(e.getKey(), cfg.str("groups." + e.getKey() + ".name", e.getKey()),
                    List.copyOf(e.getValue())));
        }
        placeAfter(cfg, out);
        // keep-generators (old reset): My Generators + Generator Storage in their own group of the switcher
        // (no command opens a hidden group any more: the old /gens group only comes back with keep-generators)
        List<MenuTab> loose = new ArrayList<>();
        boolean keepGens = plugin.cfg().bool("weekly-reset.keep-generators", false);
        for (String id : keepGens ? COMMAND_TABS : List.<String>of()) {
            boolean shown = false;
            for (Group g : out) for (MenuTab t : g.tabs()) if (t.id().equals(id)) shown = true;
            if (shown || hidden(id)) continue;
            MenuTab t = make(id);
            if (t != null) loose.add(t);
        }
        if (!loose.isEmpty()) {
            out.add(new Group("generators", cfg.str("generators-group-name", "Generators Của Tôi"), List.copyOf(loose), false));
        }
        groups = List.copyOf(out);
    }

    /**
     * {@code group-after} of menu.yml ({@code <group>: <group it follows>}): a group a server file does not list
     * (added by another plugin, e.g. GenEffects "effects" after "cosmetics", 10/12/2026) goes right after the named
     * one instead of the end of the switcher. Nothing moves when either group is missing.
     */
    private static void placeAfter(Cfg cfg, List<Group> out) {
        for (String gid : cfg.keys("group-after")) {
            String after = cfg.str("group-after." + gid, "");
            int from = -1;
            for (int i = 0; i < out.size(); i++) if (out.get(i).id().equals(gid)) from = i;
            if (from < 0 || after.isBlank()) continue;
            Group g = out.remove(from);
            int to = -1;
            for (int i = 0; i < out.size(); i++) if (out.get(i).id().equals(after)) to = i;
            out.add(to < 0 ? Math.min(from, out.size()) : to + 1, g);
        }
    }

    /** Groups shown in the menu (switch button). */
    private List<Group> visible() {
        List<Group> v = new ArrayList<>();
        for (Group g : groups) if (!g.hidden()) v.add(g);
        return v;
    }

    private MenuTab make(String id) {
        if (id.startsWith("cmd:")) {
            Cfg c = plugin.menuCfg().section("command-tabs." + id.substring(4));
            return c == null ? null : new CommandTab(id, c);
        }
        Function<GenCorePlugin, MenuTab> f = builtins.get(id);
        return f == null ? null : f.apply(plugin);
    }

    /**
     * {@code hidden-tabs} of menu.yml: tabs (of other plugins too) nobody wants. Kho máy only exists while the weekly
     * reset puts placed generators in it ({@code weekly-reset.keep-generators}).
     */
    private boolean hidden(String tabId) {
        if (tabId.equals("gen-storage") && !plugin.cfg().bool("weekly-reset.keep-generators", false)) return true;
        return plugin.menuCfg().list("hidden-tabs").contains(tabId);
    }

    public List<Group> groups() {
        return groups;
    }

    public void remember(Player p, String group) {
        lastGroup.put(p.getUniqueId(), group);
    }

    public void forget(Player p) {
        lastGroup.remove(p.getUniqueId());
    }

    /** Opens the menu on the group used last time. */
    public void open(Player p) {
        List<Group> v = visible();
        if (v.isEmpty()) return;
        String last = lastGroup.get(p.getUniqueId());
        int g = 0;
        for (int i = 0; i < v.size(); i++) if (v.get(i).id().equals(last)) g = i;
        new MenuFrame(plugin, p, v, g, 0).open();
    }

    /** Opens the menu on a tab ({@code /gens}, {@code /genshop}); false when no group has it. */
    public boolean openTab(Player p, String tabId) {
        for (int g = 0; g < groups.size(); g++) {
            List<MenuTab> tabs = groups.get(g).tabs();
            for (int t = 0; t < tabs.size(); t++) {
                if (tabs.get(t).id().equals(tabId)) {
                    Group found = groups.get(g);
                    if (found.hidden()) {
                        new MenuFrame(plugin, p, List.of(found), 0, t).open();
                        return true;
                    }
                    List<Group> v = visible();
                    remember(p, found.id());
                    new MenuFrame(plugin, p, v, v.indexOf(found), t).open();
                    return true;
                }
            }
        }
        return false;
    }

    /** Opens the first tab of a group. */
    public boolean openGroup(Player p, String groupId) {
        List<Group> v = visible();
        for (int g = 0; g < v.size(); g++) {
            if (v.get(g).id().equals(groupId)) {
                remember(p, groupId);
                new MenuFrame(plugin, p, v, g, 0).open();
                return true;
            }
        }
        return false;
    }
}
