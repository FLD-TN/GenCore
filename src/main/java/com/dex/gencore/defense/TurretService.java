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
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Turrets shoot enemies (not the clan, not allies) in range with line of sight, while their cube still belongs to
 * their clan, PvP is on and defenses work (not End of the Week). Main thread, every 5 ticks.
 */
public final class TurretService {

    private final GenCorePlugin plugin;
    private long tick;

    public TurretService(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private boolean working(Turrets.Turret t) {
        return plugin.rules().active(t.pos(), t.clan()) && plugin.season().pvp() && plugin.season().defenses();
    }

    /** Every 5 ticks. */
    public void tick() {
        tick += 5;
        for (Turrets.Turret t : List.copyOf(plugin.turrets().all())) {
            if (!t.pos().chunkLoaded() || tick < t.nextShot()) continue;
            Extras.Turret type = plugin.items().extras().turret(t.type());
            if (type == null || !working(t)) continue;
            Location eye = t.pos().center();
            if (eye == null) continue;
            eye.add(0, 0.6, 0);
            List<Player> targets = targets(t, type, eye);
            if (targets.isEmpty()) continue;
            t.nextShot(tick + type.delayTicks());
            for (Player p : targets) shoot(t, type, eye, p);
        }
    }

    private List<Player> targets(Turrets.Turret t, Extras.Turret type, Location eye) {
        List<Player> out = new ArrayList<>();
        World w = eye.getWorld();
        double r2 = type.range() * type.range();
        for (Player p : w.getPlayers()) {
            if (p.isDead() || p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) continue;
            if (p.getLocation().distanceSquared(eye) > r2) continue;
            UUID clan = plugin.clans().clanOf(p.getUniqueId());
            if (clan != null && plugin.clans().friendly(clan, t.clan())) continue;
            Location target = p.getEyeLocation();
            Vector dir = target.toVector().subtract(eye.toVector());
            double dist = dir.length();
            if (dist < 0.1) continue;
            RayTraceResult hit = w.rayTraceBlocks(eye, dir.normalize(), dist, org.bukkit.FluidCollisionMode.NEVER, true);
            if (hit != null && hit.getHitBlock() != null && !BlockPos.of(hit.getHitBlock()).equals(t.pos())) continue;
            out.add(p);
        }
        out.sort(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(eye)));
        return out.size() > type.targets() ? new ArrayList<>(out.subList(0, type.targets())) : out;
    }

    private void shoot(Turrets.Turret t, Extras.Turret type, Location eye, Player p) {
        Location to = p.getEyeLocation().subtract(0, 0.3, 0);
        Vector step = to.toVector().subtract(eye.toVector());
        double len = step.length();
        step.normalize().multiply(0.5);
        Location at = eye.clone();
        Particle particle = type.flame() ? Particle.FLAME : Particle.CRIT;
        for (double d = 0; d < len; d += 0.5) {
            eye.getWorld().spawnParticle(particle, at, 1, 0, 0, 0, 0);
            at.add(step);
        }
        eye.getWorld().playSound(eye, type.flame() ? Sound.ITEM_FIRECHARGE_USE : Sound.ENTITY_ARROW_SHOOT, 0.6f, 1.2f);
        p.damage(type.damage());
        if (type.flame()) p.setFireTicks(Math.max(p.getFireTicks(), 60));
    }

    // ------------------------------------------------------------------ health

    /** Damages a turret; shows its health; removes the block when it is destroyed. */
    public void damage(Turrets.Turret t, int amount, Player by) {
        Extras.Turret type = plugin.items().extras().turret(t.type());
        int left = plugin.turrets().damage(t, amount);
        Location c = t.pos().center();
        if (c != null) c.getWorld().spawnParticle(Particle.DAMAGE_INDICATOR, c.add(0, 0.6, 0), 4, 0.2, 0.2, 0.2, 0);
        if (left <= 0) {
            Block b = t.pos().block();
            if (b != null) b.setType(org.bukkit.Material.AIR);
            removeHologram(t);
            if (c != null) c.getWorld().playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.4f);
            if (by != null) plugin.messages().send(by, "turret-destroyed", "name", type == null ? t.type() : type.name());
            return;
        }
        if (by != null && type != null) {
            by.sendActionBar(Text.color(Text.fill(plugin.settings().protectionActionbar(), "name", type.name(),
                    "hits", Numbers.grouped(left), "max", Numbers.grouped(type.health()))));
        }
        showHologram(t);
    }

    /** Health floating over each turret (every few seconds, loaded chunks only). */
    public void syncHolograms() {
        for (Turrets.Turret t : List.copyOf(plugin.turrets().all())) {
            if (t.pos().chunkLoaded()) showHologram(t);
        }
    }

    private void showHologram(Turrets.Turret t) {
        Extras.Turret type = plugin.items().extras().turret(t.type());
        if (type == null) return;
        String text = Text.fill(plugin.gui().str("turret-hologram", "%name% &c%health%&7/&c%max% ❤"),
                "name", type.name(), "health", Numbers.grouped(t.health()), "max", Numbers.grouped(type.health()));
        UUID id = t.hologram();
        Entity e = id == null ? null : Bukkit.getEntity(id);
        if (e instanceof TextDisplay td && td.isValid()) {
            td.text(Text.color(text));
            return;
        }
        Location at = t.pos().center();
        if (at == null) return;
        at.add(0, 0.9, 0);
        TextDisplay td = at.getWorld().spawn(at, TextDisplay.class, d -> {
            d.setPersistent(false);
            d.setBillboard(Display.Billboard.CENTER);
            d.text(Text.color(text));
        });
        t.hologram(td.getUniqueId());
    }

    public void removeHologram(Turrets.Turret t) {
        UUID id = t.hologram();
        Entity e = id == null ? null : Bukkit.getEntity(id);
        if (e != null) e.remove();
        t.hologram(null);
    }

    public void removeAllHolograms() {
        for (Turrets.Turret t : plugin.turrets().all()) removeHologram(t);
    }
}
