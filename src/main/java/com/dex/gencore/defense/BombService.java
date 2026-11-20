package com.dex.gencore.defense;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Extras;
import com.dex.gencore.config.Types;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.storage.Database;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;
import com.dex.gencore.util.Text;
import com.dex.gencore.world.Protections;
import com.dex.gencore.world.Turrets;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Raid tools from crates and lootboxes. Every block they touch follows the raid rules of its cube (peace, shields,
 * spawn); bombs only wear protection blocks down, turrets fall to the RPG and the mortar (owner 20/11/2026).
 * Looks / sounds: {@link BombFx}.
 */
public final class BombService {

    /** {@code until}: the mine disappears then (Pika: armed for 30 seconds). */
    public record Mine(BlockPos pos, String type, UUID clan, UUID owner, long until) {
    }

    private final GenCorePlugin plugin;
    private final BombFx fx;
    private final NamespacedKey bombKey;
    private final NamespacedKey ownerKey;
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Map<BlockPos, Mine> mines = new HashMap<>();
    /** the plate only the owner sees */
    private final Map<BlockPos, BombFx.Part> mineModels = new HashMap<>();
    /** stepped on: goes off half a second later */
    private final Set<BlockPos> triggered = new HashSet<>();

    public BombService(GenCorePlugin plugin) {
        this.plugin = plugin;
        this.fx = new BombFx(plugin);
        this.bombKey = new NamespacedKey(plugin, "bomb");
        this.ownerKey = new NamespacedKey(plugin, "bomb-owner");
        // landmines: enemies close by set them off, they disappear when their time is up
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickMines, 20L, 5L);
    }

    public BombFx fx() {
        return fx;
    }

    private long armedMs(String type) {
        Extras.Bomb b = plugin.items().extras().bomb(type);
        return b == null ? 30_000L : Math.max(1, b.fuseTicks() / 20) * 1000L;
    }

    // ------------------------------------------------------------------ landmines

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
            boolean loaded = m.pos().chunkLoaded();
            if (now >= m.until()) {
                forgetMine(m.pos());
                if (loaded) {
                    Block block = m.pos().block();
                    if (block.getType().name().endsWith("_PRESSURE_PLATE")) block.setType(Material.AIR, false);
                }
                continue;
            }
            if (!loaded || triggered.contains(m.pos())) continue;
            showMine(m);
            Block block = m.pos().block();
            Extras.Bomb b = plugin.items().extras().bomb(m.type());
            double r = b == null ? 2 : Math.max(0.5, b.radius());
            Location c = block.getLocation().add(0.5, 0.2, 0.5);
            for (Player p : block.getWorld().getPlayers()) {
                if (p.getLocation().distanceSquared(c) > r * r || !enemyOfMine(p, m)) continue;
                trigger(m, block);
                break;
            }
        }
    }

    /** The mine plate, seen by its owner only (enemies do not see it). */
    private void showMine(Mine m) {
        BombFx.Part part = mineModels.get(m.pos());
        if (part == null || !part.d().isValid()) {
            Location at = m.pos().block().getLocation().add(0.5, 0, 0.5);
            Extras.Bomb b = plugin.items().extras().bomb(m.type());
            part = b != null && fx.packModel(b)
                    ? fx.itemPart(at.clone().add(0, 0.1, 0), fx.look(b), 0.5f, Display.Billboard.FIXED)
                    : fx.blockPart(at, Material.HEAVY_WEIGHTED_PRESSURE_PLATE.createBlockData(),
                    -0.5f, 0, -0.5f, 1, 1, 1);
            part.d().setVisibleByDefault(false);
            BombFx.glow(List.of(part), true, Color.fromRGB(255, 80, 80));
            mineModels.put(m.pos(), part);
        }
        Player owner = Bukkit.getPlayer(m.owner());
        if (owner != null && owner.getWorld().equals(part.d().getWorld())) owner.showEntity(plugin, part.d());
    }

    private void forgetMine(BlockPos pos) {
        mines.remove(pos);
        triggered.remove(pos);
        if (plugin.db() != null) plugin.db().deleteMine(pos);
        BombFx.Part part = mineModels.remove(pos);
        if (part != null) part.d().remove();
    }

    private boolean enemyOfMine(Player p, Mine m) {
        if (p.isDead() || p.getGameMode() == org.bukkit.GameMode.CREATIVE
                || p.getGameMode() == org.bukkit.GameMode.SPECTATOR || p.getUniqueId().equals(m.owner())) return false;
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        return clan == null || !plugin.clans().friendly(clan, m.clan());
    }

    /** An enemy came close: "click", everyone sees the mine, it goes off half a second later. */
    private void trigger(Mine m, Block block) {
        if (!triggered.add(m.pos())) return;
        Extras.Bomb b = plugin.items().extras().bomb(m.type());
        Location c = block.getLocation().add(0.5, 0.1, 0.5);
        BombFx.Part part = mineModels.get(m.pos());
        if (part != null && part.d().isValid()) part.d().setVisibleByDefault(true);
        fx.sound(c, b, "tick", "block.stone_pressure_plate.click_on", 1f, 1.6f);
        fx.sound(c, b, "use", "block.note_block.hat", 1f, 2f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (mines.get(m.pos()) == m) explode(m, block);
        }, 10L);
    }

    /** The mine goes off: enemies in its radius take up to its damage (less further away). */
    private void explode(Mine m, Block block) {
        Extras.Bomb b = plugin.items().extras().bomb(m.type());
        forgetMine(m.pos());
        if (block.getType().name().endsWith("_PRESSURE_PLATE")) block.setType(Material.AIR);
        Location c = block.getLocation().add(0.5, 0.2, 0.5);
        fx.particle(c, b, "explode", Particle.EXPLOSION, 3, 0.4, 0);
        c.getWorld().spawnParticle(Particle.LARGE_SMOKE, c, 12, 0.4, 0.2, 0.4, 0.02);
        fx.sound(c, b, "explode", "entity.generic.explode", 1f, 1.2f);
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
        p.setCooldown(b.material(), b.cooldownSeconds() * 20);
        plugin.stats().add(p.getUniqueId(), "bombs-thrown", 1);
        plugin.stats().add(p.getUniqueId(), "bombs-thrown." + b.kind().name().toLowerCase(java.util.Locale.ROOT), 1);
    }

    public Mine mineAt(BlockPos p) {
        return mines.get(p);
    }

    public void clearMines() {
        mines.clear();
        triggered.clear();
        for (BombFx.Part part : mineModels.values()) part.d().remove();
        mineModels.clear();
    }

    /** Landmine placed by a clan member; records it (the plate block itself is taken away: only a model). */
    public void placeMine(Player p, Extras.Bomb b, Block block) {
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        if (clan == null) clan = p.getUniqueId();
        BlockPos pos = BlockPos.of(block);
        Mine m = new Mine(pos, b.id(), clan, p.getUniqueId(), System.currentTimeMillis() + armedMs(b.id()));
        mines.put(pos, m);
        if (plugin.db() != null) plugin.db().saveMine(new Database.MineRow(pos, b.id(), clan, p.getUniqueId()));
        showMine(m);
        fx.sound(block.getLocation().add(0.5, 0, 0.5), b, "use", "block.stone_pressure_plate.click_off", 0.6f, 0.8f);
    }

    /** Someone stepped on a plate of an old mine: an enemy sets it off. */
    public void stepped(Player p, Block block) {
        Mine m = mines.get(BlockPos.of(block));
        if (m == null || !enemyOfMine(p, m)) return;
        trigger(m, block);
    }

    /** A mine broken by hand: forgotten (no drop). */
    public void mineRemoved(BlockPos pos) {
        if (mines.containsKey(pos)) forgetMine(pos);
    }

    // ------------------------------------------------------------------ checks

    /** Cooldown, world and spawn checks before a bomb is used; true = go on. */
    public boolean ready(Player p, Extras.Bomb b, Location where) {
        if (!plugin.rules().isBaseWorld(where.getWorld().getName())) {
            plugin.messages().send(p, "item-not-here");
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
        // the cooldown shows on the item like an ender pearl
        if (b.cooldownSeconds() > 0) p.setCooldown(hand.getType(), b.cooldownSeconds() * 20);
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
     * Damages protection blocks in a sphere ({@code damage} hits; destroyed during End of the Week). Cubes of the
     * bomber's clan / allies, shielded cubes and spawn are skipped; nothing else breaks.
     */
    public void blast(UUID bomber, String bomberName, Location center, double radius, int damage, boolean normal,
                      Extras.Bomb b) {
        World w = center.getWorld();
        int r = (int) Math.ceil(radius);
        double r2 = radius * radius;
        Player online = bomber == null ? null : Bukkit.getPlayer(bomber);
        Map<CubePos, Boolean> allowed = new HashMap<>();
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dy * dy + dz * dz > r2 + 0.01) continue;
                    Block blk = w.getBlockAt(center.getBlockX() + dx, center.getBlockY() + dy, center.getBlockZ() + dz);
                    if (blk.getType().isAir()) continue;
                    hitBlock(blk, bomber, bomberName, online, damage, normal, allowed);
                }
            }
        }
        fx.particle(center, b, "explode", Particle.EXPLOSION_EMITTER, 1, 0, 0);
        fx.wave(center, Math.max(1, radius), Particle.CLOUD);
        w.spawnParticle(Particle.LARGE_SMOKE, center, 20, radius * 0.4, 0.5, radius * 0.4, 0.03);
        fx.sound(center, b, "explode", "entity.generic.explode", 2f, 0.9f);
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
        // bombs only wear protection blocks down (owner 20/11/2026): cores are broken by hand, gens with a
        // pickaxe, turrets by the RPG / mortar; the map, beacons, mines and utility items stay
        Protections.Block pb = plugin.protections().at(pos);
        if (pb == null || friendly(bomber, pb.clan())) return false;
        Types.Protection type = plugin.types().protection(pb.type());
        int max = type == null ? pb.hits() : type.hits();
        boolean active = plugin.rules().active(pos, pb.clan()) && plugin.raidGate().defenses();
        int left = active ? plugin.protections().hit(pb, damage) : 0;
        Location label = b.getLocation().add(0.5, 1.1, 0.5);
        fx.floatText(label, fx.text("bomb-hit-label", "damage", damage, "bar", BombFx.bar(left, max)));
        if (left <= 0) {
            plugin.protections().remove(pos);
            b.getWorld().spawnParticle(Particle.BLOCK, b.getLocation().add(0.5, 0.5, 0.5), 25, 0.3, 0.3, 0.3,
                    b.getBlockData());
            b.setType(Material.AIR, false);
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ TNT, nuke

    /** TNT / NUKE: a charge that flashes faster and faster with its countdown over it. */
    public void prime(Player p, Extras.Bomb b, Block at) {
        consume(p, b);
        boolean nuke = b.kind() == Extras.BombKind.NUKE;
        Location base = at.getLocation().add(0.5, 0, 0.5);
        Location centre = base.clone().add(0, 0.5, 0);
        List<BombFx.Part> model = new ArrayList<>();
        if (fx.packModel(b)) {
            model.add(fx.itemPart(centre, fx.look(b), nuke ? 1.4f : 1f, Display.Billboard.FIXED));
        } else if (nuke) {
            model.add(fx.blockPart(base, Bukkit.createBlockData("minecraft:respawn_anchor[charges=4]"),
                    -0.7f, 0, -0.7f, 1.4f, 1.4f, 1.4f));
        } else {
            model.add(fx.blockPart(base, Material.TNT.createBlockData(), -0.5f, 0, -0.5f, 1, 1, 1));
        }
        TextDisplay label = fx.label(base.clone().add(0, nuke ? 2.0 : 1.4, 0));
        if (nuke) {
            plugin.messages().broadcast("nuke-warning", "player", p.getName(), "x", at.getX(), "y", at.getY(),
                    "z", at.getZ(), "seconds", b.fuseTicks() / 20);
        }
        fx.sound(centre, b, "use", "entity.tnt.primed", 1f, nuke ? 0.6f : 1f);
        UUID id = p.getUniqueId();
        String name = p.getName();
        int total = Math.max(2, b.fuseTicks());
        int[] left = {total};
        BossBar bar = nuke ? BossBar.bossBar(net.kyori.adventure.text.Component.empty(), 1f, BossBar.Color.RED,
                BossBar.Overlay.NOTCHED_10) : null;
        Set<Player> viewers = new HashSet<>();
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            left[0] -= 2;
            if (left[0] <= 0) {
                task.cancel();
                BombFx.remove(model);
                label.remove();
                if (bar != null) viewers.forEach(v -> v.hideBossBar(bar));
                if (nuke) {
                    centre.getWorld().strikeLightningEffect(centre);
                    ThreadLocalRandom r = ThreadLocalRandom.current();
                    for (int i = 0; i < 4; i++) {
                        centre.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, centre.clone().add(
                                r.nextDouble(-2, 2), r.nextDouble(0, 2), r.nextDouble(-2, 2)), 1);
                    }
                    centre.getWorld().spawnParticle(Particle.END_ROD, centre, 80, 0.5, 0.5, 0.5, 0.4);
                    fx.sound(centre, b, "explode-big", "entity.generic.explode", 4f, 0.5f);
                }
                blast(id, name, centre, b.radius(), b.damage(), true, b);
                return;
            }
            fx.labelText(label, b, left[0]);
            fx.countdown(Bukkit.getPlayer(id), b, left[0]);
            int period = left[0] > total / 2 ? 10 : left[0] > 20 ? 4 : 2;
            BombFx.glow(model, (left[0] / period) % 2 == 0, nuke ? Color.RED : Color.WHITE);
            Location fuse = base.clone().add(0, nuke ? 1.5 : 1.05, 0);
            fx.particle(fuse, b, "trail", Particle.SMOKE, 2, 0.05, 0.01);
            fuse.getWorld().spawnParticle(Particle.SMALL_FLAME, fuse, 1, 0.03, 0.03, 0.03, 0.01);
            if (nuke) {
                if (left[0] % 10 == 0) {
                    fx.sound(centre, b, "tick", "block.note_block.didgeridoo", 3f, (left[0] / 10) % 2 == 0 ? 1.4f : 0.9f);
                }
                String t = fx.text("nuke-bossbar", "time", BombFx.time(left[0]));
                bar.name(Text.color(t));
                bar.progress(Math.max(0f, Math.min(1f, left[0] / (float) total)));
                double range = Math.max(30, b.radius() * 8);
                for (Player v : centre.getWorld().getPlayers()) {
                    boolean near = v.getLocation().distanceSquared(centre) <= range * range;
                    if (near && viewers.add(v)) v.showBossBar(bar);
                    else if (!near && viewers.remove(v)) v.hideBossBar(bar);
                }
                viewers.removeIf(v -> {
                    if (v.isOnline() && v.getWorld().equals(centre.getWorld())) return false;
                    v.hideBossBar(bar);
                    return true;
                });
            }
        }, 2L, 2L);
    }

    /** A primed TNT of an older jar exploded: our damage instead of vanilla's. Returns false for other TNT. */
    public boolean exploded(TNTPrimed tnt) {
        String id = tnt.getPersistentDataContainer().get(bombKey, PersistentDataType.STRING);
        if (id == null) return false;
        Extras.Bomb b = plugin.items().extras().bomb(id);
        if (b == null) return true;
        String[] owner = tnt.getPersistentDataContainer().getOrDefault(ownerKey, PersistentDataType.STRING, "|?").split("\\|", 2);
        UUID uuid = owner[0].isEmpty() ? null : UUID.fromString(owner[0]);
        blast(uuid, owner.length > 1 ? owner[1] : "?", tnt.getLocation(), b.radius(), b.damage(), true, b);
        return true;
    }

    // ------------------------------------------------------------------ C4

    /** C4: a charge stuck on the clicked face, beeping faster until it blows. */
    public void c4(Player p, Extras.Bomb b, Block target, BlockFace face) {
        if (face == null || !face.isCartesian()) face = BlockFace.UP;
        consume(p, b);
        UUID id = p.getUniqueId();
        String name = p.getName();
        Location corner = target.getLocation();
        Location c = corner.clone().add(0.5, 0.5, 0.5);
        Vector n = BombFx.normal(face);
        List<BombFx.Part> pack = new ArrayList<>();
        BombFx.Part led = null;
        if (fx.packModel(b)) {
            pack.add(fx.itemPart(c.clone().add(n.clone().multiply(0.56)), fx.look(b), 0.5f, Display.Billboard.FIXED));
        } else {
            pack.add(fx.faceBox(corner, face, Material.RED_CONCRETE.createBlockData(), 0.25f, 0.5f, 0f, 0.12f));
            pack.add(fx.faceBox(corner, face, Material.GRAY_CONCRETE.createBlockData(), 0.3f, 0.4f, 0.12f, 0.04f));
            led = fx.faceBox(corner, face, Material.BLACK_CONCRETE.createBlockData(), 0.45f, 0.1f, 0.16f, 0.05f);
            pack.add(led);
        }
        BombFx.Part light = led;
        TextDisplay label = fx.label(c.clone().add(n.clone().multiply(0.9)).add(0, 0.35, 0));
        fx.sound(c, b, "use", "block.tripwire.attach", 1f, 1.4f);
        BlockData on = Material.REDSTONE_BLOCK.createBlockData();
        BlockData off = Material.BLACK_CONCRETE.createBlockData();
        int total = Math.max(2, b.fuseTicks());
        int[] left = {total};
        int[] nextBeep = {total};
        int[] offAt = {-1};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            left[0]--;
            if (left[0] <= 0) {
                task.cancel();
                BombFx.remove(pack);
                label.remove();
                blast(id, name, c, Math.max(1, b.radius()), b.damage(), true, b);
                return;
            }
            if (left[0] % 2 == 0) {
                fx.labelText(label, b, left[0]);
                fx.countdown(Bukkit.getPlayer(id), b, left[0]);
            }
            if (left[0] <= nextBeep[0]) {
                // beeps faster and faster: every 12 ticks at first, every 2 at the end
                nextBeep[0] = left[0] - (2 + (int) Math.round(10.0 * left[0] / total));
                offAt[0] = left[0] - 1;
                fx.sound(c, b, "tick", "block.note_block.pling", 0.9f, 2f);
                if (light != null && light.d() instanceof org.bukkit.entity.BlockDisplay bd) bd.setBlock(on);
                BombFx.glow(pack, true, Color.RED);
            } else if (left[0] == offAt[0]) {
                if (light != null && light.d() instanceof org.bukkit.entity.BlockDisplay bd) bd.setBlock(off);
                BombFx.glow(pack, false, Color.RED);
            }
        }, 1L, 1L);
    }

    // ------------------------------------------------------------------ RPG

    /** RPG: a rocket flying where the player looks; it hurts the turret it hits. */
    public void rpg(Player p, Extras.Bomb b) {
        consume(p, b);
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        Location start = eye.clone().add(dir.clone().multiply(0.9)).add(0, -0.25, 0);
        List<BombFx.Part> rocket = new ArrayList<>();
        Vector3f axis = new Vector3f(0, 1, 0);
        if (fx.packModel(b)) {
            rocket.add(fx.itemPart(start, fx.look(b), 1f, Display.Billboard.FIXED));
        } else {
            rocket.add(fx.blockPart(start, Material.END_ROD.createBlockData(), -0.5f, -0.5f, -0.5f, 1, 1, 1));
            rocket.add(fx.blockPart(start, Material.RED_CONCRETE.createBlockData(), -0.13f, 0.42f, -0.13f,
                    0.26f, 0.26f, 0.26f));
        }
        Quaternionf q = BombFx.towards(axis, dir);
        for (BombFx.Part part : rocket) part.pose(q);
        fx.sound(start, b, "use", "entity.firework_rocket.launch", 1.2f, 0.7f);
        fx.sound(start, b, "use-2", "entity.blaze.shoot", 0.6f, 1.5f);
        Vector[] last = {dir.clone()};
        fx.fly(p, start, dir.clone().multiply(1.6), 0.006, rocket, axis, loc -> {
            Location tail = loc.clone().subtract(last[0].clone().multiply(0.6));
            fx.particle(tail, b, "trail", Particle.FLAME, 2, 0.04, 0.01);
            tail.getWorld().spawnParticle(Particle.SMOKE, tail, 2, 0.05, 0.05, 0.05, 0.01);
        }, (at, hit, v) -> {
            BombFx.remove(rocket);
            at.getWorld().spawnParticle(Particle.EXPLOSION, at, 2, 0.2, 0.2, 0.2, 0);
            at.getWorld().spawnParticle(Particle.FLAME, at, 20, 0.3, 0.3, 0.3, 0.08);
            fx.sound(at, b, "explode", "entity.generic.explode", 1.2f, 1.3f);
            if (p.isOnline()) rpgHit(p, b, at, hit.getHitEntity());
        });
    }

    private void rpgHit(Player thrower, Extras.Bomb b, Location at, Entity hitEntity) {
        Turrets.Turret best = hitEntity instanceof Interaction ? plugin.turretService().byHitbox(hitEntity) : null;
        if (best != null && friendly(thrower.getUniqueId(), best.clan())) best = null;
        if (best == null) {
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
        }
        if (best != null && plugin.raidGate().allow(thrower, best.clan())) {
            Location c = best.pos().center();
            plugin.turretService().damage(best, b.damage(), thrower);
            if (c != null) fx.floatText(c.add(0, 1.6, 0), fx.text("bomb-turret-label", "damage", b.damage()));
        }
    }

    // ------------------------------------------------------------------ grenade

    /** Grenade: thrown in an arc, bounces twice, clicks twice, then explodes. */
    public void grenade(Player p, Extras.Bomb b) {
        consume(p, b);
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        Location start = eye.clone().add(dir.clone().multiply(0.7));
        BombFx.Part ball = fx.itemPart(start, fx.look(b), 0.5f, Display.Billboard.CENTER);
        fx.sound(start, b, "use", "entity.witch.throw", 1f, 1f);
        flyGrenade(p, b, ball, start, dir.multiply(1.1).add(new Vector(0, 0.15, 0)), 0);
    }

    private void flyGrenade(Player p, Extras.Bomb b, BombFx.Part ball, Location from, Vector v, int bounces) {
        fx.fly(p, from, v, 0.05, List.of(ball), null,
                loc -> fx.particle(loc, b, "trail", Particle.SMOKE, 1, 0.02, 0),
                (at, hit, speed) -> {
                    if (hit.getHitBlock() != null && hit.getHitBlockFace() != null && bounces < 2 && speed.length() > 0.2) {
                        Vector n = BombFx.normal(hit.getHitBlockFace());
                        Vector out = speed.clone().subtract(n.clone().multiply(2 * speed.dot(n))).multiply(0.45);
                        fx.sound(at, b, "bounce", "block.chain.hit", 0.8f, 1.6f);
                        flyGrenade(p, b, ball, at.clone().add(n.multiply(0.12)), out, bounces + 1);
                        return;
                    }
                    Location rest = hit.getHitBlockFace() != null
                            ? at.clone().add(BombFx.normal(hit.getHitBlockFace()).multiply(0.15)) : at;
                    armGrenade(p, b, ball, rest);
                });
    }

    private void armGrenade(Player thrower, Extras.Bomb b, BombFx.Part ball, Location at) {
        double r = Math.max(1, b.radius());
        int[] t = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            int now = t[0]++;
            if (now == 0 || now == 10) fx.sound(at, b, "tick", "block.tripwire.click_on", 1f, 1.8f);
            if (now % 5 == 0) fx.ring(at.clone().add(0, 0.1, 0), r, Color.fromRGB(255, 70, 70));
            if (now % 2 == 0) fx.countdown(thrower, b, 20 - now);
            if (now < 20) return;
            task.cancel();
            ball.d().remove();
            fx.particle(at, b, "explode", Particle.EXPLOSION_EMITTER, 1, 0, 0);
            fx.wave(at.clone().add(0, 0.2, 0), r * 0.6, Particle.CLOUD);
            fx.sound(at, b, "explode", "entity.generic.explode", 1.5f, 1.3f);
            if (!thrower.isOnline()) return;
            if (plugin.rules().isBaseWorld(at.getWorld().getName()) && !plugin.season().pvp()) return;
            for (Player victim : at.getWorld().getPlayers()) {
                double d = victim.getLocation().distance(at);
                if (d > r || victim.equals(thrower)) continue;
                UUID vc = plugin.clans().clanOf(victim.getUniqueId());
                if (vc != null && friendly(thrower.getUniqueId(), vc)) continue;
                if (plugin.rules().inSpawn(BlockPos.of(victim.getLocation()))) continue;
                victim.damage(b.damage() * (1 - d / r), thrower);
            }
        }, 1L, 1L);
    }

    // ------------------------------------------------------------------ instant breaker

    /** Instant Block Breaker: a small lightning (looks only) breaks one protection block of an enemy. */
    public void instantBreak(Player p, Extras.Bomb b, Block target) {
        Protections.Block pb = plugin.protections().at(BlockPos.of(target));
        if (pb == null) {
            plugin.messages().send(p, "bomb-need-protection");
            return;
        }
        if (friendly(p.getUniqueId(), pb.clan()) || !plugin.raidGate().allow(p, pb.clan())) return;
        consume(p, b);
        BlockData data = target.getBlockData();
        Location c = target.getLocation().add(0.5, 0.5, 0.5);
        fx.bolt(c.clone().add(0, 6, 0), c);
        plugin.protections().remove(pb.pos());
        target.setType(Material.AIR);
        c.getWorld().spawnParticle(Particle.BLOCK, c, 40, 0.3, 0.3, 0.3, data);
        fx.particle(c, b, "explode", Particle.ELECTRIC_SPARK, 20, 0.4, 0.1);
        fx.sound(c, b, "explode", "entity.lightning_bolt.impact", 0.8f, 1.5f);
        fx.sound(c, b, "break", "block.glass.break", 1f, 0.7f);
    }

    // ------------------------------------------------------------------ mortar, airstrike

    /** Mortar: a red target over the cube, a whistling shell falls, every turret of the cube is destroyed. */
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
        World w = target.getWorld();
        Location mark = new Location(w, cube.minX() + 8, cube.minY() + 16.1, cube.minZ() + 8);
        UUID id = p.getUniqueId();
        int total = Math.max(2, b.fuseTicks());
        int fall = Math.min(20, total - 1);
        BombFx.Part[] shell = {null};
        int[] t = {0};
        fx.sound(p.getLocation(), b, "use", "entity.generic.explode", 0.7f, 1.8f);
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            int now = t[0]++;
            int left = total - now;
            if (now % 5 == 0) {
                Color red = Color.fromRGB(255, 60, 60);
                fx.ring(mark, 6, red);
                fx.ring(mark, 3, red);
                for (double d = -6; d <= 6; d += 0.5) {
                    fx.dust(mark.clone().add(d, 0, 0), red, 1.3f);
                    fx.dust(mark.clone().add(0, 0, d), red, 1.3f);
                }
            }
            if (now % 2 == 0) fx.countdown(Bukkit.getPlayer(id), b, left);
            if (left == fall + 1) {
                Location high = mark.clone().add(0, 30, 0);
                shell[0] = fx.packModel(b) ? fx.itemPart(high, fx.look(b), 1.2f, Display.Billboard.CENTER)
                        : fx.itemPart(high, new ItemStack(Material.FIRE_CHARGE), 1.2f, Display.Billboard.CENTER);
                shell[0].d().setTeleportDuration(Math.min(59, fall));
            } else if (left == fall && shell[0] != null) {
                shell[0].d().teleport(mark);
            }
            if (left <= fall && left % 2 == 0) {
                fx.sound(mark, b, "tick", "block.note_block.flute", 2f, 0.5f + 1.5f * left / Math.max(1, fall));
            }
            if (left > 0) return;
            task.cancel();
            if (shell[0] != null) shell[0].d().remove();
            w.spawnParticle(Particle.EXPLOSION_EMITTER, mark, 1);
            fx.wave(mark, 6, Particle.CLOUD);
            fx.sound(mark, b, "explode", "entity.generic.explode", 3f, 0.7f);
            Player shooter = Bukkit.getPlayer(id);
            for (Turrets.Turret tu : List.copyOf(plugin.turrets().in(cube))) {
                Location c = tu.pos().center();
                if (c != null) w.spawnParticle(Particle.EXPLOSION, c.clone().add(0, 0.8, 0), 3, 0.3, 0.3, 0.3, 0);
                plugin.turretService().damage(tu, Integer.MAX_VALUE, shooter);
            }
        }, 1L, 1L);
    }

    /** Airstrike: a red outline over the cube, planes, then {@code steps} bombs falling one after another. */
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
        plugin.messages().send(p, "airstrike-called");
        double top = cube.minY() + 16.1;
        Location centre = new Location(w, cube.minX() + 8, top, cube.minZ() + 8);
        fx.sound(centre, b, "use", "item.elytra.flying", 3f, 0.6f);
        fx.sound(centre, b, "use-2", "entity.phantom.swoop", 3f, 0.5f);
        int fuse = Math.max(1, b.fuseTicks());
        int steps = Math.max(1, b.steps());
        int end = fuse + steps * 10 + 12;
        int[] t = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            int now = t[0]++;
            if (now > end) {
                task.cancel();
                return;
            }
            if (now % 5 == 0 && now < fuse + steps * 10) {
                fx.square(w, cube.minX(), top, cube.minZ(), 16, Color.fromRGB(255, 60, 60));
            }
            if (now < fuse && now % 2 == 0) fx.countdown(Bukkit.getPlayer(id), b, fuse - now);
            if (now < fuse || (now - fuse) % 10 != 0 || (now - fuse) / 10 >= steps) return;
            dropBomb(id, name, b, cube, w);
        }, 1L, 1L);
    }

    /** One airstrike bomb: falls from the sky onto the first block of a random column of the cube. */
    private void dropBomb(UUID id, String name, Extras.Bomb b, CubePos cube, World w) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        Location at = new Location(w, cube.minX() + 2 + rnd.nextInt(12) + 0.5, cube.minY() + 15.5,
                cube.minZ() + 2 + rnd.nextInt(12) + 0.5);
        for (int y = 15; y >= 0; y--) {
            Block blk = w.getBlockAt(at.getBlockX(), cube.minY() + y, at.getBlockZ());
            if (!blk.getType().isAir()) {
                at.setY(blk.getY() + 1.0);
                break;
            }
        }
        Location high = at.clone().add(0, 22, 0);
        BombFx.Part bomb = fx.packModel(b) ? fx.itemPart(high, fx.look(b), 0.8f, Display.Billboard.CENTER)
                : fx.blockPart(high, Material.TNT.createBlockData(), -0.3f, -0.3f, -0.3f, 0.6f, 0.6f, 0.6f);
        bomb.d().setTeleportDuration(10);
        fx.sound(high, b, "tick", "entity.arrow.shoot", 2f, 0.5f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (bomb.d().isValid()) bomb.d().teleport(at);
        }, 1L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            bomb.d().remove();
            blast(id, name, at, b.radius(), b.damage(), true, b);
        }, 11L);
    }

    // ------------------------------------------------------------------ drill

    /** Drill (Pika): thrown, the bit flies tip first; where it lands it spins and burrows down. */
    public void throwDrill(Player p, Extras.Bomb b) {
        consume(p, b);
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        Location start = eye.clone().add(dir.clone().multiply(0.8));
        BombFx.Part bit = drillBit(b, start);
        Vector3f axis = new Vector3f(0, -1, 0);
        bit.pose(BombFx.towards(axis, dir));
        fx.sound(start, b, "use", "entity.witch.throw", 1f, 0.7f);
        fx.fly(p, start, dir.multiply(1.1).add(new Vector(0, 0.1, 0)), 0.05, List.of(bit), axis,
                loc -> fx.particle(loc, b, "trail", Particle.CRIT, 1, 0.02, 0),
                (at, hit, v) -> {
                    bit.d().remove();
                    Block start2 = hit.getHitBlock() != null ? hit.getHitBlock()
                            : at.getBlock().getRelative(BlockFace.DOWN);
                    if (p.isOnline()) drillDown(p, b, start2);
                });
    }

    private BombFx.Part drillBit(Extras.Bomb b, Location at) {
        if (fx.packModel(b)) return fx.itemPart(at, fx.look(b), 0.9f, Display.Billboard.FIXED);
        return fx.blockPart(at, Bukkit.createBlockData("minecraft:pointed_dripstone[vertical_direction=down,thickness=tip]"),
                -0.5f, -0.5f, -0.5f, 1, 1, 1);
    }

    /**
     * Burrows {@code steps} levels down from the block it landed on, over {@code fuse-seconds}: every level hits the
     * blocks within {@code radius} with an equal part of {@code damage} (60 total = 10 a level over 6 levels).
     */
    private void drillDown(Player thrower, Extras.Bomb b, Block start) {
        UUID id = thrower.getUniqueId();
        String name = thrower.getName();
        int levels = Math.max(1, b.steps());
        int perLevel = Math.max(1, (int) Math.ceil(b.damage() / (double) levels));
        int every = (int) Math.max(4, Math.max(20, b.fuseTicks()) / levels);
        double r = Math.max(0.5, b.radius());
        int ri = (int) Math.ceil(r);
        Map<CubePos, Boolean> allowed = new HashMap<>();
        World w = start.getWorld();
        // the bit sits in the cell over the block it drills, tip down
        Location cell = start.getLocation().add(0.5, 1.5, 0.5);
        BombFx.Part bit = drillBit(b, cell);
        bit.d().setTeleportDuration(Math.min(59, every));
        bit.d().setInterpolationDuration(2);
        fx.sound(cell, b, "use", "block.piston.extend", 1f, 0.6f);
        int[] tick = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            int now = tick[0]++;
            int level = now / every;
            if (level >= levels || !bit.d().isValid()) {
                task.cancel();
                bit.d().remove();
                fx.sound(cell, b, "explode", "block.anvil.land", 0.5f, 0.6f);
                return;
            }
            int y = start.getY() - level;
            if (y <= w.getMinHeight()) {
                task.cancel();
                bit.d().remove();
                return;
            }
            // spin around the vertical axis
            if (now % 2 == 0) bit.pose(new Quaternionf().rotationY((float) Math.toRadians(now * 30 % 360)));
            Block under = w.getBlockAt(start.getX(), y, start.getZ());
            Location face = under.getLocation().add(0.5, 1.0, 0.5);
            if (!under.getType().isAir() && now % 2 == 0) {
                w.spawnParticle(Particle.BLOCK, face, 6, 0.25, 0.05, 0.25, under.getBlockData());
            }
            if (now % 10 == 0) fx.sound(face, b, "tick", "block.grindstone.use", 0.8f, 0.7f);
            if (now % every != 0) return;
            // a new level: move the bit down, hit the ring of blocks
            if (level > 0) bit.d().teleport(new Location(w, start.getX() + 0.5, y + 1.5, start.getZ() + 0.5));
            fx.sound(face, b, "level", "block.stone.break", 1f, 0.8f);
            for (int dx = -ri; dx <= ri; dx++) {
                for (int dz = -ri; dz <= ri; dz++) {
                    if (dx * dx + dz * dz > r * r) continue;
                    Block blk = w.getBlockAt(start.getX() + dx, y, start.getZ() + dz);
                    if (blk.getType().isAir()) continue;
                    hitBlock(blk, id, name, Bukkit.getPlayer(id), perLevel, true, allowed);
                }
            }
        }, 0L, 1L);
    }

    /** Kind of an item in hand, {@code null} when it is not one of our bombs. */
    public Extras.Bomb bombOf(ItemStack item) {
        if (!plugin.items().is(item, GenItems.Kind.BOMB)) return null;
        return plugin.items().extras().bomb(plugin.items().id(item));
    }
}
