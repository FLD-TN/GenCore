package com.dex.gencore.defense;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Extras;
import com.dex.gencore.util.BlockPos;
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
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Turrets are models, not blocks: a turret built from block displays ({@link TurretModel}: base, pillar and a
 * turning head with barrels) and an invisible interaction box to hit them, so players walk through. They shoot real arrows (fire for flamethrowers) at enemies in range
 * and in sight, while their cube still belongs to their clan, PvP is on and defenses work. Main thread.
 */
public final class TurretService {

    private final GenCorePlugin plugin;
    private final NamespacedKey turretKey;
    private final NamespacedKey arrowKey;
    /** hit box entity -> turret position */
    private final Map<UUID, BlockPos> byHitbox = new HashMap<>();
    /** barrels kicked back that still have to slide forward */
    private final java.util.Set<UUID> recoiling = new java.util.HashSet<>();
    private final TurretModel model;
    private long tick;

    public TurretService(GenCorePlugin plugin) {
        this.plugin = plugin;
        this.turretKey = new NamespacedKey(plugin, "turret");
        this.arrowKey = new NamespacedKey(plugin, "turret-arrow");
        this.model = new TurretModel(plugin.getLogger());
    }

    private boolean working(Turrets.Turret t) {
        // wherever it stands and whether its cube still has a core (owner 19/11/2026)
        return plugin.season().pvp() && plugin.season().defenses();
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
        // every 6th sync (the sync runs every 5 seconds)
        if (++cleanTick % 6 == 1) {
            int n = removeGhosts();
            if (n > 0) plugin.getLogger().info("Removed " + n + " turret model part(s) no turret owned");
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
        if (modelAlive(t)) return;
        removeModel(t);
        World w = Bukkit.getWorld(t.pos().world());
        if (w == null) return;
        Location base = new Location(w, t.pos().x(), t.pos().y(), t.pos().z());
        TurretModel.Spawned parts = model.spawn(type, base, t.yaw(), t.pitch());
        float s = type.model().scale();
        Interaction box = w.spawn(base.clone().add(0.5, 0, 0.5), Interaction.class, i -> {
            i.setPersistent(false);
            i.setInteractionWidth(0.9f * Math.max(1f, s));
            i.setInteractionHeight(1.6f * s);
            i.setResponsive(true);
            i.getPersistentDataContainer().set(turretKey, PersistentDataType.STRING, "1");
        });
        t.model(parts.fixed(), parts.turning(), parts.barrels(), box.getUniqueId());
        byHitbox.put(box.getUniqueId(), t.pos());
        for (UUID id : parts.fixed()) tag(id);
        for (UUID id : parts.turning()) tag(id);
    }

    /** Marks a model / health display entity as a turret part (ghost clean-up finds parts nobody owns). */
    private void tag(UUID id) {
        Entity e = id == null ? null : Bukkit.getEntity(id);
        if (e != null) e.getPersistentDataContainer().set(turretKey, PersistentDataType.STRING, "1");
    }

    private int cleanTick;

    /**
     * Turret entities no turret owns any more (a plugin reload, an error half way through a spawn...) would stay as a
     * picture in the air that nothing can hit or break: they are removed. Runs with the model sync, every 30 seconds.
     */
    public int removeGhosts() {
        java.util.Set<UUID> known = new java.util.HashSet<>();
        for (Turrets.Turret t : plugin.turrets().all()) {
            known.addAll(t.fixedParts());
            known.addAll(t.turningParts());
            if (t.hitbox() != null) known.add(t.hitbox());
            if (t.hologram() != null) known.add(t.hologram());
        }
        int removed = 0;
        for (World w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntitiesByClasses(Display.class, Interaction.class)) {
                if (!e.getPersistentDataContainer().has(turretKey, PersistentDataType.STRING)) continue;
                if (known.contains(e.getUniqueId())) continue;
                e.remove();
                removed++;
            }
        }
        return removed;
    }

    private static boolean modelAlive(Turrets.Turret t) {
        if (!alive(t.hitbox()) || t.turningParts().isEmpty()) return false;
        for (UUID id : t.fixedParts()) if (!alive(id)) return false;
        for (UUID id : t.turningParts()) if (!alive(id)) return false;
        return true;
    }

