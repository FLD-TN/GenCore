package com.dex.gencore.hook;

import org.bukkit.Bukkit;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * PlayerPoints (Xu) through its API, by reflection (no compile dependency): reading and taking are exact and
 * {@code take} says whether it worked, unlike a placeholder + console command.
 */
public final class PlayerPointsHook {

    private static Object api;
    private static Method look;
    private static Method take;
    private static boolean tried;

    private PlayerPointsHook() {
    }

    private static synchronized boolean ready() {
        if (api != null) return true;
        if (tried && !Bukkit.getPluginManager().isPluginEnabled("PlayerPoints")) return false;
        tried = true;
        if (!Bukkit.getPluginManager().isPluginEnabled("PlayerPoints")) return false;
        try {
            Class<?> main = Class.forName("org.black_ixx.playerpoints.PlayerPoints");
            Object plugin = main.getMethod("getInstance").invoke(null);
            Object a = main.getMethod("getAPI").invoke(plugin);
            look = a.getClass().getMethod("look", UUID.class);
            take = a.getClass().getMethod("take", UUID.class, int.class);
            api = a;
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            Bukkit.getLogger().warning("[GenCore] PlayerPoints API not usable, Xu through the placeholder: " + ex);
            return false;
        }
    }

    public static boolean available() {
        return ready();
    }

    /** Balance, {@code -1} when PlayerPoints is not usable. */
    public static int balance(UUID player) {
        if (!ready()) return -1;
        try {
            return ((Number) look.invoke(api, player)).intValue();
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return -1;
        }
    }

    /** Takes {@code amount}; false when the player has too little or PlayerPoints failed. */
    public static boolean take(UUID player, int amount) {
        if (!ready()) return false;
        try {
            return Boolean.TRUE.equals(take.invoke(api, player, amount));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }
}
