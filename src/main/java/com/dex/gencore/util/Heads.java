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

    /** name (lower case) -> resolved profile (no textures = lookup failed: plain head). */
    private static final java.util.Map<String, PlayerProfile> SKINS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<String> PENDING = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Puts a player's skin on a head WITHOUT asking Mojang on every menu redraw (offline-mode servers got HTTP 429
     * "Too Many Requests" spam from {@code setOwningPlayer}). The skin is looked up once per name in the background
     * (by name, so premium names get their real skin even on an offline server) and remembered; until then, or when
     * the lookup failed, the head stays a plain one.
     */
    public static void owner(SkullMeta meta, UUID uuid, String name) {
        if (meta == null) return;
        if (name == null && uuid != null) name = Bukkit.getOfflinePlayer(uuid).getName();
        if (name == null || name.isBlank()) return;
        String key = name.toLowerCase(java.util.Locale.ROOT);
        PlayerProfile known = SKINS.get(key);
        if (known != null) {
            if (known.hasTextures()) meta.setPlayerProfile(known);
            return;
        }
        org.bukkit.entity.Player online = Bukkit.getPlayerExact(name);
        if (online != null && online.getPlayerProfile().hasTextures()) {
            SKINS.put(key, online.getPlayerProfile());
            meta.setPlayerProfile(online.getPlayerProfile());
            return;
        }
        if (!PENDING.add(key)) return;
        PlayerProfile lookup = Bukkit.createProfile(name);
        lookup.update().whenComplete((done, error) -> {
            SKINS.put(key, done != null ? done : lookup);
            PENDING.remove(key);
        });
    }

    /** {@link #owner(SkullMeta, UUID, String)} for an item. */
    public static void owner(ItemStack head, UUID uuid, String name) {
        if (!(head.getItemMeta() instanceof SkullMeta meta)) return;
        owner(meta, uuid, name);
        head.setItemMeta(meta);
    }
}
