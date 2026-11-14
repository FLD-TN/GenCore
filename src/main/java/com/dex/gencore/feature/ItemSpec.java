package com.dex.gencore.feature;

import com.dex.gencore.config.Cfg;
import com.dex.gencore.util.Text;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.Locale;

/**
 * An item written in a yml section: {@code material, amount, name, lore, enchants {key: level}, potion} (potion =
 * a vanilla potion type key: strength, strong_strength, long_swiftness...).
 */
public final class ItemSpec {

    private ItemSpec() {
    }

    public static Material material(String name, Material fallback) {
        if (name == null) return fallback;
        Material m = Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
        return m == null || m.isAir() ? fallback : m;
    }

    /** {@code null} when the section is missing. */
    /** An enchantment by its key ({@code sharpness}, {@code minecraft:sharpness}), null when unknown. */
    public static Enchantment enchantment(String key) {
        org.bukkit.NamespacedKey k = org.bukkit.NamespacedKey.fromString(key.toLowerCase(java.util.Locale.ROOT));
        return k == null ? null : org.bukkit.Registry.ENCHANTMENT.get(k);
    }

    public static ItemStack make(Cfg c) {
        if (c == null) return null;
        ItemStack item = new ItemStack(material(c.str("material", "STONE"), Material.STONE),
                Math.max(1, Math.min(99, c.integer("amount", 1))));
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;
        String name = c.str("name", "");
        if (!name.isEmpty()) meta.displayName(Text.color(name));
        if (!c.list("lore").isEmpty()) meta.lore(Text.color(c.list("lore")));
        Cfg en = c.section("enchants");
        if (en != null) {
            for (String k : en.keys()) {
                Enchantment e = enchantment(k);
                if (e != null) meta.addEnchant(e, en.integer(k, 1), true);
            }
        }
        if (meta instanceof PotionMeta pm && c.has("potion")) {
            PotionType type = potion(c.str("potion", ""));
            if (type != null) pm.setBasePotionType(type);
        }
        item.setItemMeta(meta);
        return item;
    }

    public static PotionType potion(String key) {
        if (key == null || key.isBlank()) return null;
        try {
            return Registry.POTION.get(NamespacedKey.minecraft(key.trim().toLowerCase(Locale.ROOT)));
        } catch (Throwable t) {
            return null;
        }
    }
}
