package com.dex.gencore.defense;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Extras;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.storage.Database;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;
import com.dex.gencore.world.Beacons;
import com.dex.gencore.world.Cubes;
import com.dex.gencore.world.Protections;
import com.dex.gencore.world.Turrets;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Raid tools from crates and lootboxes. Every block they touch follows the raid rules of its cube (peace, shields,
 * spawn); generators are never hurt by bombs, they are taken with pickaxes once the core is gone.
 */
public final class BombService {

    /** {@code until}: the mine disappears then (Pika: armed for 30 seconds). */
    public record Mine(BlockPos pos, String type, UUID clan, UUID owner, long until) {
    }

    private final GenCorePlugin plugin;
    private final NamespacedKey bombKey;
    private final NamespacedKey ownerKey;
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Map<BlockPos, Mine> mines = new HashMap<>();

    public BombService(GenCorePlugin plugin) {
        this.plugin = plugin;
        this.bombKey = new NamespacedKey(plugin, "bomb");
        this.ownerKey = new NamespacedKey(plugin, "bomb-owner");
        // landmines: enemies close by set them off, they disappear when their time is up
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickMines, 20L, 5L);
    }

    private long armedMs(String type) {
        Extras.Bomb b = plugin.items().extras().bomb(type);
        return b == null ? 30_000L : Math.max(1, b.fuseTicks() / 20) * 1000L;
    }

    /** Mines saved before a restart are armed again for their full time. */
    public void loadMines(List<Database.MineRow> rows) {
        long now = System.currentTimeMillis();
        for (Database.MineRow r : rows) {
            mines.put(r.pos(), new Mine(r.pos(), r.type(), r.clan(), r.owner(), now + armedMs(r.type())));
        }
    }

    private void tickMines() {
        if (mines.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Mine m : List.copyOf(mines.values())) {
            // never load chunks for this
            Block block = m.pos().chunkLoaded() ? m.pos().block() : null;
            if (now >= m.until()) {
                mines.remove(m.pos());
                if (plugin.db() != null) plugin.db().deleteMine(m.pos());
                if (block != null && block.getType().name().endsWith("_PRESSURE_PLATE")) block.setType(Material.AIR, false);
                continue;
            }
            if (block == null) continue;
            Extras.Bomb b = plugin.items().extras().bomb(m.type());
            double r = b == null ? 2 : Math.max(0.5, b.radius());
            Location c = block.getLocation().add(0.5, 0.2, 0.5);
            for (Player p : block.getWorld().getPlayers()) {
                if (p.getLocation().distanceSquared(c) > r * r || !enemyOfMine(p, m)) continue;
                explode(m, block);
                break;
            }
        }
    }

    private boolean enemyOfMine(Player p, Mine m) {
        if (p.isDead() || p.getGameMode() == org.bukkit.GameMode.CREATIVE
                || p.getGameMode() == org.bukkit.GameMode.SPECTATOR || p.getUniqueId().equals(m.owner())) return false;
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        return clan == null || !plugin.clans().friendly(clan, m.clan());
    }

    /** The mine goes off: enemies in its radius take up to its damage (less further away). */
    private void explode(Mine m, Block block) {
        Extras.Bomb b = plugin.items().extras().bomb(m.type());
        mines.remove(m.pos());
        if (plugin.db() != null) plugin.db().deleteMine(m.pos());
        block.setType(Material.AIR);
        Location c = block.getLocation().add(0.5, 0.2, 0.5);
        c.getWorld().spawnParticle(Particle.EXPLOSION, c, 2);
        c.getWorld().playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.2f);
        Player owner = Bukkit.getPlayer(m.owner());
        double r = b == null ? 2 : Math.max(0.5, b.radius());
        double dmg = b == null ? 6 : b.damage();
        for (Player p : block.getWorld().getPlayers()) {
            double d = p.getLocation().distance(c);
            if (d > r || !enemyOfMine(p, m)) continue;
            if (owner != null && !com.dex.gencore.api.GenMenuApi.pvpAllowed(owner, p)) continue;
            p.damage(dmg * (1 - 0.5 * d / r), owner);
        }
    }

    /** Placing a landmine starts its cooldown (the block place took the item). */
    public void startCooldown(Player p, Extras.Bomb b) {
        cooldowns.put(p.getUniqueId() + ":" + b.id(), System.currentTimeMillis() + b.cooldownSeconds() * 1000L);
        plugin.stats().add(p.getUniqueId(), "bombs-thrown", 1);
        plugin.stats().add(p.getUniqueId(), "bombs-thrown." + b.kind().name().toLowerCase(java.util.Locale.ROOT), 1);
    }

    public Mine mineAt(BlockPos p) {
        return mines.get(p);
    }

    public void clearMines() {
        mines.clear();
    }

    // ------------------------------------------------------------------ checks

    /** Cooldown, world and spawn checks before a bomb is used; true = go on. */
    public boolean ready(Player p, Extras.Bomb b, Location where) {
        if (!plugin.rules().isBaseWorld(where.getWorld().getName())) {
            plugin.messages().send(p, "only-base-world");
            return false;
        }
        if (plugin.rules().inSpawn(BlockPos.of(where), plugin.settings().spawnBuffer())) {
            plugin.messages().send(p, "item-not-here");
            return false;
        }
        String phaseBlock = plugin.raidGate().blocked(null);
        if (phaseBlock != null && b.kind() != Extras.BombKind.LANDMINE) {
            plugin.raidGate().allow(p, null);
            return false;
        }
        String key = p.getUniqueId() + ":" + b.id();
        long now = System.currentTimeMillis();
        Long until = cooldowns.get(key);
        if (until != null && until > now) {
            plugin.messages().send(p, "cooldown", "seconds", (until - now + 999) / 1000);
            plugin.sounds().error(p);
            return false;
        }
        // the cooldown starts when the bomb is really used (consume), not when a use was refused
        cooldowns.values().removeIf(u -> u <= now);
        return true;
    }

    private void consume(Player p, Extras.Bomb b) {
        cooldowns.put(p.getUniqueId() + ":" + b.id(), System.currentTimeMillis() + b.cooldownSeconds() * 1000L);
        ItemStack hand = p.getInventory().getItemInMainHand();
        hand.setAmount(hand.getAmount() - 1);
        // Profile > Usable Items
        plugin.stats().add(p.getUniqueId(), "bombs-thrown", 1);
        plugin.stats().add(p.getUniqueId(), "bombs-thrown." + b.kind().name().toLowerCase(java.util.Locale.ROOT), 1);
    }

    private boolean friendly(UUID bomber, UUID clan) {
        UUID mine = bomber == null ? null : plugin.clans().clanOf(bomber);
        return mine != null && clan != null && plugin.clans().friendly(mine, clan);
    }

    // ------------------------------------------------------------------ block damage

    /**
     * Damages blocks in a sphere: protection blocks lose {@code damage} hits (destroyed during End of the Week),
     * cores and beacons break, normal blocks break when {@code normal}. Cubes of the bomber's clan / allies,
     * shielded cubes, spawn and generators are skipped.
     */
    public void blast(UUID bomber, String bomberName, Location center, double radius, int damage, boolean normal) {
        World w = center.getWorld();
        int r = (int) Math.ceil(radius);
        double r2 = radius * radius;
        Player online = bomber == null ? null : Bukkit.getPlayer(bomber);
        Map<CubePos, Boolean> allowed = new HashMap<>();
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dy * dy + dz * dz > r2 + 0.01) continue;
                    Block b = w.getBlockAt(center.getBlockX() + dx, center.getBlockY() + dy, center.getBlockZ() + dz);
                    if (b.getType().isAir()) continue;
                    hitBlock(b, bomber, bomberName, online, damage, normal, allowed);
                }
            }
        }
        w.spawnParticle(Particle.EXPLOSION_EMITTER, center, 1);
        w.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.9f);
    }

    /** Applies bomb damage to one block; returns true when the block is gone. */
    boolean hitBlock(Block b, UUID bomber, String bomberName, Player online, int damage, boolean normal,
                     Map<CubePos, Boolean> allowed) {
        BlockPos pos = BlockPos.of(b);
        if (plugin.rules().noBuild(pos)) return false;
        if (b.getType().getHardness() < 0) return false;
        UUID owner = plugin.cubes().owner(pos);
        if (owner != null) {
            boolean ok = allowed.computeIfAbsent(pos.cube(), c -> !friendly(bomber, owner)
                    && plugin.raidGate().blocked(owner) == null);
            if (!ok) return false;
        }
        if (plugin.gens().at(pos) != null || plugin.turrets().at(pos) != null) return false;
        Cubes.Claim core = plugin.cubes().coreAt(pos);
        if (core != null) {
            if (friendly(bomber, core.clan()) || plugin.raidGate().blocked(core.clan()) != null) return false;
            plugin.cubeService().coreBroken(bomberName, online, core, true);
            return true;
        }
        Protections.Block pb = plugin.protections().at(pos);
        if (pb != null) {
            if (friendly(bomber, pb.clan())) return false;
            boolean active = plugin.rules().active(pos, pb.clan()) && plugin.raidGate().defenses();
            if (!active || plugin.protections().hit(pb, damage) <= 0) {
                plugin.protections().remove(pos);
                b.setType(Material.AIR, false);
                return true;
            }
            return false;
        }
        Beacons.Beacon beacon = plugin.beacons().at(pos);
        if (beacon != null) {
            plugin.beacons().remove(pos);
            b.setType(Material.AIR, false);
            return true;
        }
        Mine mine = mines.remove(pos);
        if (mine != null) {
            if (plugin.db() != null) plugin.db().deleteMine(pos);
            b.setType(Material.AIR, false);
            return true;
        }
        if (!normal) return false;
        // the base map never breaks (cube.map-locked): bombs only take utility items
        if (plugin.cfg().bool("cube.map-locked", true) && plugin.rules().isBaseWorld(pos.world())
                && !plugin.cfg().list("cube.place-anywhere").contains(b.getType().name().replace("_WALL_SIGN", "_SIGN"))) {
            return false;
        }
        // a cube nobody owns: map walls stay (cube.lock-unclaimed, Pika) unless bombs may break wild blocks
        if (owner == null && (!plugin.more().bombsBreakWild() || plugin.cfg().bool("cube.lock-unclaimed", true))) {
            return false;
        }
        b.setType(Material.AIR, false);
        return true;
    }

    // ------------------------------------------------------------------ uses

    /** TNT / NUKE: a lit charge where the block would go. */
    public void prime(Player p, Extras.Bomb b, Block at) {
        consume(p, b);
        Location c = at.getLocation().add(0.5, 0, 0.5);
        TNTPrimed tnt = at.getWorld().spawn(c, TNTPrimed.class, t -> {
            t.setFuseTicks(Math.max(1, b.fuseTicks()));
            t.setSource(p);
            t.getPersistentDataContainer().set(bombKey, PersistentDataType.STRING, b.id());
            t.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, p.getUniqueId() + "|" + p.getName());
        });
        if (b.kind() == Extras.BombKind.NUKE) {
            plugin.messages().broadcast("nuke-warning", "player", p.getName(), "x", at.getX(), "y", at.getY(),
                    "z", at.getZ(), "seconds", b.fuseTicks() / 20);
        }
        tnt.getWorld().playSound(c, Sound.ENTITY_TNT_PRIMED, 1f, 1f);
    }

    /** A charge of ours exploded: our damage instead of vanilla's. Returns false for other TNT. */
    public boolean exploded(TNTPrimed tnt) {
        String id = tnt.getPersistentDataContainer().get(bombKey, PersistentDataType.STRING);
        if (id == null) return false;
        Extras.Bomb b = plugin.items().extras().bomb(id);
        if (b == null) return true;
        String[] owner = tnt.getPersistentDataContainer().getOrDefault(ownerKey, PersistentDataType.STRING, "|?").split("\\|", 2);
        UUID uuid = owner[0].isEmpty() ? null : UUID.fromString(owner[0]);
        blast(uuid, owner.length > 1 ? owner[1] : "?", tnt.getLocation(), b.radius(), b.damage(), true);
        return true;
    }

    /** C4: stuck on a block, it blows that block and its neighbours after the fuse. */
    public void c4(Player p, Extras.Bomb b, Block target) {
        consume(p, b);
        UUID id = p.getUniqueId();
        String name = p.getName();
        Location c = target.getLocation().add(0.5, 0.5, 0.5);
        int[] left = {Math.max(1, b.fuseTicks() / 10)};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (left[0]-- > 0) {
                c.getWorld().spawnParticle(Particle.SMOKE, c, 6, 0.3, 0.3, 0.3, 0.01);
                c.getWorld().playSound(c, Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, 1.8f);
                return;
            }
            task.cancel();
            blast(id, name, c, Math.max(1, b.radius()), b.damage(), true);
        }, 0L, 10L);
    }

    /** RPG: a rocket that hurts the turret it hits. */
    public void rpg(Player p, Extras.Bomb b) {
        consume(p, b);
        Snowball s = p.launchProjectile(Snowball.class);
        s.setItem(new ItemStack(b.material()));
        s.setVelocity(s.getVelocity().multiply(2));
        s.getPersistentDataContainer().set(bombKey, PersistentDataType.STRING, b.id());
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 0.8f);
    }

    public void grenade(Player p, Extras.Bomb b) {
        consume(p, b);
        Snowball s = p.launchProjectile(Snowball.class);
        s.setItem(new ItemStack(b.material()));
        s.getPersistentDataContainer().set(bombKey, PersistentDataType.STRING, b.id());
    }

    /** A thrown bomb landed (RPG, grenade); false for other snowballs. */
    public boolean landed(Snowball s, Block hitBlock, Location at) {
        String id = s.getPersistentDataContainer().get(bombKey, PersistentDataType.STRING);
        if (id == null) return false;
        Extras.Bomb b = plugin.items().extras().bomb(id);
        Player thrower = s.getShooter() instanceof Player p ? p : null;
        if (b == null || thrower == null) return true;
        at.getWorld().spawnParticle(Particle.EXPLOSION, at, 1);
        at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.3f);
        if (b.kind() == Extras.BombKind.RPG) {
            Turrets.Turret best = null;
            double bestD = Math.max(1.5, b.radius()) * Math.max(1.5, b.radius());
            for (Turrets.Turret t : plugin.turrets().all()) {
                Location c = t.pos().center();
                if (c == null || c.getWorld() != at.getWorld()) continue;
                double d = c.distanceSquared(at);
                if (d <= bestD && !friendly(thrower.getUniqueId(), t.clan())) {
                    best = t;
                    bestD = d;
                }
            }
            if (best != null && plugin.raidGate().allow(thrower, best.clan())) {
                plugin.turretService().damage(best, b.damage(), thrower);
            }
            return true;
        }
        if (b.kind() == Extras.BombKind.DRILL) {
            if (hitBlock != null) drillDown(thrower, b, hitBlock);
            return true;
        }
        if (b.kind() == Extras.BombKind.GRENADE) {
            if (plugin.rules().isBaseWorld(at.getWorld().getName()) && !plugin.season().pvp()) return true;
            double r = Math.max(1, b.radius());
            for (Player victim : at.getWorld().getPlayers()) {
                double d = victim.getLocation().distance(at);
                if (d > r || victim.equals(thrower)) continue;
                UUID vc = plugin.clans().clanOf(victim.getUniqueId());
                if (vc != null && friendly(thrower.getUniqueId(), vc)) continue;
                if (plugin.rules().inSpawn(BlockPos.of(victim.getLocation()))) continue;
                victim.damage(b.damage() * (1 - d / r), thrower);
            }
        }
        return true;
    }

    /** Instant Block Breaker: removes one protection block of an enemy cube. */
    public void instantBreak(Player p, Extras.Bomb b, Block target) {
        Protections.Block pb = plugin.protections().at(BlockPos.of(target));
        if (pb == null) {
            plugin.messages().send(p, "bomb-need-protection");
            return;
        }
        if (friendly(p.getUniqueId(), pb.clan()) || !plugin.raidGate().allow(p, pb.clan())) return;
        consume(p, b);
        plugin.protections().remove(pb.pos());
        target.setType(Material.AIR);
        target.getWorld().spawnParticle(Particle.BLOCK, target.getLocation().add(0.5, 0.5, 0.5), 30, 0.3, 0.3, 0.3,
                Material.OBSIDIAN.createBlockData());
        target.getWorld().playSound(target.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.6f, 1.6f);
    }

    /** Mortar: every turret of the targeted cube is destroyed after the fuse. */
    public void mortar(Player p, Extras.Bomb b, Block target) {
        CubePos cube = BlockPos.of(target).cube();
        UUID owner = plugin.cubes().owner(BlockPos.of(target));
        if (owner == null || friendly(p.getUniqueId(), owner)) {
            plugin.messages().send(p, "bomb-need-enemy-cube");
            return;
        }
        if (!plugin.raidGate().allow(p, owner)) return;
        consume(p, b);
        plugin.messages().send(p, "mortar-fired", "seconds", b.fuseTicks() / 20);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (Turrets.Turret t : plugin.turrets().in(cube)) plugin.turretService().damage(t, Integer.MAX_VALUE, p);
            // turrets are models: nothing else to clear
        }, Math.max(1, b.fuseTicks()));
    }

    /** Airstrike: {@code steps} blasts falling on the top of the targeted cube. */
    public void airstrike(Player p, Extras.Bomb b, Block target) {
        CubePos cube = BlockPos.of(target).cube();
        UUID owner = plugin.cubes().owner(BlockPos.of(target));
        if (owner == null || friendly(p.getUniqueId(), owner)) {
            plugin.messages().send(p, "bomb-need-enemy-cube");
            return;
        }
        if (!plugin.raidGate().allow(p, owner)) return;
        consume(p, b);
        UUID id = p.getUniqueId();
        String name = p.getName();
        World w = target.getWorld();
        int[] left = {b.steps()};
        plugin.messages().send(p, "airstrike-called");
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (left[0]-- <= 0) {
                task.cancel();
                return;
            }
            ThreadLocalRandom rnd = ThreadLocalRandom.current();
            Location at = new Location(w, cube.minX() + 2 + rnd.nextInt(12) + 0.5, cube.minY() + 15.5,
                    cube.minZ() + 2 + rnd.nextInt(12) + 0.5);
            // falls through the cube: blast at the first block from the top
            for (int y = 15; y >= 0; y--) {
                Block blk = w.getBlockAt(at.getBlockX(), cube.minY() + y, at.getBlockZ());
                if (!blk.getType().isAir()) {
                    at.setY(blk.getY() + 0.5);
                    break;
                }
            }
            blast(id, name, at, b.radius(), b.damage(), true);
        }, Math.max(1, b.fuseTicks()), 10L);
    }

    /** Drill (Pika): thrown; where it lands it burrows down. */
    public void throwDrill(Player p, Extras.Bomb b) {
        consume(p, b);
        Snowball s = p.launchProjectile(Snowball.class);
        s.setItem(new ItemStack(b.material()));
        s.getPersistentDataContainer().set(bombKey, PersistentDataType.STRING, b.id());
    }

    /**
     * Burrows {@code steps} levels down from the block it landed on, over {@code fuse-seconds}: every level hits the
     * blocks within {@code radius} with an equal part of {@code damage} (60 total = 10 a level over 6 levels),
     * particles on the blocks it damages.
     */
    private void drillDown(Player thrower, Extras.Bomb b, Block start) {
        UUID id = thrower.getUniqueId();
        String name = thrower.getName();
        int levels = Math.max(1, b.steps());
        int perLevel = Math.max(1, (int) Math.ceil(b.damage() / (double) levels));
        long every = Math.max(1, Math.max(20, b.fuseTicks()) / levels);
        double r = Math.max(0.5, b.radius());
        int ri = (int) Math.ceil(r);
        Map<CubePos, Boolean> allowed = new HashMap<>();
        int[] level = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (level[0] >= levels) {
                task.cancel();
                return;
            }
            int y = start.getY() - level[0]++;
            if (y <= start.getWorld().getMinHeight()) {
                task.cancel();
                return;
            }
            Location c = new Location(start.getWorld(), start.getX() + 0.5, y + 0.5, start.getZ() + 0.5);
            c.getWorld().playSound(c, Sound.BLOCK_GRINDSTONE_USE, 0.8f, 0.7f);
            for (int dx = -ri; dx <= ri; dx++) {
                for (int dz = -ri; dz <= ri; dz++) {
                    if (dx * dx + dz * dz > r * r) continue;
                    Block blk = start.getWorld().getBlockAt(start.getX() + dx, y, start.getZ() + dz);
                    if (blk.getType().isAir()) continue;
                    blk.getWorld().spawnParticle(Particle.BLOCK, blk.getLocation().add(0.5, 0.9, 0.5), 6, 0.3, 0.1, 0.3,
                            blk.getBlockData());
                    hitBlock(blk, id, name, Bukkit.getPlayer(id), perLevel, true, allowed);
                }
            }
        }, 0L, every);
    }

    /** Landmine placed by a clan member; records it. */
    public void placeMine(Player p, Extras.Bomb b, Block block) {
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        if (clan == null) clan = p.getUniqueId();
        BlockPos pos = BlockPos.of(block);
        Mine m = new Mine(pos, b.id(), clan, p.getUniqueId(), System.currentTimeMillis() + armedMs(b.id()));
        mines.put(pos, m);
        if (plugin.db() != null) plugin.db().saveMine(new Database.MineRow(pos, b.id(), clan, p.getUniqueId()));
    }

    /** Someone stepped on a mine's plate: an enemy sets it off. */
    public void stepped(Player p, Block block) {
        Mine m = mines.get(BlockPos.of(block));
        if (m == null || !enemyOfMine(p, m)) return;
        explode(m, block);
    }

    /** A mine broken by hand: forgotten (no drop). */
    public void mineRemoved(BlockPos pos) {
        if (mines.remove(pos) != null && plugin.db() != null) plugin.db().deleteMine(pos);
    }

    /** Kind of an item in hand, {@code null} when it is not one of our bombs. */
    public Extras.Bomb bombOf(ItemStack item) {
        if (!plugin.items().is(item, GenItems.Kind.BOMB)) return null;
        return plugin.items().extras().bomb(plugin.items().id(item));
    }
}