    public void removeModel(Turrets.Turret t) {
        List<UUID> ids = new ArrayList<>(t.fixedParts());
        ids.addAll(t.turningParts());
        ids.add(t.hitbox());
        for (UUID id : ids) {
            Entity e = id == null ? null : Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        for (UUID id : t.barrelParts()) recoiling.remove(id);
        if (t.hitbox() != null) byHitbox.remove(t.hitbox());
        t.model(null, null, null, null);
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
            Location eye = eye(t, type);
            if (eye == null) continue;
            List<Player> targets = targets(t, type, eye);
            if (targets.isEmpty()) {
                idle(t);
                continue;
            }
            t.nextShot(tick + type.delayTicks());
            face(t, targets.get(0), eye);
            for (Player p : targets) shoot(t, type, eye, p);
            recoil(t, type);
        }
    }

    /** Where shots leave: the centre of the head. */
    private Location eye(Turrets.Turret t) {
        return eye(t, plugin.items().extras().turret(t.type()));
    }

    private static Location eye(Turrets.Turret t, Extras.Turret type) {
        Location c = t.pos().center();
        float s = type == null ? 1f : type.model().scale();
        return c == null ? null : c.add(0, TurretModel.PIVOT_Y * s - 0.5, 0);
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
    private void face(Turrets.Turret t, Player target, Location eye) {
        Vector d = target.getEyeLocation().toVector().subtract(eye.toVector());
        float yaw = (float) Math.toDegrees(Math.atan2(-d.getX(), d.getZ()));
        float pitch = (float) Math.toDegrees(-Math.atan2(d.getY(), Math.hypot(d.getX(), d.getZ())));
        turn(t, yaw, Math.max(-50f, Math.min(50f, pitch)));
    }

    /** No one in range: the head sweeps slowly around ({@code turrets.idle-turn-degrees} every 5 ticks). */
    private void idle(Turrets.Turret t) {
        double step = plugin.cfg().num("turrets.idle-turn-degrees", 4);
        if (step <= 0) return;
        float yaw = (float) ((t.yaw() + step) % 360);
        turn(t, yaw, t.pitch() * 0.5f);
    }

    private static void turn(Turrets.Turret t, float yaw, float pitch) {
        t.look(yaw, pitch);
        for (UUID id : t.turningParts()) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) e.setRotation(yaw, pitch);
        }
    }

    /** Barrels kick back and slide forward again. */
    private void recoil(Turrets.Turret t, Extras.Turret type) {
        float dz = TurretModel.RECOIL * type.model().scale();
        List<Entity> kicked = new ArrayList<>();
        for (UUID id : t.barrelParts()) {
            if (!recoiling.add(id)) continue;
            Entity e = Bukkit.getEntity(id);
            if (e == null) {
                recoiling.remove(id);
                continue;
            }
            TurretModel.slide(e, -dz, 1);
            kicked.add(e);
        }
        if (kicked.isEmpty()) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (Entity e : kicked) {
                if (recoiling.remove(e.getUniqueId())) TurretModel.slide(e, dz, 3);
            }
        }, 2L);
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
        Location from = eye.clone().add(dir.clone().normalize().multiply(0.95));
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

    /**
     * Health a hit takes off a turret: only swords (turrets.hit-damage-sword, 10) and axes (hit-damage-axe, 20), and
     * only a charged swing (turrets.min-charge, at least half the attack bar): no spam clicking a turret down.
     */
    public int hitDamage(Player p) {
        if (p.getAttackCooldown() < (float) plugin.cfg().num("turrets.min-charge", 0.5)) return 0;
        String m = p.getInventory().getItemInMainHand().getType().name();
        if (m.endsWith("_SWORD")) return Math.max(0, plugin.cfg().integer("turrets.hit-damage-sword", 10));
        if (m.endsWith("_AXE") && !m.endsWith("PICKAXE")) return Math.max(0, plugin.cfg().integer("turrets.hit-damage-axe", 20));
        return 0;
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
        at.add(0, 2.0 * type.model().scale() - 0.5, 0);
        TextDisplay td = at.getWorld().spawn(at, TextDisplay.class, d -> {
            d.setPersistent(false);
            d.getPersistentDataContainer().set(turretKey, PersistentDataType.STRING, "1");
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
