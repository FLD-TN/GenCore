package com.dex.gencore.api;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.menu.MenuTab;
import org.bukkit.entity.Player;

import java.util.function.ToDoubleFunction;

/**
 * Public entry points of GenCore for other plugins (GenEvents, GenLevel...):
 * <ul>
 *   <li>{@link #registerTab}: add a tab to a group of the main menu ({@code base}, {@code shop}, {@code clan},
 *   {@code other} or a new group id)</li>
 *   <li>{@link #addIncomeBoost}: multiply the money a player gets for generator drops (outposts, money totems)</li>
 * </ul>
 * Call from the main thread after GenCore is enabled.
 */
public final class GenMenuApi {

    private GenMenuApi() {
    }

    private static GenCorePlugin plugin() {
        GenCorePlugin p = GenCorePlugin.instance();
        if (p == null) throw new IllegalStateException("GenCore is not enabled");
        return p;
    }

    private static volatile java.util.function.Function<String, String> rankNames;

    /**
     * GenShop (owner of the /ranks menu): the display name of a rank id (hero, master...) exactly as the rank menu
     * shows it (LuckPerms prefix, small caps, gradient). {@code null} removes.
     */
    public static void setRankNames(java.util.function.Function<String, String> lookup) {
        rankNames = lookup;
    }

