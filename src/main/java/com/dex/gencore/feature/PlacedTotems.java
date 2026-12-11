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

    /**
     * A placed totem. The head and label are not saved with the chunk (no leftovers after a crash), so the server
     * drops them when the chunk unloads (everyone walked away / logged out): the tick draws them again once the chunk
     * is loaded (the totem itself and its buff never stopped).
     */
    private static final class Active {
        final UUID owner;
        final String type;
        final Location at;
        final long until;
        UUID head;
        UUID label;

        Active(UUID owner, String type, Location at, long until) {
            this.owner = owner;
            this.type = type;
            this.at = at;
            this.until = until;
        }

        UUID owner() {
            return owner;
        }

        String type() {
            return type;
        }

        Location at() {
            return at;
        }

        long until() {
            return until;
        }

        UUID head() {
            return head;
        }

        UUID label() {
            return label;
        }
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
        return place(p, t, clicked, face, t.durationSeconds());
    }

    /** {@code seconds}: how long this Buff lasts (an item may carry its own minutes). */
    public boolean place(Player p, Extras.Totem t, Block clicked, BlockFace face, int seconds) {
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
        // owner 11/12/2026: buffs go in any cube (other teams' too); only the Money Buff stays in the own team's
        // cubes or unclaimed ones (it multiplies the drops of the gens in that cube, and one per cube)
        var rel = plugin.rules().relation(p.getUniqueId(), pos);
        if (t.moneyMultiplier() > 0 && (rel == com.dex.gencore.world.Rules.Relation.ALLY
                || rel == com.dex.gencore.world.Rules.Relation.OUTSIDER)) {
            plugin.messages().send(p, "totem-not-here", "clan", plugin.clans().name(plugin.cubes().owner(pos)));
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
        // owner 22/11/2026: one Money Totem per cube; any spot may be inside at most 2 effect totems (buff or debuff,
        // anyone's): areas may touch and overlap, but never 3 on the same spot
        if (t.moneyMultiplier() > 0) {
            var cube = pos.cube();
            for (Active a : active) {
                Extras.Totem o = plugin.items().extras().totem(a.type());
                if (o != null && o.moneyMultiplier() > 0 && BlockPos.of(a.at().getBlock()).cube().equals(cube)) {
                    plugin.messages().send(p, "totem-money-cube");
                    return false;
                }
            }
        } else if (t.radius() > 0 && crowded(loc, t.radius())) {
            plugin.messages().send(p, "totem-crowded");
            return false;
        }
        long until = System.currentTimeMillis() + seconds * 1000L;
        Active a = new Active(p.getUniqueId(), t.id(), loc, until);
        draw(a, t);
        active.add(a);
        save();
        loc.getWorld().playSound(loc, Sound.ITEM_TOTEM_USE, 0.6f, 1.4f);
        loc.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, loc.clone().add(0, 1, 0), 40, 0.4, 0.6, 0.4, 0.2);
        plugin.messages().send(p, "totem-placed", "name", t.name(), "time", WeekClock.duration(seconds * 1000L));
        return true;
    }

    /** Spawns the head and label of a totem (any old ones of it are removed first). */
    private void draw(Active a, Extras.Totem t) {
        remove(a);
        UUID owner = a.owner();
        Location loc = a.at();
        long until = a.until();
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
        a.head = d.getUniqueId();
        a.label = label.getUniqueId();
    }

    /** Effect area of a totem, as {@link #apply} uses it: square of half side r, 16 blocks up and down. */
    private static double[] area(Location c, double r) {
        return new double[] {c.getX() - r, c.getX() + r, c.getY() - 16, c.getY() + 16, c.getZ() - r, c.getZ() + r};
    }

    /** Shared part of the areas (null when they only touch or are apart). */
    private static double[] overlap(double[] a, double[] b) {
        double[] o = new double[6];
        for (int i = 0; i < 6; i += 2) {
            o[i] = Math.max(a[i], b[i]);
            o[i + 1] = Math.min(a[i + 1], b[i + 1]);
            if (o[i] >= o[i + 1]) return null;
        }
        return o;
    }

    /** True when a new area at loc would make some spot be inside 3 effect totems. */
    private boolean crowded(Location loc, double r) {
        double[] mine = area(loc, r);
        List<double[]> near = new ArrayList<>();
        for (Active a : active) {
            Extras.Totem o = plugin.items().extras().totem(a.type());
            if (o == null || o.moneyMultiplier() > 0 || o.radius() <= 0 || a.at().getWorld() != loc.getWorld()) continue;
            double[] shared = overlap(mine, area(a.at(), o.radius()));
            if (shared != null) near.add(shared);
        }
        for (int i = 0; i < near.size(); i++) {
            for (int j = i + 1; j < near.size(); j++) {
                if (overlap(near.get(i), near.get(j)) != null) return true;
            }
        }
        return false;
    }

    private static boolean chunkLoaded(Location l) {
        return l.getWorld() != null && l.getWorld().isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4);
    }

    /**
     * "X's Mining Totem" over "Còn lại: 25 phút 10 giây". A \n written in gui.yml inside single quotes stays two characters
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
            // chunk back after an unload (or after a restart): the head / label went with it, draw them again
            if (chunkLoaded(a.at()) && (a.head() == null || Bukkit.getEntity(a.head()) == null
                    || a.label() == null || Bukkit.getEntity(a.label()) == null)) {
                draw(a, t);
            }
            Entity head = a.head() == null ? null : Bukkit.getEntity(a.head());
            if (head != null) {
                head.setRotation((tick * 9) % 360, 0);
            }
            if (a.label() != null && Bukkit.getEntity(a.label()) instanceof TextDisplay td) td.text(Text.color(labelText(a.owner(), t, a.until())));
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
                // owner 06/12/2026: never on players with /pvp off or new player protection
                case ENEMIES -> !friend && plugin.season().pvp() && !plugin.rules().inSpawn(BlockPos.of(l))
                        && !shielded(p);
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
        Entity h = a.head() == null ? null : Bukkit.getEntity(a.head());
        if (h != null) h.remove();
        Entity l = a.label() == null ? null : Bukkit.getEntity(a.label());
        if (l != null) l.remove();
        a.head = null;
        a.label = null;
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
                // drawn by the tick once its chunk is loaded
                active.add(new Active(UUID.fromString(y.getString(k + ".owner", "")), t.id(), loc, until));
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

    /** /pvp off or new player protection (GenCombat): enemy totem debuffs skip this player. */
    private static boolean shielded(Player p) {
        com.dex.gencore.api.CombatProvider cp = com.dex.gencore.api.GenMenuApi.combatProvider();
        return cp != null && (cp.pvpOff(p) || cp.newbieLeft(p.getUniqueId()) > 0);
    }
}
