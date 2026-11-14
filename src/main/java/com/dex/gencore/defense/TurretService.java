package com.dex.gencore.defense;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Extras;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.Heads;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import com.dex.gencore.world.Turrets;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Turrets are models, not blocks: a fence display with a textured player head on top and an invisible interaction
 * box to hit them, so players walk through. They shoot real arrows (fire for flamethrowers) at enemies in range
 * and in sight, while their cube still belongs to their clan, PvP is on and defenses work. Main thread.
 */
public final class TurretService {

    private final GenCorePlugin plugin;
    private final NamespacedKey turretKey;
    private final NamespacedKey arrowKey;
    /** hit box entity -> turret position */
    private final Map<UUID, BlockPos> byHitbox = new HashMap<>();
    private long tick;

    public TurretService(GenCorePlugin plugin) {
        this.plugin = plugin;
        this.turretKey = new NamespacedKey(plugin, "turret");
        this.arrowKey = new NamespacedKey(plugin, "turret-arrow");
    }

    private boolean working(Turrets.Turret t) {
        return plugin.rules().active(t.pos(), t.clan()) && plugin.season().pvp() && plugin.season().defenses();
    }

    // ------------------------------------------------------------------ model

    /** Spawns the missing model entities of every turret in a loaded chunk (start-up, chunk loads). */
    public void syncModels() {
        for (Turrets.Turret t : List.copyOf(plugin.turrets().all())) {
            if (t.pos().chunkLoaded()) {
                showModel(t);
                showHologram(t);
            }
        }
    }

    private static boolean alive(UUID id) {
        if (id == null) return false;
        Entity e = Bukkit.getEntity(id);
        return e != null && e.isValid();
    }

