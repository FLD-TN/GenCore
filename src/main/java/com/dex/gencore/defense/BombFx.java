package com.dex.gencore.defense;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Extras;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;
import java.util.Locale;

/**
 * Looks, sounds and particles of the raid tools (owner 20/11/2026): models made of vanilla block / item displays (or
 * the {@code model.item-model} of a resource pack), countdowns, flying bombs, floating damage numbers.
 * Every display is not persistent: a restart clears them.
 */
public final class BombFx {

    /** One display of a model; its entity stands at the model centre, {@code min} / {@code scale} in model space. */
    public record Part(Display d, Vector3f min, Vector3f scale) {
        /** Turns the part around the model centre. */
        public void pose(Quaternionf q) {
            if (!d.isValid()) return;
            d.setInterpolationDelay(0);
            d.setTransformation(new Transformation(new Quaternionf(q).transform(new Vector3f(min)), new Quaternionf(q),
                    new Vector3f(scale), new Quaternionf()));
        }
    }

    /** Where a flying bomb hit: the ray trace result and its speed then. */
    public interface Landing {
        void at(Location where, RayTraceResult hit, Vector velocity);
    }

    private final GenCorePlugin plugin;

    public BombFx(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ texts

    /** "6s", "5s" then "4.5s" ... "0.1s" (like the COMBAT bar). */
    public static String time(int ticks) {
        long ms = Math.max(0, ticks) * 50L;
        if (ms >= 5000) return ((ms + 999) / 1000) + "s";
        long t = Math.max(1, (ms + 99) / 100);
        return (t / 10) + "." + (t % 10) + "s";
    }

    public String text(String key, Object... ph) {
        return plugin.messages().text(key, ph).replace("\\n", "\n");
    }

    /** Actionbar of the user: "TNT | 3.2s". */
    public void countdown(Player p, Extras.Bomb b, int ticksLeft) {
        if (p == null || !p.isOnline()) return;
        String m = text("bomb-countdown", "name", b.name(), "time", time(ticksLeft));
        if (!m.isBlank()) p.sendActionBar(Text.color(m));
    }

    public TextDisplay label(Location at) {
        return at.getWorld().spawn(at, TextDisplay.class, d -> {
            d.setPersistent(false);
            d.setBillboard(Display.Billboard.CENTER);
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            d.setShadowed(true);
        });
    }

    public void labelText(TextDisplay d, Extras.Bomb b, int ticksLeft) {
        if (d != null && d.isValid()) d.text(Text.color(text("bomb-label", "name", b.name(), "time", time(ticksLeft))));
    }

    /** A text that rises and goes after a second (damage numbers). */
    public void floatText(Location at, String text) {
        if (text == null || text.isBlank() || at.getWorld() == null) return;
        TextDisplay d = label(at);
        d.text(Text.color(text));
        d.setTeleportDuration(20);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (d.isValid()) d.teleport(at.clone().add(0, 0.8, 0));
        }, 1L);
        Bukkit.getScheduler().runTaskLater(plugin, d::remove, 22L);
    }

    /** Durability bar: 6 squares. */
    public static String bar(int left, int max) {
        int n = 6;
        int f = max <= 0 ? 0 : (int) Math.ceil(Math.max(0, left) * n / (double) max);
        f = Math.max(0, Math.min(n, f));
        return "&a" + "■".repeat(f) + "&7" + "□".repeat(n - f);
    }

    // ------------------------------------------------------------------ models

    /** The bomb item itself (its pack model when set). */
    public ItemStack look(Extras.Bomb b) {
        return plugin.items().bomb(b, 1);
    }

    public boolean packModel(Extras.Bomb b) {
        return !b.itemModel().isEmpty();
    }

    public Part blockPart(Location centre, BlockData data, float mx, float my, float mz, float sx, float sy, float sz) {
        BlockDisplay d = centre.getWorld().spawn(centre, BlockDisplay.class, e -> {
            e.setPersistent(false);
            e.setBlock(data);
            e.setTeleportDuration(1);
            e.setInterpolationDuration(1);
        });
        Part p = new Part(d, new Vector3f(mx, my, mz), new Vector3f(sx, sy, sz));
        p.pose(new Quaternionf());
        return p;
    }

    public Part itemPart(Location centre, ItemStack item, float scale, Display.Billboard billboard) {
        ItemDisplay d = centre.getWorld().spawn(centre, ItemDisplay.class, e -> {
            e.setPersistent(false);
            e.setItemStack(item);
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            e.setBillboard(billboard);
            e.setTeleportDuration(1);
            e.setInterpolationDuration(1);
        });
        Part p = new Part(d, new Vector3f(), new Vector3f(scale, scale, scale));
        p.pose(new Quaternionf());
        return p;
    }

    /** Box on a face of a block, model space of the block centre: {@code t*} along the face, {@code n*} outwards. */
    public Part faceBox(Location blockCorner, BlockFace face, BlockData data, float tMin, float tSize, float nStart,
                        float nSize) {
        int[] n = {face.getModX(), face.getModY(), face.getModZ()};
        float[] min = new float[3];
        float[] size = new float[3];
        for (int i = 0; i < 3; i++) {
            if (n[i] == 0) {
                min[i] = tMin;
                size[i] = tSize;
            } else if (n[i] > 0) {
                min[i] = 1f + nStart;
                size[i] = nSize;
            } else {
                min[i] = -nStart - nSize;
                size[i] = nSize;
            }
        }
        Location centre = blockCorner.clone().add(0.5, 0.5, 0.5);
        return blockPart(centre, data, min[0] - 0.5f, min[1] - 0.5f, min[2] - 0.5f, size[0], size[1], size[2]);
    }

    /** Rotation turning {@code from} onto the direction {@code to}. */
    public static Quaternionf towards(Vector3f from, Vector to) {
        Vector3f t = new Vector3f((float) to.getX(), (float) to.getY(), (float) to.getZ());
        if (t.lengthSquared() < 1e-6) return new Quaternionf();
        return new Quaternionf().rotationTo(new Vector3f(from).normalize(), t.normalize());
    }

    public static void remove(List<Part> parts) {
        for (Part p : parts) p.d().remove();
    }

    public static void glow(List<Part> parts, boolean on, Color color) {
        for (Part p : parts) {
            if (!p.d().isValid()) continue;
            p.d().setGlowColorOverride(color);
            p.d().setGlowing(on);
            p.d().setBrightness(on ? new Display.Brightness(15, 15) : null);
        }
    }

    // ------------------------------------------------------------------ sounds, particles

    public void sound(Location at, Extras.Bomb b, String key, String fallback, float volume, float pitch) {
        String s = b == null ? fallback : b.fx("sound." + key, fallback);
        if (s == null || s.isBlank() || at.getWorld() == null) return;
        at.getWorld().playSound(at, s.toLowerCase(Locale.ROOT), SoundCategory.PLAYERS, volume, pitch);
    }

    /** A particle without extra data; the bombs.yml one when it is valid. */
    public void particle(Location at, Extras.Bomb b, String key, Particle fallback, int count, double spread, double speed) {
        Particle pt = fallback;
        String s = b == null ? "" : b.fx("particle." + key, "");
        if (!s.isBlank()) {
            try {
                Particle c = Particle.valueOf(s.trim().toUpperCase(Locale.ROOT));
                if (c.getDataType() == Void.class) pt = c;
            } catch (IllegalArgumentException ignored) {
                // keep the default
            }
        }
        at.getWorld().spawnParticle(pt, at, count, spread, spread, spread, speed);
    }

    public void dust(Location at, Color c, float size) {
        at.getWorld().spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, new Particle.DustOptions(c, size));
    }

    /** Circle of coloured dust (warning of an area). */
    public void ring(Location centre, double r, Color c) {
        int points = (int) Math.max(16, Math.min(120, r * 10));
        for (int i = 0; i < points; i++) {
            double a = Math.PI * 2 * i / points;
            dust(centre.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r), c, 1.3f);
        }
    }

    /** Circle of a plain particle (the blast wave). */
    public void wave(Location centre, double r, Particle pt) {
        int points = (int) Math.max(16, Math.min(80, r * 10));
        for (int i = 0; i < points; i++) {
            double a = Math.PI * 2 * i / points;
            Location l = centre.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r);
            l.getWorld().spawnParticle(pt, l, 1, 0, 0, 0, 0.02);
        }
    }

    /** Outline of a square at height {@code y}. */
    public void square(World w, double minX, double y, double minZ, double size, Color c) {
        for (double d = 0; d <= size; d += 0.5) {
            dust(new Location(w, minX + d, y, minZ), c, 1.5f);
            dust(new Location(w, minX + d, y, minZ + size), c, 1.5f);
            dust(new Location(w, minX, y, minZ + d), c, 1.5f);
            dust(new Location(w, minX + size, y, minZ + d), c, 1.5f);
        }
    }

    /** A small zig-zag lightning made of particles (no fire, no damage). */
    public void bolt(Location from, Location to) {
        Vector step = to.toVector().subtract(from.toVector());
        int n = 12;
        java.util.concurrent.ThreadLocalRandom r = java.util.concurrent.ThreadLocalRandom.current();
        for (int i = 0; i <= n; i++) {
            Location l = from.clone().add(step.clone().multiply(i / (double) n));
            if (i > 0 && i < n) l.add(r.nextDouble(-0.25, 0.25), 0, r.nextDouble(-0.25, 0.25));
            l.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, l, 4, 0.05, 0.05, 0.05, 0);
            l.getWorld().spawnParticle(Particle.END_ROD, l, 1, 0, 0, 0, 0);
        }
    }

    // ------------------------------------------------------------------ flight

    /**
     * A bomb that flies as displays (no snowball): moved every tick, it lands on the first block or living entity /
     * turret hitbox on its way. {@code orient}: model axis turned along the flight (null = no turning).
     */
    public void fly(Player shooter, Location start, Vector velocity, double gravity, List<Part> parts, Vector3f orient,
                    java.util.function.Consumer<Location> trail, Landing landing) {
        Location pos = start.clone();
        Vector v = velocity.clone();
        int[] age = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            World w = pos.getWorld();
            if (w == null || age[0]++ > 140 || parts.stream().anyMatch(p -> !p.d().isValid())) {
                task.cancel();
                remove(parts);
                return;
            }
            double len = v.length();
            if (len > 1e-4) {
                RayTraceResult hit = w.rayTrace(pos, v.clone().normalize(), len, FluidCollisionMode.NEVER, true, 0.2,
                        e -> !e.equals(shooter) && ((e instanceof LivingEntity le && !le.isDead()
                                && !(e instanceof ArmorStand)) || e instanceof Interaction));
                if (hit != null) {
                    task.cancel();
                    Location at = hit.getHitPosition().toLocation(w);
                    for (Part p : parts) p.d().teleport(at);
                    landing.at(at, hit, v.clone());
                    return;
                }
            }
            pos.add(v);
            v.setY(v.getY() - gravity);
            v.multiply(0.99);
            if (pos.getY() < w.getMinHeight()) {
                task.cancel();
                remove(parts);
                return;
            }
            for (Part p : parts) p.d().teleport(pos);
            if (orient != null) {
                Quaternionf q = towards(orient, v);
                for (Part p : parts) p.pose(q);
            }
            if (trail != null) trail.accept(pos.clone());
        }, 1L, 1L);
    }

    /** The direction of a block face as a vector. */
    public static Vector normal(BlockFace f) {
        return f == null ? new Vector(0, 1, 0) : new Vector(f.getModX(), f.getModY(), f.getModZ());
    }
}