    /** Display name of a rank as in the /ranks menu, {@code null} when GenShop does not know it. */
    public static String rankName(String id) {
        var f = rankNames;
        if (f == null || id == null) return null;
        try {
            return f.apply(id.toLowerCase(java.util.Locale.ROOT));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static volatile java.util.function.Function<org.bukkit.Location, String> eventZones;

    /**
     * GenEvents: the event zone (KOTH, Bang Hội Chiến, Cứ Điểm, Phòng Kho Báu; not the warzone itself) at a place,
     * as its display name, else null. {@code null} removes.
     */
    public static void setEventZones(java.util.function.Function<org.bukkit.Location, String> lookup) {
        eventZones = lookup;
    }

    /** Name of the event zone at a place, null when none (or GenEvents is missing). */
    public static String eventZone(org.bukkit.Location at) {
        var f = eventZones;
        if (f == null || at == null) return null;
        try {
            return f.apply(at);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static final java.util.List<java.util.function.Predicate<java.util.UUID>> CHAT_PROMPTS =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    /**
     * A plugin that waits for the player to type something in chat (clan name...) tells it here; GenTutorial keeps
     * its "open the menu" hint off meanwhile. Remove with {@link #removeChatPrompt} on disable.
     */
    public static void addChatPrompt(java.util.function.Predicate<java.util.UUID> waiting) {
        if (waiting != null) CHAT_PROMPTS.add(waiting);
    }

    public static void removeChatPrompt(java.util.function.Predicate<java.util.UUID> waiting) {
        CHAT_PROMPTS.remove(waiting);
    }

    /** Whether some plugin waits for this player's next chat line. */
    public static boolean awaitingChat(java.util.UUID player) {
        for (var w : CHAT_PROMPTS) {
            try {
                if (w.test(player)) return true;
            } catch (RuntimeException ignored) {
                // a broken check never blocks
            }
        }
        return false;
    }

    public static void registerTab(String group, MenuTab tab) {
        plugin().menus().register(group, tab);
    }

    /**
     * Goldshop &gt; Cosmetics: items of a category ({@code tags}, {@code chat-color}, {@code nick-color}, {@code glow},
     * {@code kill-messages}, {@code join-messages}); {@code null} removes it. Layout / names in gui.yml cosmetic-shop.
     */
    /**
     * Item of a Goldshop &gt; Cosmetics category button (the same item as the plugin's own cosmetics menu); its
     * material / head / dye and name are used, the lore stays gui.yml's. {@code null} removes.
     */
    public static void registerShopCategoryIcon(String category,
                                                java.util.function.Function<Player, org.bukkit.inventory.ItemStack> icon) {
        if (icon == null) SHOP_ICONS.remove(category);
        else SHOP_ICONS.put(category, icon);
    }

    public static void registerShopCategory(String category,
                                            java.util.function.Function<Player, java.util.List<ShopEntry>> source) {
        if (source == null) SHOP_SOURCES.remove(category);
        else SHOP_SOURCES.put(category, source);
    }

    private static final java.util.Map<String, java.util.function.Function<Player, java.util.List<ShopEntry>>> SHOP_SOURCES =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, java.util.function.Function<Player, org.bukkit.inventory.ItemStack>> SHOP_ICONS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Goldshop &gt; Cosmetics entries of a category (GenShop reads them), null when no plugin gave it. */
    public static java.util.function.Function<Player, java.util.List<ShopEntry>> shopCategory(String category) {
        return SHOP_SOURCES.get(category);
    }

    public static java.util.function.Function<Player, org.bukkit.inventory.ItemStack> shopCategoryIcon(String category) {
        return SHOP_ICONS.get(category);
    }

    /** {@code discounts.enabled} of config.yml: off = every shop sells at the base price. */
    public static boolean discounts() {
        return plugin().cfg().bool("discounts.enabled", false);
    }

    private static volatile java.util.function.ToDoubleFunction<com.dex.gencore.config.Types.Generator> generatorPrice;

    /** GenShop: a generator's shop price this week (upgrade / repair costs follow it); null = the base price. */
    public static void setGeneratorPrice(java.util.function.ToDoubleFunction<com.dex.gencore.config.Types.Generator> price) {
        generatorPrice = price;
    }

    public static double generatorPrice(com.dex.gencore.config.Types.Generator g) {
        var f = generatorPrice;
        return f == null ? g.price() : f.applyAsDouble(g);
    }

    /** Tab ids menu.yml lists per group ("tabs" then "order"): GenShop builds its shop:/xushop: tabs from them. */
    public static java.util.Map<String, java.util.List<String>> menuTabIds() {
        var cfg = plugin().menuCfg();
        java.util.Map<String, java.util.List<String>> out = new java.util.LinkedHashMap<>();
        for (String gid : cfg.keys("groups")) {
            var g = cfg.section("groups." + gid);
            if (g == null) continue;
            java.util.List<String> ids = new java.util.ArrayList<>(g.list("tabs"));
            for (String o : g.list("order")) if (!ids.contains(o)) ids.add(o);
            out.put(gid, ids);
        }
        return out;
    }

    // ------------------------------------------------------------------ world (GenPets, MyGenMobs)

    /** In the spawn area (no fights, no blocks). */
    public static boolean inSpawn(org.bukkit.Location at) {
        return plugin().rules().inSpawn(com.dex.gencore.util.BlockPos.of(at));
    }

    /** Clan owning the chunk cube at this place, null = nobody. */
    public static java.util.UUID cubeOwner(org.bukkit.Location at) {
        return plugin().cubes().owner(com.dex.gencore.util.BlockPos.of(at));
    }

    /** Core positions of every cube a clan holds, oldest claim first. */
    public static java.util.List<com.dex.gencore.util.BlockPos> clanCores(java.util.UUID clan) {
        java.util.List<com.dex.gencore.world.Cubes.Claim> claims = new java.util.ArrayList<>(plugin().cubes().of(clan));
        claims.sort(java.util.Comparator.comparingLong(com.dex.gencore.world.Cubes.Claim::claimedAt));
        java.util.List<com.dex.gencore.util.BlockPos> out = new java.util.ArrayList<>();
        for (var c : claims) out.add(c.core());
        return out;
    }

    /** The chunk cube of a place (key of {@link #addDropBoost}). */
    public static com.dex.gencore.util.CubePos cubeOf(org.bukkit.Location at) {
        return com.dex.gencore.util.BlockPos.of(at).cube();
    }

    /** PvP allowed between these two players (GenCombat's rules). Teams / allies are not checked here. */
    public static boolean pvpAllowed(Player attacker, Player victim) {
        // the PvP rules belong to GenCombat; without it nothing is blocked here
        CombatProvider cp = combatProvider;
        return cp == null || cp.pvpAllowed(attacker, victim);
    }

    /** The player turned PvP off (GenCombat /pvp off). */
    public static boolean pvpOff(Player p) {
        CombatProvider cp = combatProvider;
        return cp != null && p != null && cp.pvpOff(p);
    }

    /** The season lets players fight in this world now (base world: peace too with season.yml peace-pvp). */
    public static boolean seasonAllowsPvp(String world) {
        GenCorePlugin c = plugin();
        return !c.rules().isBaseWorld(world) || c.season().pvp();
    }

    private static volatile CombatProvider combatProvider;

    /** The combat plugin (GenCombat), null when not installed. */
    public static CombatProvider combatProvider() {
        return combatProvider;
    }

    // ------------------------------------------------------------------ player data (GenKits...)

    /** A small saved value of a player (wiped with the season), null when not set. */
    public static String playerData(java.util.UUID player, String key) {
        return plugin().playerData().get(player, key);
    }

    public static void playerData(java.util.UUID player, String key, Object value) {
        plugin().playerData().set(player, key, value);
    }

    /** A kit as other plugins show it (Goldshop rank contents): name, icon and its items. */
    public record KitPreview(String name, org.bukkit.Material icon, java.util.List<org.bukkit.inventory.ItemStack> items) {
    }

    private static volatile java.util.function.Function<String, KitPreview> kits;

    /** GenKits: kit id -> preview (null when unknown); null removes. */
    public static void kitPreviews(java.util.function.Function<String, KitPreview> source) {
        kits = source;
    }

    /** The preview of a kit, null when GenKits is missing or the kit is unknown. */
    public static KitPreview kitPreview(String kitId) {
        var k = kits;
        return k == null ? null : k.apply(kitId);
    }

    /** Enchant rules of GenEnchant (Instant Enchantment Rune), null when GenEnchant is missing. */
    public interface EnchantRules {
        /** Highest level of an enchantment (vanilla key or "strength") on this item, 0 = not offered. */
        int maxLevel(org.bukkit.inventory.ItemStack item, String key);

        /** Coloured display name of an enchantment. */
        String displayName(String key);

        /** GenEnchant's own enchantments (not vanilla), e.g. "strength". */
        default java.util.List<String> customEnchants() {
            return java.util.List.of();
        }

        /** Puts one of {@link #customEnchants()} on an item ({@code level} 0 removes it); false when unknown. */
        default boolean applyCustom(org.bukkit.inventory.ItemStack item, String key, int level) {
            return false;
        }

        /** The level of one of {@link #customEnchants()} on an item, 0 when none. */
        default int customLevel(org.bukkit.inventory.ItemStack item, String key) {
            return 0;
        }

        /** Every enchantment the enchanter offers on some item (keys), for the +1 Level books. */
        default java.util.List<String> enchantKeys() {
            return java.util.List.of();
        }

        /** Highest level of an enchantment on any item ("the enchanter's highest"), 0 when not offered. */
        default int highestLevel(String key) {
            return 0;
        }
    }

    private static volatile EnchantRules enchantRules;

    public static void setEnchantRules(EnchantRules rules) {
        enchantRules = rules;
    }

    public static EnchantRules enchantRules() {
        return enchantRules;
    }

    /**
     * GenItems: the one standard of gear (armor, weapons, tools). Every plugin that hands gear to a player passes it
     * through {@link #gear}; GenCore's own enchant look ({@code ItemStyle}) is drawn by it as well.
     */
    public interface GearStyler {
        /** Redraws the name / lore of a gear item from its enchantments (keeps its tracking tags). */
        void restyle(org.bukkit.inventory.ItemStack item);

        /** The standard copy of a gear item: style + tracking tags (id, source, owner, time); others unchanged. */
        org.bukkit.inventory.ItemStack standard(org.bukkit.inventory.ItemStack item, String source,
                                                java.util.UUID owner);

        /** A new item from a GenItems template ({@code /gi give <type> <id>}), null when there is none. */
        default org.bukkit.inventory.ItemStack template(String type, String id) {
            return null;
        }
    }

    private static volatile GearStyler gearStyler;

    public static void setGearStyler(GearStyler styler) {
        gearStyler = styler;
    }

    public static GearStyler gearStyler() {
        return gearStyler;
    }

    /**
     * Weapon skins (GenEnchant, owner 11/12/2026): GenItems asks it while drawing a gear item, so the skin's name and
     * lore lines stay on every redraw (enchanting, repairing...).
     */
    public interface SkinLook {
        /** The name of the skin on the item (colour codes), null when it has none. */
        String name(org.bukkit.inventory.ItemStack item);

        /** Lore lines of the skin on the item (colour codes), empty when it has none. */
        java.util.List<String> lore(org.bukkit.inventory.ItemStack item);
    }

    private static volatile SkinLook skinLook;

    public static void setSkinLook(SkinLook look) {
        skinLook = look;
    }

    public static SkinLook skinLook() {
        return skinLook;
    }

    /**
     * The gear item as GenItems hands it out (style + tracking, {@code source} like "shop" or "kit:hero"); the item
     * itself when GenItems is missing or it is not gear.
     */
    public static org.bukkit.inventory.ItemStack gear(org.bukkit.inventory.ItemStack item, String source,
                                                      java.util.UUID owner) {
        GearStyler s = gearStyler;
        return s == null || item == null ? item : s.standard(item, source, owner);
    }

    /** The item of a GenItems template (type, id), null when GenItems or the template is missing. */
    public static org.bukkit.inventory.ItemStack gearTemplate(String type, String id) {
        GearStyler s = gearStyler;
        return s == null ? null : s.template(type, id);
    }

    /** A styled copy for menus (previews): no tracking tags. */
    public static org.bukkit.inventory.ItemStack gearLook(org.bukkit.inventory.ItemStack item) {
        GearStyler s = gearStyler;
        if (s == null || item == null) return item;
        org.bukkit.inventory.ItemStack copy = item.clone();
        s.restyle(copy);
        return copy;
    }

    /** The combat plugin (GenCombat) registers itself here; null when it is disabled. */
    public static void setCombatProvider(CombatProvider provider) {
        combatProvider = provider;
    }

    /** A hit without a damage event (pet abilities): both players go into combat. */
    public static void combatHit(Player attacker, Player victim) {
        CombatProvider cp = combatProvider;
        if (cp != null) cp.hit(attacker, victim);
    }

    private static volatile MapRegenerator mapRegenerator;

    /** GenMap registers itself here (null = the weekly reset restores the template world and restarts). */
    public static void setMapRegenerator(MapRegenerator regenerator) {
        mapRegenerator = regenerator;
    }

    public static MapRegenerator mapRegenerator() {
        return mapRegenerator;
    }

    /** The weekly map reset is running (players are kicked: no combat-log punishment). */
    public static boolean resetting() {
        return plugin().resetService() != null && plugin().resetService().resetting();
    }

    /** Same team or allies (false when one has no clan). */
    public static boolean friendly(java.util.UUID clanA, java.util.UUID clanB) {
        return clanA != null && clanB != null && plugin().clans().friendly(clanA, clanB);
    }

    /**
     * Generator drops multiplier per cube, asked once per drop round (Bankrat pet); the biggest multiplier of a cube
     * counts (Money Totem included).
     */
    public static void addDropBoost(java.util.function.Supplier<java.util.Map<com.dex.gencore.util.CubePos, Double>> boost) {
        plugin().genService().addDropBoost(boost);
    }

    /** Temporary blocks in air only (not in spawn / unraidable cubes), removed after {@code seconds}, no drops. */
    public static void placeTemporary(Player owner, java.util.List<org.bukkit.block.Block> blocks,
                                      org.bukkit.Material material, int seconds) {
        plugin().combatItems().placeTemporary(owner, blocks, material, seconds);
    }

    /**
     * Temporary blocks for {@code ticks}: {@code locked} = nobody can break them, {@code replace} = grass, flowers,
     * snow layers, water... are swapped too and put back afterwards. Returns the blocks placed.
     */
    public static java.util.List<org.bukkit.block.Block> placeTemporary(Player owner,
            java.util.List<org.bukkit.block.Block> blocks, org.bukkit.Material material, long ticks,
            boolean locked, boolean replace) {
        return plugin().combatItems().placeTemporary(owner, blocks, material, ticks, locked, replace);
    }

    /** A temporary block may go here for this player (not spawn / no-build areas / unraidable cubes). */
    public static boolean temporaryAllowed(Player owner, org.bukkit.block.Block block) {
        return plugin().combatItems().temporaryAllowed(owner, block);
    }

    /** Items shown in a category of the Item Library (/items): pets, bosses...; null removes. */
    public static void libraryItems(String category,
                                    java.util.function.Function<Player, java.util.List<org.bukkit.inventory.ItemStack>> items) {
        com.dex.gencore.menu.LibraryTab.extra(category, items);
    }

    /**
     * Like {@link #libraryItems(String, java.util.function.Function)} but per source (plugin id): several plugins add
     * to one category without replacing each other; null removes only this source.
     */
    public static void libraryItems(String category, String source,
                                    java.util.function.Function<Player, java.util.List<org.bukkit.inventory.ItemStack>> items) {
        com.dex.gencore.menu.LibraryTab.extra(category, source, items);
    }

    // ------------------------------------------------------------------ play time (GenPlayTime)

    /** Play time of a plugin that counts it (GenPlayTime): seconds online this season (AFK too) / played (no AFK). */
    public interface PlaytimeProvider {
        long onlineSeconds(java.util.UUID player);

        long playSeconds(java.util.UUID player);
    }

    private static volatile PlaytimeProvider playtimeProvider;

    /** While set, GenCore stops counting its own play time (the provider owns it); {@code null} = GenCore counts. */
    public static void setPlaytimeProvider(PlaytimeProvider provider) {
        playtimeProvider = provider;
    }

    public static PlaytimeProvider playtimeProvider() {
        return playtimeProvider;
    }

    /** Every player with a value for a season data key (wiped with the season), e.g. to import it. */
    public static java.util.Map<java.util.UUID, String> playerDataWith(String key) {
        return plugin().playerData().withKey(key);
    }

    private static final java.util.List<Runnable> seasonEndHooks = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Runs when GenCore ends the season ({@code /genadmin season end}), after its own data is wiped. */
    public static void onSeasonEnd(Runnable hook) {
        seasonEndHooks.add(hook);
    }

    public static void removeSeasonEndHook(Runnable hook) {
        seasonEndHooks.remove(hook);
    }

    /** GenCore internal: the season ended. */
    public static void seasonEnded() {
        for (Runnable r : seasonEndHooks) {
            try {
                r.run();
            } catch (RuntimeException ex) {
                plugin().getLogger().warning("Season end hook failed: " + ex);
            }
        }
    }

    public static void unregisterTab(String tabId) {
        plugin().menus().unregister(tabId);
    }

    public static void openMenu(Player p) {
        plugin().menus().open(p);
    }

    public static void addIncomeBoost(ToDoubleFunction<Player> boost) {
        plugin().genService().addBoost(boost);
    }

    /**
     * Extra generator drops of a clan, ADDED to the cube's multiplier (owner 26/11/2026: Money Totem x3 + Bankrat x5 =
     * x8, GenEvents Goldrush +0.15 = x8.15). Return 0 for none. Fractions are carried to the next drop.
     */
    public static void addClanDropBonus(java.util.function.ToDoubleFunction<java.util.UUID> bonus) {
        plugin().genService().addClanDropBonus(bonus);
    }

    /** Peace, PvP, End of the Week or ended. */
    public static com.dex.gencore.season.Season.Phase phase() {
        return plugin().season().phase();
    }

    /** Time left until the next season phase as text ("2 giờ 5 phút"), e.g. how long the peace still lasts. */
    public static String nextPhaseIn() {
        return com.dex.gencore.season.WeekClock.duration(plugin().season().untilNextPhase());
    }

    /** Combat seconds left (GenCombat), 0 when not in combat or no combat plugin. */
    public static long combatSecondsLeft(Player p) {
        CombatProvider cp = combatProvider;
        return cp == null || p == null || !cp.inCombat(p) ? 0 : Math.max(1, cp.secondsLeft(p));
    }

    /** Generator drop items (sold with a right click) of a generator id, {@code null} when unknown. */
    public static org.bukkit.inventory.ItemStack dropItem(String generatorId, int amount) {
        var g = plugin().types().generator(generatorId);
        if (g != null) return plugin().items().drop(g, Math.max(1, Math.min(64, amount)));
        // generators.yml special-drops (Treasure Gem)
        var d = plugin().types().specialDrop(generatorId);
        return d == null ? null : plugin().items().specialDrop(d, Math.max(1, Math.min(64, amount)));
    }

    /** Money one drop of a generator is worth ({@code 0} when unknown). */
    public static double dropValue(String generatorId) {
        var g = plugin().types().generator(generatorId);
        return g == null ? 0 : plugin().items().dropValue(g);
    }

    /** Sell value this week of a generators.yml special drop (Treasure Gem), 0 when unknown. */
    public static double specialDropValue(String id) {
        var d = plugin().types().specialDrop(id);
        return d == null ? 0 : d.value(week());
    }

    /** Ids of every generator, lowest first. */
    public static java.util.List<String> generators() {
        return plugin().types().generators().stream().map(com.dex.gencore.config.Types.Generator::id).toList();
    }

    /** The week of the season (1 = first). */
    public static int week() {
        return plugin().week().week();
    }

    // ------------------------------------------------------------------ 0.3.0

    /** Opens the main menu on a tab id; false when no group has it. */
    public static boolean openTab(Player p, String tabId) {
        return plugin().menus().openTab(p, tabId);
    }

    /** Opens the Raid Shield menu of the player's clan. */
    public static void openShield(Player p) {
        new com.dex.gencore.gui.ShieldMenu(plugin(), p).open();
    }

    /** Adds to a lifetime stat (kills, koth-won, duels-won...); returns the new value. */
    public static double addStat(java.util.UUID player, String key, double amount) {
        return plugin().stats().add(player, key, amount);
    }

    /** Keeps the highest value of a lifetime stat. */
    public static void maxStat(java.util.UUID player, String key, double value) {
        plugin().stats().max(player, key, value);
    }

    public static double stat(java.util.UUID player, String key) {
        return plugin().stats().get(player, key);
    }

    /** A stat in the current {@code day} / {@code week} / {@code month} ("lifetime" = {@link #stat}). */
    public static double stat(java.util.UUID player, String key, String period) {
        return plugin().stats().period(player, key, period);
    }

    /** Members of a clan (GenClans), empty without one. */
    public static java.util.Collection<java.util.UUID> clanMembers(java.util.UUID clan) {
        return clan == null ? java.util.List.of() : plugin().clans().members(clan);
    }

    public static java.util.UUID clanOf(java.util.UUID player) {
        return plugin().clans().clanOf(player);
    }

    public static String clanName(java.util.UUID clan) {
        return clan == null ? "" : plugin().clans().name(clan);
    }

    /** Highest values of a stat: player -> value, best first. */
    public static java.util.LinkedHashMap<java.util.UUID, Double> topStat(String key, int limit) {
        java.util.LinkedHashMap<java.util.UUID, Double> out = new java.util.LinkedHashMap<>();
        for (var e : plugin().stats().top(key, limit)) out.put(e.player(), e.value());
        return out;
    }

    /** Rank of a player in a stat (1 = best, 0 = none). */
    public static int statRank(java.util.UUID player, String key) {
        return plugin().stats().rank(player, key);
    }

    /** Milliseconds left of a clan's raid shield (0 = none). */
    public static long shieldLeft(java.util.UUID clan) {
        return plugin().shields().activeLeft(clan);
    }

    /** "1d 16h 1m 42s" style duration. */
    public static String duration(long ms) {
        return com.dex.gencore.season.WeekClock.duration(ms);
    }

    private static java.util.function.Function<java.util.UUID, long[]> teamStanding;

    /**
     * GenEvents: the Weekly Top standing of a clan, {@code {points, place}} (place 0 = not ranked);
     * {@code null} removes the provider.
     */
    public static void teamStanding(java.util.function.Function<java.util.UUID, long[]> provider) {
        teamStanding = provider;
    }

    /** {@code {points, place}} of a clan in the Weekly Top, {@code null} without GenEvents. */
    public static long[] teamStanding(java.util.UUID clan) {
        var f = teamStanding;
        try {
            return f == null ? null : f.apply(clan);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** Lifetime text value of a player (never wiped), {@code null} when missing. */
    public static String profile(java.util.UUID player, String key) {
        return plugin().profiles().get(player, key);
    }

    /** {@code null} removes. */
    public static void profile(java.util.UUID player, String key, Object value) {
        plugin().profiles().set(player, key, value);
    }

    /** Every player with a value for a profile key. */
    public static java.util.Map<java.util.UUID, String> profilesWith(String key) {
        return plugin().profiles().withKey(key);
    }

    /** Souls are in use (GenCore souls.yml enabled): the Soul Shop of GenShop shows only then. */
    public static boolean soulsEnabled() {
        return plugin().souls().enabled();
    }

    public static long souls(java.util.UUID player) {
        return plugin().souls().souls(player);
    }

    /** Adds (or removes, negative) souls. */
    public static void addSouls(java.util.UUID player, long amount) {
        plugin().souls().add(player, amount);
    }

    /** Xu (PlayerPoints) balance, {@code -1} when unavailable. */
    public static double xu(Player p) {
        return plugin().xu().balance(p);
    }

    /** Takes Xu (messages on failure). */
    public static boolean takeXu(Player p, long amount) {
        return plugin().xu().take(p, amount);
    }

    /** The server money (Vault). */
    public static com.dex.gencore.hook.Money money() {
        return plugin().money();
    }

    /** Start of a week of the season (epoch ms, week 1 = season start). */
    public static long weekStart(int week) {
        return plugin().week().startMs() + (long) (Math.max(1, week) - 1) * com.dex.gencore.season.WeekClock.WEEK_MS;
    }

    /** When the player joined their current clan (epoch ms), {@code 0} when unknown (joined before it was recorded). */
    public static long clanJoinedAt(java.util.UUID player) {
        return plugin().playerData().getLong(player, com.dex.gencore.world.PlayerData.CLAN_JOINED, 0);
    }

    /** In combat (GenCore combat tag or the configured combat plugin). */
    public static boolean inCombat(Player p) {
        return plugin().inCombat(p);
    }

    /** Sends "not in combat" with the seconds left; true when the player is in combat. */
    public static boolean denyInCombat(Player p) {
        return plugin().denyInCombat(p);
    }

    /** Placeholder values computed on the main thread only (TAB asks from its own threads). */
    public static com.dex.gencore.hook.MainThreadCache placeholderCache(org.bukkit.plugin.Plugin owner,
            java.util.function.BiFunction<org.bukkit.OfflinePlayer, String, String> compute) {
        return new com.dex.gencore.hook.MainThreadCache(owner, compute);
    }

    /** Same, computed again every {@code periodTicks} (live scoreboard values: KOTH holder...). */
    public static com.dex.gencore.hook.MainThreadCache placeholderCache(org.bukkit.plugin.Plugin owner,
            java.util.function.BiFunction<org.bukkit.OfflinePlayer, String, String> compute, long periodTicks) {
        return new com.dex.gencore.hook.MainThreadCache(owner, compute, periodTicks);
    }

    /**
     * A GenCore item (GenVoucher rewards...): kind gen, pickaxe, core, beacon, block, drop, turret, bomb, totem, tactical,
     * offlinetoken, offlineupgrade + id. {@code amount} for stackable kinds; gen / turret / pickaxe / core / beacon are
     * one item each (give the stack several times). {@code null} when the kind or id is unknown.
     */
    public static org.bukkit.inventory.ItemStack item(String kind, String id, int amount) {
        var pl = plugin();
        int n = Math.max(1, Math.min(64, amount));
        String k = kind == null ? "" : kind.toLowerCase(java.util.Locale.ROOT);
        return switch (k) {
            case "gen" -> {
                var g = pl.types().generator(id);
                yield g == null ? null : pl.items().generator(g, g.durability());
            }
            case "pickaxe" -> {
                var p = pl.types().pickaxe(id);
                yield p == null ? null : pl.items().pickaxe(p);
            }
            case "core" -> pl.items().core();
            case "beacon" -> pl.items().personalBeacon();
            case "block" -> {
                var p = pl.types().protection(id);
                yield p == null ? null : pl.items().protection(p, n);
            }
            case "drop" -> {
                var g = pl.types().generator(id);
                yield g == null ? null : pl.items().drop(g, n);
            }
            case "turret" -> {
                var t = pl.items().extras().turret(id);
                yield t == null ? null : pl.items().turret(t);
            }
            case "bomb" -> {
                var b = pl.items().extras().bomb(id);
                yield b == null ? null : pl.items().bomb(b, n);
            }
            case "totem" -> {
                // "money 30" = a Money Buff lasting 30 minutes (crate Buff)
                String[] p = id == null ? new String[]{""} : id.trim().split("\\s+");
                var t = pl.items().extras().totem(p[0]);
                int minutes = 0;
                if (p.length > 1) {
                    try {
                        minutes = Integer.parseInt(p[1]);
                    } catch (NumberFormatException ignored) {
                        // default minutes
                    }
                }
                yield t == null ? null : pl.items().totem(t, n, minutes);
            }
            case "tactical" -> {
                var t = pl.items().extras().tactical(id);
                yield t == null ? null : pl.items().tactical(t, n);
            }
            case "offlinetoken" -> pl.items().offlineToken(n);
            case "offlineupgrade" -> pl.items().offlineUpgrade(n);
            default -> null;
        };
    }

    /**
     * A % damage bonus of another plugin (owner 22/11/2026): outposts (GenEvents), set boosts (GenItems). GenCore adds
     * them all up in one place and caps the total (config.yml damage-bonus.max-dealt / max-taken).
     */
    public interface DamageBonus {
        /** % more damage the attacker deals to the victim (0 = none). */
        double dealt(Player attacker, org.bukkit.entity.LivingEntity victim);

        /** % less damage the victim takes from the attacker (0 = none). */
        double taken(Player victim, Player attacker);
    }

    private static final java.util.List<DamageBonus> damageBonuses = new java.util.concurrent.CopyOnWriteArrayList<>();

    public static void addDamageBonus(DamageBonus bonus) {
        if (bonus != null) damageBonuses.add(bonus);
    }

    public static void removeDamageBonus(DamageBonus bonus) {
        damageBonuses.remove(bonus);
    }

    public static java.util.List<DamageBonus> damageBonuses() {
        return damageBonuses;
    }

    /** Gives items to a player: now when online (the rest drops at their feet), else on the next join. */
    public static void deliver(java.util.UUID receiver, java.util.List<org.bukkit.inventory.ItemStack> items) {
        plugin().deliveries().give(receiver, items);
    }

    /**
     * Puts a package in the player's mailbox ({@code /mail}, owner 01/12/2026): it waits until the player takes it
     * there (only when it all fits). {@code from}: where it comes from, legacy colours ("Cứ Điểm &amp;aLifespring").
     */
    public static void mail(java.util.UUID receiver, String from, java.util.List<org.bukkit.inventory.ItemStack> items) {
        plugin().deliveries().mail(receiver, from, items);
    }

    // ------------------------------------------------------------------ tutorial (GenTutorial, 27/11/2026)

    /** GenTutorial: free buys for a player in the tutorial, and the actions it waits for. */
    public interface TutorialHook {
        /** Whether this buy is free for the player (it uses that free buy). what: "shop:MATERIAL", "enchant:MATERIAL:key". */
        boolean free(Player p, String what);

        /** Something the tutorial may wait for happened ("playtime-claim:id", "shop-buy:MATERIAL", "enchant:MATERIAL:key"). */
        void event(Player p, String what);
    }

    private static volatile TutorialHook tutorialHook;

    public static void setTutorialHook(TutorialHook hook) {
        tutorialHook = hook;
    }

    /** Whether the buy is free (tutorial); false without GenTutorial. Asked only once the buy will go through. */
    public static boolean tutorialFree(Player p, String what) {
        TutorialHook h = tutorialHook;
        if (h == null || p == null) return false;
        try {
            return h.free(p, what);
        } catch (Throwable t) {
            return false;
        }
    }

    public static void tutorialEvent(Player p, String what) {
        TutorialHook h = tutorialHook;
        if (h == null || p == null) return;
        try {
            h.event(p, what);
        } catch (Throwable ignored) {
            // the tutorial never breaks the action
        }
    }
}
