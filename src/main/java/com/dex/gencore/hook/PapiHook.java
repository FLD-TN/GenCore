package com.dex.gencore.hook;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.season.WeekClock;
import com.dex.gencore.util.Numbers;
import me.clip.placeholderapi.PlaceholderAPI;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * PlaceholderAPI: {@code %genpvp_week%}, {@code %genpvp_next_week_in%}, {@code %genpvp_gens%},
 * {@code %genpvp_gens_limit%}, {@code %genpvp_cubes%}. Only loaded when PlaceholderAPI is installed.
 */
public final class PapiHook extends PlaceholderExpansion {

    private final GenCorePlugin plugin;
    private final MainThreadCache cache;

    public PapiHook(GenCorePlugin plugin) {
        this.plugin = plugin;
        this.cache = new MainThreadCache(plugin, this::compute);
    }

    public void stopCache() {
        cache.stop();
    }

    @Override
    public String getIdentifier() {
        return "genpvp";
    }

    @Override
    public String getAuthor() {
        return "Dex";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        return cache.get(player, params);
    }

    private String compute(OfflinePlayer player, String params) {
        switch (params.toLowerCase()) {
            case "week" -> {
                return String.valueOf(plugin.week().week());
            }
            case "next_week_in" -> {
                return WeekClock.duration(plugin.week().untilNextWeek());
            }
            case "phase" -> {
                return plugin.gui().str("phase-names." + plugin.season().phase().name().toLowerCase(),
                        plugin.season().phase().name());
            }
            case "phase_left" -> {
                return WeekClock.duration(plugin.season().untilNextPhase());
            }
            default -> {
            }
        }
        if (player == null) return "";
        return switch (params.toLowerCase()) {
            case "gens" -> String.valueOf(plugin.gens().countOwnedBy(player.getUniqueId()));
            // money per second of the player's working generators: formatted / plain number (CustomFishing market price)
            case "income" -> Numbers.money(plugin.genService().income(player.getUniqueId()));
            case "income_raw" -> String.valueOf(plugin.genService().income(player.getUniqueId()));
            case "gens_limit" -> player instanceof Player p ? String.valueOf(plugin.genLimit(p)) : "";
            case "cubes" -> {
                var clan = plugin.clans().clanOf(player.getUniqueId());
                yield clan == null ? "0" : String.valueOf(plugin.cubes().count(clan));
            }
            case "balance" -> Numbers.money(plugin.money().balance(player));
            case "shield" -> {
                var clan = plugin.clans().clanOf(player.getUniqueId());
                yield clan == null ? "" : WeekClock.duration(plugin.shields().activeLeft(clan));
            }
            case "souls" -> Numbers.grouped(plugin.souls().souls(player.getUniqueId()));
            case "kills" -> Numbers.grouped((long) plugin.stats().get(player.getUniqueId(), "kills"));
            case "deaths" -> Numbers.grouped((long) plugin.stats().get(player.getUniqueId(), "deaths"));
            case "kdr" -> {
                double k = plugin.stats().get(player.getUniqueId(), "kills");
                double d = plugin.stats().get(player.getUniqueId(), "deaths");
                yield Numbers.format(d <= 0 ? k : Math.round(k / d * 100) / 100.0);
            }
            case "offline_owed" -> WeekClock.duration(plugin.offline().owedSeconds(player.getUniqueId()) * 1000);
            default -> null;
        };
    }

    /** Resolves a placeholder text for a player (combat check). */
    public static String apply(Player p, String text) {
        return PlaceholderAPI.setPlaceholders(p, text);
    }
}
