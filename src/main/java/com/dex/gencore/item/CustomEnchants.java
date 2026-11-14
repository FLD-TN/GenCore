package com.dex.gencore.item;

import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * GenPvP's own enchantments, kept in the item's data (not vanilla enchantments). Strength (Pika, pickaxes): each
 * level deals 1 more hit to protection blocks per break.
 */
public final class CustomEnchants {

    public static final String STRENGTH = "strength";
    private static final NamespacedKey STRENGTH_KEY = new NamespacedKey("gencore", "strength");

    private CustomEnchants() {
    }

    public static boolean isCustom(String key) {
        return STRENGTH.equals(key);
    }

    public static int level(ItemStack item, String key) {
        if (!STRENGTH.equals(key) || item == null || !item.hasItemMeta()) return 0;
        Integer v = item.getItemMeta().getPersistentDataContainer().get(STRENGTH_KEY, PersistentDataType.INTEGER);
        return v == null ? 0 : Math.max(0, v);
    }

    public static int strength(ItemStack item) {
        return level(item, STRENGTH);
    }

    /** {@code level} 0 removes it. */
    public static void set(ItemStack item, String key, int level) {
        if (!STRENGTH.equals(key) || item == null) return;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        if (level <= 0) meta.getPersistentDataContainer().remove(STRENGTH_KEY);
        else meta.getPersistentDataContainer().set(STRENGTH_KEY, PersistentDataType.INTEGER, level);
        item.setItemMeta(meta);
    }
}
