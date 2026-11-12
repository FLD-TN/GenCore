package com.dex.gencore.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Phase 2 parts of {@code config.yml}: raids, shields, turrets, offline income, weekly reset, enchanting. */
public record MoreSettings(
        boolean bombsBreakWild, int turretsPerCube, int turretHitDamage,
        Map<Integer, Double> shieldOptions, double shieldCooldownHours, double shieldClanJoinHours,
        boolean offlineEnabled, double offlineMaxHours, double offlineFreePercent, double offlineGoldPerHour,
        String goldPlaceholder, String goldTakeCommand, double offlineTokenStep, double offlineTokenMax,
        boolean resetEnabled, List<Integer> resetWarnMinutes, String resetTemplate, String resetRestartCommand,
        String resetKickMessage, List<String> seasonEndCommands,
        TreeMap<Integer, Integer> enchantTierMaxLevel, double enchantPricePerLevel, Map<String, Double> enchantPrices) {

    public static MoreSettings from(Cfg c) {
        Map<Integer, Double> shields = new LinkedHashMap<>();
        Cfg s = c.section("shield.options");
        if (s != null) {
            for (String k : s.keys()) {
                try {
                    shields.put(Integer.parseInt(k.trim()), s.num(k, 0));
                } catch (NumberFormatException ignored) {
                    // not hours
                }
            }
        }
        if (shields.isEmpty()) {
            shields.put(2, 7500d);
            shields.put(4, 20000d);
            shields.put(8, 60000d);
            shields.put(12, 150000d);
        }
        List<Integer> warn = new ArrayList<>();
        for (String w : c.list("weekly-reset.warn-minutes")) {
            try {
                warn.add(Integer.parseInt(w.trim()));
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        if (warn.isEmpty()) warn.addAll(List.of(10, 5, 1));
        TreeMap<Integer, Integer> tiers = new TreeMap<>();
        Cfg t = c.section("enchant.tier-max-level");
        if (t != null) for (String k : t.keys()) {
            try {
                tiers.put(Integer.parseInt(k.trim()), t.integer(k, 1));
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        if (tiers.isEmpty()) {
            tiers.put(0, 2);
            tiers.put(1, 3);
            tiers.put(3, 4);
            tiers.put(5, 5);
        }
        Map<String, Double> prices = new LinkedHashMap<>();
        Cfg p = c.section("enchant.price-per-level");
        if (p != null) for (String k : p.keys()) prices.put(k.toLowerCase(), p.num(k, 0));
        return new MoreSettings(
                c.bool("raid.bombs-break-wild-blocks", true),
                Math.max(0, c.integer("turrets.per-cube", 4)), Math.max(1, c.integer("turrets.hit-damage", 10)),
                shields, Math.max(0, c.num("shield.cooldown-hours", 12)), Math.max(0, c.num("shield.clan-join-hours", 24)),
                c.bool("offline.enabled", true), Math.max(0, c.num("offline.max-hours", 24)),
                Math.max(0, Math.min(100, c.num("offline.free-percent", 15))), Math.max(0, c.num("offline.gold-per-hour", 5)),
                c.str("offline.gold-placeholder", "%coinsengine_balance_raw_gold%"),
                c.str("offline.gold-take-command", "coins take %player% gold %amount%"),
                Math.max(0, c.num("offline.token-step", 5)), Math.max(0, c.num("offline.token-max", 50)),
                c.bool("weekly-reset.enabled", false), warn, c.str("weekly-reset.template", "template"),
                c.str("weekly-reset.restart-command", "restart"),
                c.str("weekly-reset.kick-message", "&#FFD166Map base đang được làm mới, vào lại sau ít phút"),
                c.list("season-end-commands"),
                tiers, Math.max(0, c.num("enchant.default-price-per-level", 5000)), prices);
    }

    /** Highest enchant level a rank tier may buy. */
    public int maxEnchantLevel(int tier) {
        Map.Entry<Integer, Integer> e = enchantTierMaxLevel.floorEntry(Math.max(0, tier));
        return e == null ? 1 : e.getValue();
    }

    public double enchantPrice(String key, int level) {
        double per = enchantPrices.getOrDefault(key.toLowerCase(), enchantPricePerLevel);
        return per * level * level;
    }
}
