package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Extras;
import com.dex.gencore.season.WeekClock;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * Pika totems: placed on a block, the totem head floats one block above it with its name and the time left; while it
 * lasts ({@code duration}) it gives its effects to the targets in a square area ({@code radius} = half side) or, for
 * a Money Totem, multiplies the generator drops of that chunk cube. Kept in {@code totems-active.yml} across
 * restarts.
 */
public final class PlacedTotems {

    private record Active(UUID owner, String type, Location at, long until, UUID head, UUID label) {
    }

    private final GenCorePlugin plugin;
    private final List<Active> active = new ArrayList<>();
    private BukkitTask task;
    private int tick;

    public PlacedTotems(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private File file() {
        return new File(plugin.getDataFolder(), com.dex.gencore.config.ConfigLayout.TOTEMS_ACTIVE);
    }

    // ------------------------------------------------------------------ placing

    /** Right click on a block with a totem: places it on that face. Returns true when the item was used. */
    public boolean place(Player p, Extras.Totem t, Block clicked, BlockFace face) {
        if (clicked == null) {
            plugin.messages().send(p, "totem-place-block");
            return false;
        }
        Block at = clicked.getRelative(face == null ? BlockFace.UP : face);
        if (!at.getType().isAir()) {
            plugin.messages().send(p, "totem-no-space");
            return false;
        }
        BlockPos pos = BlockPos.of(at);
        // only the totem block counts: not in another world, spawn or a no-build area (roads, KOTH...);
        // its effect area may reach them (the old check grown by the radius blocked most of map Main)
        if (!plugin.rules().isBaseWorld(pos.world()) || plugin.rules().noBuild(pos)) {
            plugin.messages().send(p, "item-not-here");
            return false;
        }
        var rel = plugin.rules().relation(p.getUniqueId(), pos);
        if (rel == com.dex.gencore.world.Rules.Relation.ALLY || rel == com.dex.gencore.world.Rules.Relation.OUTSIDER) {
            plugin.messages().send(p, "totem-not-here");
            return false;
        }
        for (Active a : active) {
            if (a.owner().equals(p.getUniqueId()) && a.type().equals(t.id())) {
                plugin.messages().send(p, "totem-already", "name", t.name(),
                        "time", WeekClock.duration(a.until() - System.currentTimeMillis()));
                return false;
            }
        }
        Location loc = at.getLocation().add(0.5, 0, 0.5);
        long until = System.currentTimeMillis() + t.durationSeconds() * 1000L;
        Active a = spawn(p.getUniqueId(), t, loc, until);
        active.add(a);
        save();
        loc.getWorld().playSound(loc, Sound.ITEM_TOTEM_USE, 0.6f, 1.4f);
        loc.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, loc.clone().add(0, 1, 0), 40, 0.4, 0.6, 0.4, 0.2);
        plugin.messages().send(p, "totem-placed", "name", t.name(), "time", WeekClock.duration(t.durationSeconds() * 1000L));
        return true;
    }

