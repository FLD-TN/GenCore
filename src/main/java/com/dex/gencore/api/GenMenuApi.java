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

    public static void registerTab(String group, MenuTab tab) {
        plugin().menus().register(group, tab);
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

    /** Peace, PvP, End of the Week or ended. */
    public static com.dex.gencore.season.Season.Phase phase() {
        return plugin().season().phase();
    }

    /** Generator drop items (sold with a right click) of a generator id, {@code null} when unknown. */
    public static org.bukkit.inventory.ItemStack dropItem(String generatorId, int amount) {
        var g = plugin().types().generator(generatorId);
        return g == null ? null : plugin().items().drop(g, Math.max(1, Math.min(64, amount)));
    }

    /** Money one drop of a generator is worth ({@code 0} when unknown). */
    public static double dropValue(String generatorId) {
        var g = plugin().types().generator(generatorId);
        return g == null ? 0 : plugin().items().dropValue(g);
    }

    /** Ids of every generator, lowest first. */
    public static java.util.List<String> generators() {
        return plugin().types().generators().stream().map(com.dex.gencore.config.Types.Generator::id).toList();
    }

    /** The week of the season (1 = first). */
    public static int week() {
        return plugin().week().week();
    }
}
