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
        ItemStack item = of(m, Text.fill(gui.str(path + ".name", ""), placeholders),
                Text.fill(gui.list(path + ".lore"), placeholders));
        return texture(item, gui.str(path + ".texture", ""));
    }

    /**
     * A player head with a skin texture ({@code texture:} = the base64 "Value" of minecraft-heads.com etc.);
     * other items / an empty value are returned as they are.
     */
    public static ItemStack texture(ItemStack item, String base64) {
        if (base64 == null || base64.isBlank() || item.getType() != Material.PLAYER_HEAD) return item;
        try {
            if (!(item.getItemMeta() instanceof org.bukkit.inventory.meta.SkullMeta sm)) return item;
            com.destroystokyo.paper.profile.PlayerProfile profile = org.bukkit.Bukkit.createProfile(
                    java.util.UUID.nameUUIDFromBytes(base64.trim().getBytes(java.nio.charset.StandardCharsets.UTF_8)), "");
            profile.setProperty(new com.destroystokyo.paper.profile.ProfileProperty("textures", base64.trim()));
            sm.setPlayerProfile(profile);
            item.setItemMeta(sm);
        } catch (Throwable ignored) {
            // no server (tests) / bad value: plain head
        }
        return item;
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