    public void showModel(Turrets.Turret t) {
        Extras.Turret type = plugin.items().extras().turret(t.type());
        if (type == null) return;
        if (alive(t.fence()) && alive(t.head()) && alive(t.hitbox())) return;
        removeModel(t);
        World w = Bukkit.getWorld(t.pos().world());
        if (w == null) return;
        Location base = new Location(w, t.pos().x(), t.pos().y(), t.pos().z());
        BlockDisplay fence = w.spawn(base, BlockDisplay.class, d -> {
            d.setPersistent(false);
            d.setBlock(type.fence().createBlockData());
        });
        float s = type.headScale();
        ItemDisplay head = w.spawn(base.clone().add(0.5, 1.25, 0.5), ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setItemStack(Heads.head(type.headTexture(), type.material()));
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.HEAD);
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(s, s, s),
                    new AxisAngle4f()));
            d.setTeleportDuration(3);
        });
        Interaction box = w.spawn(base.clone().add(0.5, 0, 0.5), Interaction.class, i -> {
            i.setPersistent(false);
            i.setInteractionWidth(0.8f);
            i.setInteractionHeight(1.6f);
            i.setResponsive(true);
            i.getPersistentDataContainer().set(turretKey, PersistentDataType.STRING, "1");
        });
        t.model(fence.getUniqueId(), head.getUniqueId(), box.getUniqueId());
        byHitbox.put(box.getUniqueId(), t.pos());
    }

    public void removeModel(Turrets.Turret t) {
        for (UUID id : new UUID[]{t.fence(), t.head(), t.hitbox()}) {
            Entity e = id == null ? null : Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        if (t.hitbox() != null) byHitbox.remove(t.hitbox());
        t.model(null, null, null);
    }

    /** The turret an interaction entity belongs to, {@code null} for other entities. */
    public Turrets.Turret byHitbox(Entity e) {
        if (!(e instanceof Interaction) || !e.getPersistentDataContainer().has(turretKey, PersistentDataType.STRING)) {
            return null;
        }
        BlockPos pos = byHitbox.get(e.getUniqueId());
        Turrets.Turret t = pos == null ? null : plugin.turrets().at(pos);
        if (t == null) e.remove();
        return t;
    }

    /** Upgrade to another tier: new model and health display. */
    public void upgrade(Turrets.Turret t, Extras.Turret next, int health) {
        removeModel(t);
        plugin.turrets().change(t, next.id(), health);
        showModel(t);
        showHologram(t);
    }

    /** Removes the whole turret (model, health display, data). */
    public void destroy(Turrets.Turret t) {
        removeModel(t);
        removeHologram(t);
        plugin.turrets().remove(t.pos());
    }

    // ------------------------------------------------------------------ shooting

    /** Every 5 ticks. */
    public void tick() {
        tick += 5;
        candidates.clear();
        for (Turrets.Turret t : List.copyOf(plugin.turrets().all())) {
            if (!t.pos().chunkLoaded() || tick < t.nextShot()) continue;
            Extras.Turret type = plugin.items().extras().turret(t.type());
            if (type == null || !working(t)) continue;
            Location eye = eye(t);
            if (eye == null) continue;
            List<Player> targets = targets(t, type, eye);
            if (targets.isEmpty()) continue;
            t.nextShot(tick + type.delayTicks());
            face(t, targets.get(0));
            for (Player p : targets) shoot(t, type, eye, p);
        }
    }

    /** Where shots leave: the centre of the head. */
    private static Location eye(Turrets.Turret t) {
        Location c = t.pos().center();
        return c == null ? null : c.add(0, 1.25, 0);
    }

    /** Players turrets may shoot this tick, per world (alive, survival, not in spawn): built once per tick. */
    private final Map<World, List<Player>> candidates = new HashMap<>();

    private List<Player> candidates(World w) {
        return candidates.computeIfAbsent(w, x -> {
            List<Player> out = new ArrayList<>();
            for (Player p : x.getPlayers()) {
                if (p.isDead() || p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) continue;
                if (plugin.rules().inSpawn(com.dex.gencore.util.BlockPos.of(p.getLocation()))) continue;
                out.add(p);
            }
            return out;
        });
    }

    private List<Player> targets(Turrets.Turret t, Extras.Turret type, Location eye) {
        List<Player> out = new ArrayList<>();
        World w = eye.getWorld();
        double r2 = type.range() * type.range();
        for (Player p : candidates(w)) {
            if (p.getLocation().distanceSquared(eye) > r2) continue;
            UUID clan = plugin.clans().clanOf(p.getUniqueId());
            if (clan != null && plugin.clans().friendly(clan, t.clan())) continue;
            Location target = p.getEyeLocation();
            Vector dir = target.toVector().subtract(eye.toVector());
            double dist = dir.length();
            if (dist < 0.1) continue;
            RayTraceResult hit = w.rayTraceBlocks(eye, dir.normalize(), dist, org.bukkit.FluidCollisionMode.NEVER, true);
            if (hit != null && hit.getHitBlock() != null) continue;
            out.add(p);
        }
        out.sort(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(eye)));
        return out.size() > type.targets() ? new ArrayList<>(out.subList(0, type.targets())) : out;
    }

    /** The head turns to the target. */
    private void face(Turrets.Turret t, Player target) {
        Entity head = t.head() == null ? null : Bukkit.getEntity(t.head());
        if (head == null) return;
        Location from = head.getLocation();
        Vector d = target.getEyeLocation().toVector().subtract(from.toVector());
        float yaw = (float) Math.toDegrees(Math.atan2(-d.getX(), d.getZ()));
        float pitch = (float) Math.toDegrees(-Math.atan2(d.getY(), Math.hypot(d.getX(), d.getZ())));
        head.setRotation(yaw, pitch);
    }

    private void shoot(Turrets.Turret t, Extras.Turret type, Location eye, Player p) {
        if (type.flame()) {
            flame(eye, p, type);
            return;
        }
        Location to = p.getEyeLocation().subtract(0, 0.4, 0);
        Vector dir = to.toVector().subtract(eye.toVector());
        double dist = dir.length();
        // arrows fall: aim a little higher on long shots
        dir.setY(dir.getY() + dist * 0.05);
        Location from = eye.clone().add(dir.clone().normalize().multiply(0.6));
        Arrow arrow = eye.getWorld().spawnArrow(from, dir.normalize(), (float) type.arrowSpeed(), 1.0f);
        arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        arrow.setPersistent(false);
        arrow.setCritical(false);
        arrow.getPersistentDataContainer().set(arrowKey, PersistentDataType.STRING,
                t.clan() + "|" + type.damage());
        eye.getWorld().playSound(eye, Sound.ENTITY_ARROW_SHOOT, 0.7f, 1.1f);
    }

    private void flame(Location eye, Player p, Extras.Turret type) {
        Location to = p.getEyeLocation().subtract(0, 0.3, 0);
        Vector step = to.toVector().subtract(eye.toVector());
        double len = step.length();
        step.normalize().multiply(0.5);
        Location at = eye.clone();
        for (double d = 0; d < len; d += 0.5) {
            eye.getWorld().spawnParticle(Particle.FLAME, at, 2, 0.05, 0.05, 0.05, 0.01);
            at.add(step);
        }
        eye.getWorld().playSound(eye, Sound.ITEM_FIRECHARGE_USE, 0.6f, 1.2f);
        p.damage(type.damage());
        p.setFireTicks(Math.max(p.getFireTicks(), 60));
    }

    /** {clan, damage} of a turret arrow, {@code null} for other arrows. */
    public String[] arrowData(Entity arrow) {
        String v = arrow.getPersistentDataContainer().get(arrowKey, PersistentDataType.STRING);
        return v == null ? null : v.split("\\|", 2);
    }

    // ------------------------------------------------------------------ health

    /** Damages a turret; shows its health; removes it when destroyed. */
    public void damage(Turrets.Turret t, int amount, Player by) {
        Extras.Turret type = plugin.items().extras().turret(t.type());
        int left = plugin.turrets().damage(t, amount);
        Location c = eye(t);
        if (c != null) c.getWorld().spawnParticle(Particle.DAMAGE_INDICATOR, c, 4, 0.2, 0.2, 0.2, 0);
        if (left <= 0) {
            removeModel(t);
            removeHologram(t);
            if (c != null) {
                c.getWorld().spawnParticle(Particle.EXPLOSION, c, 1);
                c.getWorld().playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.4f);
            }
            if (by != null) plugin.messages().send(by, "turret-destroyed", "name", type == null ? t.type() : type.name());
            return;
        }
        if (by != null && type != null) {
            by.sendActionBar(Text.color(Text.fill(plugin.settings().protectionActionbar(), "name", type.name(),
                    "hits", Numbers.grouped(left), "max", Numbers.grouped(type.health()))));
        }
        showHologram(t);
    }

    /** Health floating over each turret. */
    public void syncHolograms() {
        syncModels();
    }

    private void showHologram(Turrets.Turret t) {
        Extras.Turret type = plugin.items().extras().turret(t.type());
        if (type == null) return;
        String text = Text.fill(plugin.gui().str("turret-hologram", "%name%\n&c%health% ❤"),
                "name", type.name(), "health", Numbers.grouped(t.health()), "max", Numbers.grouped(type.health()));
        Entity e = t.hologram() == null ? null : Bukkit.getEntity(t.hologram());
        if (e instanceof TextDisplay td && td.isValid()) {
            td.text(Text.color(text));
            return;
        }
        Location at = t.pos().center();
        if (at == null) return;
        at.add(0, 1.85, 0);
        TextDisplay td = at.getWorld().spawn(at, TextDisplay.class, d -> {
            d.setPersistent(false);
            d.setBillboard(Display.Billboard.CENTER);
            d.text(Text.color(text));
        });
        t.hologram(td.getUniqueId());
    }

    public void removeHologram(Turrets.Turret t) {
        Entity e = t.hologram() == null ? null : Bukkit.getEntity(t.hologram());
        if (e != null) e.remove();
        t.hologram(null);
    }

    /** Plugin disable / map reset: every model and display goes. */
    public void removeAllHolograms() {
        for (Turrets.Turret t : plugin.turrets().all()) {
            removeHologram(t);
            removeModel(t);
        }
        byHitbox.clear();
    }
}
