package com.dex.gencore.gui;

import com.dex.gencore.config.Cfg;
import com.dex.gencore.util.Text;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Menu icons: material, name and lore with {@code &} codes; attributes and tooltips of vanilla hidden. */
public final class Icons {

    private Icons() {
    }

    public static ItemStack of(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material == null || material.isAir() ? Material.BARRIER : material);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;
        meta.displayName(Text.color(name));
        meta.lore(Text.color(lore));
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    /** {@code <path>.material / .name / .lore} of a gui.yml section, placeholders filled. */
    public static ItemStack of(Cfg gui, String path, Material fallback, Object... placeholders) {
        Material m = material(gui.str(path + ".material", fallback.name()), fallback);
        return of(m, Text.fill(gui.str(path + ".name", ""), placeholders),
                Text.fill(gui.list(path + ".lore"), placeholders));
    }

    public static Material material(String name, Material fallback) {
        Material m = name == null ? null : Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
        return m == null ? fallback : m;
    }

    /** Copies an item with a new lore appended (shop entries show real items). */
    public static ItemStack withLore(ItemStack base, String name, List<String> lore) {
        ItemStack item = base.clone();
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;
        if (name != null) meta.displayName(Text.color(name));
        List<String> lines = new ArrayList<>(lore);
        meta.lore(Text.color(lines));
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    public static ItemStack filler(Material m) {
        return of(m, " ", List.of());
    }
}
