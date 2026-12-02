package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.profile.Stats;
import com.dex.gencore.season.WeekClock;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Souls ({@code souls.yml}): earned by killing mobs in the event worlds (bosses give more), spent in the Soul Shop
 * of GenShop. Souls belong to the season (player data).
 */
public final class Souls implements Listener {

    public static final String SOULS = "souls";

    private final GenCorePlugin plugin;

    public Souls(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg cfg() {
        return plugin.soulsCfg();
    }

    /** Owner 02/12/2026: souls switched off for now (souls.yml enabled): nothing is earned, GenShop hides its shop. */
    public boolean enabled() {
        return cfg().bool("enabled", false);
    }

    public long souls(UUID p) {
        return plugin.playerData().getLong(p, SOULS, 0);
    }

    public void add(UUID p, long amount) {
        plugin.playerData().set(p, SOULS, Math.max(0, souls(p) + amount));
        if (amount > 0) plugin.stats().add(p, Stats.SOULS_EARNED, amount);
    }

    // ------------------------------------------------------------------ earning

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(EntityDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead instanceof Player || !enabled()) return;
        Player killer = dead.getKiller();
        if (killer == null) return;
        List<String> worlds = cfg().list("earn.worlds");
        if (!worlds.isEmpty() && !worlds.contains(dead.getWorld().getName())) return;
        long amount = -1;
        // bosses are recognised only as MythicMobs mobs (internal name or display name) or by the genpvp:boss tag;
        // a mob renamed with a name tag is a normal mob
        String mythic = mythicType(dead);
        String tag = dead.getPersistentDataContainer().get(new org.bukkit.NamespacedKey("genpvp", "boss"),
                org.bukkit.persistence.PersistentDataType.STRING);
        if (mythic != null || tag != null) {
            String custom = dead.customName() == null ? "" : Text.plain(
                    net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(dead.customName()));
            for (String boss : cfg().keys("earn.bosses")) {
                String b = boss.toLowerCase();
                if (b.equals(String.valueOf(mythic).toLowerCase()) || b.equals(String.valueOf(tag).toLowerCase())
                        || (!custom.isEmpty() && custom.toLowerCase().contains(b))) {
                    amount = cfg().integer("earn.bosses." + boss, 25);
                    break;
                }
            }
        }
        if (amount < 0) amount = cfg().integer("earn.mobs." + dead.getType().name(), cfg().integer("earn.mobs.default", 1));
        if (amount <= 0) return;
        add(killer.getUniqueId(), amount);
        plugin.messages().actionbar(killer, "souls-gained", "amount", amount, "souls", souls(killer.getUniqueId()));
    }

    /** MythicMobs internal name of a mob, {@code null} for other mobs or without MythicMobs (reflection). */
    private static String mythicType(LivingEntity e) {
        if (!org.bukkit.Bukkit.getPluginManager().isPluginEnabled("MythicMobs")) return null;
        try {
            Class<?> c = Class.forName("io.lumine.mythic.bukkit.MythicBukkit");
            Object inst = c.getMethod("inst").invoke(null);
            Object mobs = inst.getClass().getMethod("getMobManager").invoke(inst);
            Object opt = mobs.getClass().getMethod("getActiveMob", UUID.class).invoke(mobs, e.getUniqueId());
            if (opt instanceof java.util.Optional<?> o && o.isPresent()) {
                Object type = o.get().getClass().getMethod("getMobType").invoke(o.get());
                return type == null ? null : type.toString();
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // other version
        }
        return null;
    }
}
