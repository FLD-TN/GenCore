package com.dex.gencore.world;

import com.dex.gencore.storage.Database;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Placed turrets and their health. Main thread. */
public final class Turrets {

    public static final class Turret {
        private final BlockPos pos;
        private String type;
        private int health;
        private final UUID clan;
        private final UUID owner;
        long nextShot;
        UUID hologram;
        /** model entities that stand still / turn to the target / recoil on shots (barrels + muzzles) */
        List<UUID> fixed = List.of();
        List<UUID> turning = List.of();
        List<UUID> barrels = List.of();
        UUID hitbox;
        /** where the head looks (idle sweep goes on from here) */
        float yaw;
        float pitch;

        Turret(BlockPos pos, String type, int health, UUID clan, UUID owner) {
            this.pos = pos;
            this.type = type;
            this.health = health;
            this.clan = clan;
            this.owner = owner;
        }

        public BlockPos pos() {
            return pos;
        }

        public String type() {
            return type;
        }

        public int health() {
            return health;
        }

        public UUID clan() {
            return clan;
        }

        public UUID owner() {
            return owner;
        }

        /** Tick of the next shot (turret service clock). */
        public long nextShot() {
            return nextShot;
        }

        public void nextShot(long tick) {
            this.nextShot = tick;
        }

        /** Model entities ({@code null} / empty when not spawned). */
        public List<UUID> fixedParts() {
            return fixed;
        }

        public List<UUID> turningParts() {
            return turning;
        }

        public List<UUID> barrelParts() {
            return barrels;
        }

        public UUID hitbox() {
            return hitbox;
        }

        public void model(List<UUID> fixed, List<UUID> turning, List<UUID> barrels, UUID hitbox) {
            this.fixed = fixed == null ? List.of() : List.copyOf(fixed);
            this.turning = turning == null ? List.of() : List.copyOf(turning);
            this.barrels = barrels == null ? List.of() : List.copyOf(barrels);
            this.hitbox = hitbox;
        }

        public float yaw() {
            return yaw;
        }

        public float pitch() {
            return pitch;
        }

        public void look(float yaw, float pitch) {
            this.yaw = yaw;
            this.pitch = pitch;
        }

        /** Health display entity, {@code null} when not shown. */
        public UUID hologram() {
            return hologram;
        }

        public void hologram(UUID id) {
            this.hologram = id;
        }
    }

    private final Database db;
    private final Map<BlockPos, Turret> byPos = new HashMap<>();

    public Turrets(Database db) {
        this.db = db;
    }

    public void load(List<Database.TurretRow> rows) {
        for (Database.TurretRow r : rows) byPos.put(r.pos(), new Turret(r.pos(), r.type(), r.health(), r.clan(), r.owner()));
    }

    public Turret at(BlockPos pos) {
        return byPos.get(pos);
    }

    public Collection<Turret> all() {
        return byPos.values();
    }

    public List<Turret> in(CubePos cube) {
        List<Turret> out = new ArrayList<>();
        for (Turret t : byPos.values()) if (cube.contains(t.pos())) out.add(t);
        return out;
    }

    public Turret add(BlockPos pos, String type, int health, UUID clan, UUID owner) {
        Turret t = new Turret(pos, type, health, clan, owner);
        byPos.put(pos, t);
        if (db != null) db.saveTurret(new Database.TurretRow(pos, type, health, clan, owner));
        return t;
    }

    public Turret remove(BlockPos pos) {
        Turret t = byPos.remove(pos);
        if (t != null && db != null) db.deleteTurret(pos);
        return t;
    }

    /** Upgrade: another type and health, saved. */
    public void change(Turret t, String type, int health) {
        // owner 01/12/2026 (dupe fix): a turret picked up / destroyed meanwhile is never written back
        if (byPos.get(t.pos) != t) return;
        t.type = type;
        t.health = health;
        if (db != null) db.saveTurret(new Database.TurretRow(t.pos, t.type, t.health, t.clan, t.owner));
    }

    /** Damage; returns the health left (0 = destroyed and removed). */
    public int damage(Turret t, int amount) {
        t.health = Math.max(0, t.health - Math.max(0, amount));
        if (t.health == 0) remove(t.pos());
        else if (db != null) db.saveTurret(new Database.TurretRow(t.pos, t.type, t.health, t.clan, t.owner));
        return t.health;
    }

    public void clear() {
        byPos.clear();
    }
}
