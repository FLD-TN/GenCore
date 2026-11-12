package com.dex.gencore.util;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Player heads with a skin texture (base64 "textures" value, as on minecraft-heads.com "Value"). */
public final class Heads {

    private Heads() {
    }

    /** A textured head; {@code fallback} when the texture is empty. */
    public static ItemStack head(String texture, Material fallback) {
        if (texture == null || texture.isBlank()) return new ItemStack(fallback == null ? Material.PLAYER_HEAD : fallback);
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        if (item.getItemMeta() instanceof SkullMeta meta) {
            // a stable id per texture so identical heads stack
            UUID id = UUID.nameUUIDFromBytes(texture.getBytes(StandardCharsets.UTF_8));
            PlayerProfile profile = Bukkit.createProfile(id, "turret");
            profile.setProperty(new ProfileProperty("textures", texture.trim()));
            meta.setPlayerProfile(profile);
            item.setItemMeta(meta);
        }
        return item;
    }

    /** Copies the skin of one head item onto another (after names / lore were set on a fresh item). */
    public static void copyTexture(ItemStack from, ItemStack to) {
        if (!(from.getItemMeta() instanceof SkullMeta src) || !(to.getItemMeta() instanceof SkullMeta dst)) return;
        if (src.getPlayerProfile() == null) return;
        dst.setPlayerProfile(src.getPlayerProfile());
        to.setItemMeta(dst);
    }
}