    private Active spawn(UUID owner, Extras.Totem t, Location loc, long until) {
        World w = loc.getWorld();
        ItemStack head = plugin.items().totem(t, 1);
        ItemDisplay d = w.spawn(loc.clone().add(0, 1.0, 0), ItemDisplay.class, e -> {
            e.setItemStack(head);
            e.setPersistent(false);
            e.setBillboard(Display.Billboard.FIXED);
            e.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(0.9f, 0.9f, 0.9f),
                    new AxisAngle4f()));
        });
        TextDisplay label = w.spawn(loc.clone().add(0, 1.8, 0), TextDisplay.class, e -> {
            e.setPersistent(false);
            e.setBillboard(Display.Billboard.CENTER);
            e.setBackgroundColor(org.bukkit.Color.fromARGB(0, 0, 0, 0));
            e.setShadowed(true);
            e.text(Text.color(labelText(owner, t, until)));
        });
        return new Active(owner, t.id(), loc, until, d.getUniqueId(), label.getUniqueId());
    }

    /**
     * "X's Mining Totem" over "Còn lại: 25m". A \n written in gui.yml inside single quotes stays two characters
     * (it showed as "\n" on the totem), so it is turned into a line break here.
     */
    private String labelText(UUID owner, Extras.Totem t, long until) {
        String who = Bukkit.getOfflinePlayer(owner).getName();
        return Text.fill(plugin.gui().str("totem-label", "&f%player%'s %name%\\n&7Còn lại: &f%time%"),
                "name", t.name(), "player", who == null ? "?" : who,
                "time", WeekClock.duration(Math.max(0, until - System.currentTimeMillis()))).replace("\\n", "\n");
    }

    // ------------------------------------------------------------------ running

    public void start() {
        load();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void stop() {
        if (task != null) task.cancel();
        save();
        for (Active a : active) remove(a);
        active.clear();
    }

    private void tick() {
        tick++;
        long now = System.currentTimeMillis();
        Iterator<Active> it = active.iterator();
        boolean changed = false;
        while (it.hasNext()) {
            Active a = it.next();
            Extras.Totem t = plugin.items().extras().totem(a.type());
            if (t == null || now >= a.until()) {
                remove(a);
                it.remove();
                changed = true;
                Player o = Bukkit.getPlayer(a.owner());
                if (o != null && t != null) plugin.messages().send(o, "totem-expired", "name", t.name());
                continue;
            }
            Entity head = Bukkit.getEntity(a.head());
            if (head != null) {
                head.setRotation((tick * 9) % 360, 0);
            }
            if (Bukkit.getEntity(a.label()) instanceof TextDisplay td) td.text(Text.color(labelText(a.owner(), t, a.until())));
            if (tick % 2 == 0) apply(a, t);
        }
        if (changed) save();
    }

    private void apply(Active a, Extras.Totem t) {
        if (t.effects().isEmpty()) return;
        Location c = a.at();
        double r = t.radius();
        UUID clan = plugin.clans().clanOf(a.owner());
        for (Player p : c.getWorld().getPlayers()) {
            Location l = p.getLocation();
            if (Math.abs(l.getX() - c.getX()) > r || Math.abs(l.getZ() - c.getZ()) > r || Math.abs(l.getY() - c.getY()) > 16) {
                continue;
            }
            UUID pc = plugin.clans().clanOf(p.getUniqueId());
            boolean friend = p.getUniqueId().equals(a.owner()) || (clan != null && pc != null && plugin.clans().friendly(clan, pc));
            boolean target = switch (t.target()) {
                case SELF -> p.getUniqueId().equals(a.owner());
                case CLAN -> friend;
                // debuffs only when PvP is on, never in spawn
                case ENEMIES -> !friend && plugin.season().pvp() && !plugin.rules().inSpawn(BlockPos.of(l));
            };
            if (!target) continue;
            for (Extras.Effect e : t.effects()) {
                PotionEffectType type = com.dex.gencore.combat.CombatItems.effectOf(e.key());
                if (type != null) p.addPotionEffect(new PotionEffect(type, 80, Math.max(0, e.level() - 1), true, false));
            }
        }
    }

    /** Money Totem multipliers of every cube that has one (computed once per drop round). */
    public java.util.Map<CubePos, Double> multipliers() {
        java.util.Map<CubePos, Double> out = new java.util.HashMap<>();
        long now = System.currentTimeMillis();
        for (Active a : active) {
            if (now >= a.until()) continue;
            Extras.Totem t = plugin.items().extras().totem(a.type());
            if (t == null || t.moneyMultiplier() <= 0) continue;
            out.merge(BlockPos.of(a.at()).cube(), t.moneyMultiplier(), Math::max);
        }
        return out;
    }

    /** Money Totem: generator drops multiplier of a chunk cube (1 = none). */
    public double dropMultiplier(CubePos cube) {
        double m = 1;
        long now = System.currentTimeMillis();
        for (Active a : active) {
            if (now >= a.until()) continue;
            Extras.Totem t = plugin.items().extras().totem(a.type());
            if (t == null || t.moneyMultiplier() <= 0) continue;
            if (BlockPos.of(a.at().getBlock()).cube().equals(cube)) m = Math.max(m, t.moneyMultiplier());
        }
        return m;
    }

    private static void remove(Active a) {
        Entity h = Bukkit.getEntity(a.head());
        if (h != null) h.remove();
        Entity l = Bukkit.getEntity(a.label());
        if (l != null) l.remove();
    }

    // ------------------------------------------------------------------ saving

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        int i = 0;
        for (Active a : active) {
            String k = "t" + i++;
            y.set(k + ".owner", a.owner().toString());
            y.set(k + ".type", a.type());
            y.set(k + ".world", a.at().getWorld().getName());
            y.set(k + ".x", a.at().getX());
            y.set(k + ".y", a.at().getY());
            y.set(k + ".z", a.at().getZ());
            y.set(k + ".until", a.until());
        }
        try {
            y.save(file());
        } catch (Exception ex) {
            plugin.getLogger().warning("Could not save totems-active.yml: " + ex.getMessage());
        }
    }

    private void load() {
        File f = file();
        if (!f.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        long now = System.currentTimeMillis();
        for (String k : y.getKeys(false)) {
            try {
                long until = y.getLong(k + ".until");
                World w = Bukkit.getWorld(y.getString(k + ".world", ""));
                Extras.Totem t = plugin.items().extras().totem(y.getString(k + ".type", ""));
                if (w == null || t == null || until <= now) continue;
                Location loc = new Location(w, y.getDouble(k + ".x"), y.getDouble(k + ".y"), y.getDouble(k + ".z"));
                active.add(spawn(UUID.fromString(y.getString(k + ".owner", "")), t, loc, until));
            } catch (RuntimeException ignored) {
                // skip a broken entry
            }
        }
    }

    /** End of season / map reset: every totem goes. */
    public void clear() {
        for (Active a : active) remove(a);
        active.clear();
        save();
    }
}
