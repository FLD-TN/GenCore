package com.dex.gencore.util;

import com.dex.gencore.config.Cfg;
import org.bukkit.Material;

import java.util.Locale;

/**
 * Material tiers of gear (Pika colours): wood (wooden / leather), stone (stone / chainmail), copper, gold, iron,
 * diamond, netherite. Colours in {@code gui.yml tier-colors}.
 */
public final class Tiers {

    private Tiers() {
    }

    /** Tier key of a material, {@code null} when it has none. */
    public static String of(Material m) {
        String n = m.name();
        if (n.startsWith("WOODEN_") || n.startsWith("LEATHER_")) return "wood";
        if (n.startsWith("STONE_") && isGear(n) || n.startsWith("CHAINMAIL_")) return "stone";
        if (n.startsWith("COPPER_") && isGear(n)) return "copper";
        if (n.startsWith("GOLDEN_")) return "gold";
        if (n.startsWith("IRON_") && isGear(n)) return "iron";
        if (n.startsWith("DIAMOND_") && isGear(n)) return "diamond";
        if (n.startsWith("NETHERITE_") && isGear(n)) return "netherite";
        return null;
    }

    private static boolean isGear(String n) {
        for (String s : new String[]{"_HELMET", "_CHESTPLATE", "_LEGGINGS", "_BOOTS", "_SWORD", "_AXE", "_PICKAXE",
                "_SHOVEL", "_HOE", "_SPEAR"}) {
            if (n.endsWith(s)) return true;
        }
        return false;
    }

    /** {@code &#RRGGBB} of the tier, the default item colour when none. */
    public static String color(Cfg gui, Material m) {
        String t = of(m);
        return t == null ? gui.str("tier-colors.default", "&#7FA7D9") : gui.str("tier-colors." + t, "&f");
    }

    /** "Wooden Sword" from WOODEN_SWORD. */
    public static String pretty(Material m) {
        StringBuilder sb = new StringBuilder();
        for (String part : m.name().toLowerCase(Locale.ROOT).split("_")) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }
}
