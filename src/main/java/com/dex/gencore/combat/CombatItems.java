package com.dex.gencore.combat;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Extras;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.util.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Totems (buffs / debuffs, money boost), tactical items (escape tower, walls, bunker, smoke, recall beacon) and the
 * cooldowns of vanilla combat items (fireworks, potions, golden apples, wind charges).
 */
public final class CombatItems implements Listener {

    private final GenCorePlugin plugin;
    private final Map<String, Long> cooldowns = new HashMap<>();
    /** player -> [multiplier, until ms] of a money totem. */
    private final Map<UUID, double[]> money = new HashMap<>();
    /** player -> recall mark (location, until ms). */
    private final Map<UUID, Object[]> recall = new HashMap<>();
    private final Set<BlockPos> temporary = new HashSet<>();
    /** Temporary blocks nobody can break (cages: GenPets Bùa Lồng Sắt). */
    private final Set<BlockPos> lockedTemporary = new HashSet<>();
    /** What a temporary block replaced (grass, flowers, water...): put back when it goes. */
    private final Map<BlockPos, org.bukkit.block.data.BlockData> replaced = new HashMap<>();

    public CombatItems(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    /** Income boost of money totems (registered in GenService). */
    public double moneyMultiplier(Player p) {
        double[] m = money.get(p.getUniqueId());
        if (m == null) return 1;
        if (m[1] < System.currentTimeMillis()) {
            money.remove(p.getUniqueId());
            return 1;
        }
        return m[0];
    }

    private boolean onCooldown(Player p, String id, int seconds) {
        String key = p.getUniqueId() + ":" + id;
        long now = System.currentTimeMillis();
        Long until = cooldowns.get(key);
        if (until != null && until > now) {
            plugin.messages().send(p, "cooldown", "seconds", (until - now + 999) / 1000);
            plugin.sounds().error(p);
            return true;
        }
        cooldowns.put(key, now + seconds * 1000L);
        return false;
    }

    /** Cooldown running (message), without starting one. */
    private boolean onCooldownCheck(Player p, Extras.Tactical t) {
        Long until = cooldowns.get(p.getUniqueId() + ":tactical:" + t.id());
        long now = System.currentTimeMillis();
        if (until != null && until > now) {
            plugin.messages().send(p, "cooldown", "seconds", (until - now + 999) / 1000);
            plugin.sounds().error(p);
            return true;
        }
        return false;
    }

    private void startCooldown(Player p, Extras.Tactical t) {
        cooldowns.put(p.getUniqueId() + ":tactical:" + t.id(), System.currentTimeMillis() + t.cooldownSeconds() * 1000L);
    }

    private static void consume(Player p) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        hand.setAmount(hand.getAmount() - 1);
    }

    // ------------------------------------------------------------------ totems

    public void useTotem(Player p, Extras.Totem t) {
        if (onCooldown(p, "totem:" + t.id(), t.cooldownSeconds())) return;
        consume(p);
        List<Player> targets = new ArrayList<>();
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        switch (t.target()) {
            case SELF -> targets.add(p);
            case CLAN, ENEMIES -> {
                double r2 = t.radius() * t.radius();
                for (Player o : p.getWorld().getPlayers()) {
                    if (o.getLocation().distanceSquared(p.getLocation()) > r2) continue;
                    UUID oc = plugin.clans().clanOf(o.getUniqueId());
                    boolean friend = o.equals(p) || (clan != null && oc != null && plugin.clans().friendly(clan, oc));
                    if ((t.target() == Extras.TotemTarget.CLAN) == friend) targets.add(o);
                }
            }
        }
        for (Player o : targets) {
            for (Extras.Effect e : t.effects()) {
                PotionEffectType type = effect(e.key());
                if (type != null) o.addPotionEffect(new PotionEffect(type, e.seconds() * 20, Math.max(0, e.level() - 1)));
            }
            if (t.moneyMultiplier() > 0 && t.moneySeconds() > 0) {
                money.put(o.getUniqueId(), new double[]{t.moneyMultiplier(),
                        System.currentTimeMillis() + t.moneySeconds() * 1000L});
            }
        }
        p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, p.getLocation().add(0, 1, 0), 40, 0.5, 0.8, 0.5, 0.2);
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_TOTEM_USE, 0.6f, 1.4f);
        plugin.messages().send(p, "totem-used", "name", t.name(), "count", targets.size());
    }

    public static PotionEffectType effectOf(String key) {
        return effect(key);
    }

    static PotionEffectType effect(String key) {
        NamespacedKey k = NamespacedKey.fromString(key.toLowerCase());
        return k == null ? null : Registry.EFFECT.get(k);
    }

    // ------------------------------------------------------------------ tactical items

    /** Profile > Usable Items: consumable items used. */
    private void tacticalUsed(Player p, Extras.Tactical t) {
        plugin.stats().add(p.getUniqueId(), "tactical-used", 1);
        plugin.stats().add(p.getUniqueId(), "tactical-used." + t.id(), 1);
    }

    public void useTactical(Player p, Extras.Tactical t) {
        boolean builds = switch (t.kind()) {
            case ESCAPE_TOWER, DEFENCE_WALL, CORNER_BUNKER, SMOKE_BOMB, RECALL_BEACON, BLOCK_STRENGTH -> true;
            default -> false;
        };
        if (builds && (plugin.rules().inSpawn(BlockPos.of(p.getLocation()))
                || plugin.rules().areaAt(BlockPos.of(p.getLocation())) != null)) {
            plugin.messages().send(p, "item-not-here");
            return;
        }
        if (t.kind() == Extras.TacticalKind.RECALL_BEACON) {
            recallBeacon(p, t);
            return;
        }
        switch (t.kind()) {
            case GENERATOR_UPGRADE -> {
                // used by right clicking a generator (BuildListener)
                plugin.messages().send(p, "gen-token-hint");
                return;
            }
            case ENCHANT_RUNE -> {
                plugin.consumables().openRune(p, t);
                return;
            }
            case REPAIR_ALL -> {
                if (!p.isSneaking()) {
                    plugin.messages().send(p, "repair-all-hint");
                    return;
                }
                if (plugin.denyInCombat(p)) return;
                if (plugin.consumables().repairAll(p)) consume(p);
                return;
            }
            case BLOCK_STRENGTH -> {
                if (onCooldownCheck(p, t)) return;
                if (plugin.consumables().blockStrength(p)) {
                    startCooldown(p, t);
                    consume(p);
                    tacticalUsed(p, t);
                }
                return;
            }
            case DASH -> {
                if (p.isInsideVehicle() || p.isGliding() || p.isFlying()) {
                    plugin.messages().send(p, "dash-not-now");
                    plugin.sounds().error(p);
                    return;
                }
                if (onCooldown(p, "tactical:" + t.id(), t.cooldownSeconds())) return;
                consume(p);
                tacticalUsed(p, t);
                dash(p, t);
                return;
            }
            case CONSUMABLE -> {
                if (onCooldown(p, "tactical:" + t.id(), t.cooldownSeconds())) return;
                consume(p);
                tacticalUsed(p, t);
                for (Extras.Effect e : t.effects()) {
                    PotionEffectType type = effect(e.key());
                    if (type != null) p.addPotionEffect(new PotionEffect(type, e.seconds() * 20, Math.max(0, e.level() - 1)));
                }
                p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_BURP, 1f, 1.2f);
                plugin.messages().send(p, "consumable-used", "name", t.name());
                return;
            }
            default -> {
            }
        }
        int tower = 0;
        if (t.kind() == Extras.TacticalKind.ESCAPE_TOWER) {
            tower = towerHeight(p, t);
            if (tower < 1) {
                plugin.messages().send(p, "tactical-no-room");
                plugin.sounds().error(p);
                return;
            }
            if (!towerAllowed(p, tower)) {
                plugin.messages().send(p, "tactical-enemy-cube");
                plugin.sounds().error(p);
                return;
            }
        }
        if (onCooldown(p, "tactical:" + t.id(), t.cooldownSeconds())) return;
        consume(p);
        tacticalUsed(p, t);
        if (t.kind() == Extras.TacticalKind.ESCAPE_TOWER) {
            escapeTower(p, t, tower);
            p.getWorld().playSound(p.getLocation(), Sound.BLOCK_STONE_PLACE, 1f, 0.8f);
            return;
        }
        switch (t.kind()) {
            case DEFENCE_WALL -> wall(p, t);
            case CORNER_BUNKER -> bunker(p, t);
            case SMOKE_BOMB -> smoke(p, t);
            default -> {
            }
        }
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_STONE_PLACE, 1f, 0.8f);
    }

    /** Another team's cube that cannot be raided now (peace, shield). */
    private boolean protectedFrom(Player p, BlockPos pos) {
        UUID owner = plugin.cubes().owner(pos);
        if (owner == null) return false;
        UUID mine = plugin.clans().clanOf(p.getUniqueId());
        if (owner.equals(mine) || (mine != null && plugin.clans().friendly(mine, owner))) return false;
        return plugin.raidGate().blocked(owner) != null;
    }

    /**
     * Height of the escape tower: it stops under the first block above the player (Pika's tower never goes through a
     * ceiling into a base), leaving two free blocks for the player on top. 0 = no room.
     */
    private int towerHeight(Player p, Extras.Tactical t) {
        Block base = p.getLocation().getBlock();
        int want = Math.max(3, t.size());
        int free = 0;
        for (int y = 1; y <= want + 1; y++) {
            if (!base.getRelative(0, y, 0).getType().isAir()) break;
            free = y;
        }
        return Math.min(want, free - 1);
    }

    /** The tower and the place on top stay out of cubes of teams that cannot be raided now. */
    private boolean towerAllowed(Player p, int height) {
        Block base = p.getLocation().getBlock();
        for (int y = 0; y <= height + 1; y++) {
            if (protectedFrom(p, BlockPos.of(base.getRelative(0, y, 0)))) return false;
        }
        return true;
    }

    /** Places temporary blocks in air only; they vanish after the item's seconds. */
    private void build(Player owner, List<Block> blocks, Extras.Tactical t) {
        placeTemporary(owner, blocks, t.blockMaterial(), t.seconds());
    }

    /** Temporary blocks (air only, not in spawn / unraidable cubes), removed after {@code seconds}. */
    public void placeTemporary(Player owner, List<Block> blocks, Material material, int seconds) {
        placeTemporary(owner, blocks, material, seconds * 20L, false, false);
    }

    /** A temporary block may go here for this player (not spawn / no-build areas / unraidable cubes). */
    public boolean temporaryAllowed(Player owner, Block b) {
        BlockPos pos = BlockPos.of(b);
        // no walls / bunkers trapping people inside other teams' cubes while they cannot be raided
        return !plugin.rules().noBuild(pos) && !protectedFrom(owner, pos);
    }

    /**
     * Temporary blocks for {@code ticks}. {@code locked}: nobody can break them. {@code replace}: replaceable
     * blocks (grass, flowers, snow layers, water...) are swapped too and put back afterwards. Returns the placed ones.
     */
    public List<Block> placeTemporary(Player owner, List<Block> blocks, Material material, long ticks,
                                      boolean locked, boolean replace) {
        List<Block> placed = new ArrayList<>();
        for (Block b : blocks) {
            BlockPos pos = BlockPos.of(b);
            boolean air = b.getType().isAir();
            if (!air && !(replace && b.isReplaceable() && !temporary.contains(pos))) continue;
            if (!temporaryAllowed(owner, b)) continue;
            if (!air) replaced.put(pos, b.getBlockData());
            b.setType(material, false);
            temporary.add(pos);
            if (locked) lockedTemporary.add(pos);
            placed.add(b);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (Block b : placed) {
                BlockPos pos = BlockPos.of(b);
                lockedTemporary.remove(pos);
                org.bukkit.block.data.BlockData old = replaced.remove(pos);
                if (temporary.remove(pos) && b.getType() == material) {
                    if (old != null) b.setBlockData(old, false);
                    else b.setType(Material.AIR, false);
                }
            }
        }, Math.max(1L, ticks));
        return placed;
    }

    private void escapeTower(Player p, Extras.Tactical t, int height) {
        Block base = p.getLocation().getBlock();
        List<Block> blocks = new ArrayList<>();
        for (int y = 0; y < height; y++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) blocks.add(base.getRelative(dx, y, dz));
            }
        }
        build(p, blocks, t);
        Location top = base.getLocation().add(0.5, height, 0.5);
        top.setYaw(p.getLocation().getYaw());
        top.setPitch(p.getLocation().getPitch());
        p.teleport(top);
    }

    private static BlockFace facing(Player p) {
        Vector d = p.getLocation().getDirection();
        if (Math.abs(d.getX()) > Math.abs(d.getZ())) return d.getX() > 0 ? BlockFace.EAST : BlockFace.WEST;
        return d.getZ() > 0 ? BlockFace.SOUTH : BlockFace.NORTH;
    }

    /** A wall {@code size} wide and 4 high, two blocks behind the player. */
    private void wall(Player p, Extras.Tactical t) {
        BlockFace front = facing(p);
        BlockFace back = front.getOppositeFace();
        Block centre = p.getLocation().getBlock().getRelative(back, 2);
        BlockFace side = sideOf(front);
        int half = t.size() / 2;
        List<Block> blocks = new ArrayList<>();
        for (int w = -half; w <= half; w++) {
            for (int y = 0; y < 4; y++) blocks.add(centre.getRelative(side, w).getRelative(BlockFace.UP, y));
        }
        build(p, blocks, t);
    }

    /**
     * Pika: a {@code size}x{@code size} L-shaped wall behind the player - one wall two blocks behind, one two blocks
     * to the left, meeting at the back-left corner, 3 high.
     */
    private void bunker(Player p, Extras.Tactical t) {
        BlockFace front = facing(p);
        BlockFace back = front.getOppositeFace();
        BlockFace right = sideOf(front);
        BlockFace left = right.getOppositeFace();
        Block corner = p.getLocation().getBlock().getRelative(back, 2).getRelative(left, 2);
        int len = Math.max(2, t.size());
        List<Block> blocks = new ArrayList<>();
        for (int i = 0; i < len; i++) {
            for (int y = 0; y < 3; y++) {
                blocks.add(corner.getRelative(right, i).getRelative(BlockFace.UP, y));
                if (i > 0) blocks.add(corner.getRelative(front, i).getRelative(BlockFace.UP, y));
            }
        }
        build(p, blocks, t);
    }

    private static BlockFace sideOf(BlockFace f) {
        return switch (f) {
            case NORTH -> BlockFace.EAST;
            case SOUTH -> BlockFace.WEST;
            case EAST -> BlockFace.SOUTH;
            default -> BlockFace.NORTH;
        };
    }

    /** A cloud {@code size} blocks wide: players inside turn invisible (name tags hidden). */
    private void smoke(Player p, Extras.Tactical t) {
        Location c = p.getLocation();
        World w = c.getWorld();
        double half = t.size() / 2.0;
        int[] left = {t.seconds() * 2};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (left[0]-- <= 0) {
                task.cancel();
                return;
            }
            w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, c, 40, half / 2, 1.2, half / 2, 0.01);
            for (Player o : w.getPlayers()) {
                Location l = o.getLocation();
                if (Math.abs(l.getX() - c.getX()) <= half && Math.abs(l.getZ() - c.getZ()) <= half
                        && Math.abs(l.getY() - c.getY()) <= 3) {
                    o.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 15, 0, false, false));
                }
            }
        }, 0L, 10L);
    }

    /**
     * Xe Trượt Tuyết: a low hop forward about size blocks along the look direction (flat), no fall damage. The path
     * stays snowy for the item's seconds: enemies (not own clan / allies) walking on it get Slowness I.
     */
    private void dash(Player p, Extras.Tactical t) {
        Vector dir = p.getLocation().getDirection().setY(0);
        if (dir.lengthSquared() < 1.0E-4) dir = new Vector(0, 0, 1);
        dir.normalize().multiply(Math.max(1, t.size()) / 6.0).setY(0.35);
        p.setVelocity(dir);
        p.setFallDistance(0);
        World w = p.getWorld();
        w.playSound(p.getLocation(), "minecraft:block.note_block.chime", 1f, 1.6f);
        w.playSound(p.getLocation(), "minecraft:block.powder_snow.break", 1f, 1f);
        UUID id = p.getUniqueId();
        UUID clan = plugin.clans().clanOf(id);
        List<Location> trail = new ArrayList<>();
        int[] ticks = {0};
        int life = Math.max(1, t.seconds()) * 20 + 12;
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            int now = ticks[0]++;
            Player q = Bukkit.getPlayer(id);
            // the ride: 12 ticks of snow behind the player
            if (now < 12 && q != null && q.getWorld().equals(w)) {
                q.setFallDistance(0);
                Location at = q.getLocation();
                trail.add(at.clone());
                w.spawnParticle(Particle.SNOWFLAKE, at.clone().add(0, 0.2, 0), 6, 0.25, 0.05, 0.25, 0.01);
                w.spawnParticle(Particle.BLOCK, at.clone().add(0, 0.1, 0), 4, 0.3, 0.05, 0.3, 0,
                        Material.SNOW_BLOCK.createBlockData());
            }
            if (now >= life) {
                task.cancel();
                return;
            }
            if (now % 5 != 0 || trail.isEmpty()) return;
            for (Location l : trail) w.spawnParticle(Particle.SNOWFLAKE, l.clone().add(0, 0.15, 0), 1, 0.3, 0, 0.3, 0);
            for (Player o : w.getPlayers()) {
                if (o.getUniqueId().equals(id)) continue;
                UUID oc = plugin.clans().clanOf(o.getUniqueId());
                if (clan != null && oc != null && plugin.clans().friendly(clan, oc)) continue;
                Location ol = o.getLocation();
                for (Location l : trail) {
                    if (Math.abs(ol.getY() - l.getY()) <= 1.5 && ol.distanceSquared(l) <= 2.25) {
                        o.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 0, false, true, true));
                        break;
                    }
                }
            }
        }, 1L, 1L);
    }

    private void recallBeacon(Player p, Extras.Tactical t) {
        long now = System.currentTimeMillis();
        Object[] mark = recall.get(p.getUniqueId());
        if (mark != null && (long) mark[1] > now) {
            Location back = (Location) mark[0];
            // never across worlds (event world, outposts...), never out of a fight
            if (back.getWorld() == null || !back.getWorld().equals(p.getWorld())) {
                recall.remove(p.getUniqueId());
                plugin.messages().send(p, "recall-other-world");
                return;
            }
            if (plugin.denyInCombat(p)) return;
            recall.remove(p.getUniqueId());
            consume(p);
            tacticalUsed(p, t);
            p.teleport(back);
            p.getWorld().playSound(back, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
            plugin.messages().send(p, "recall-back");
            return;
        }
        if (onCooldown(p, "tactical:" + t.id(), t.cooldownSeconds())) return;
        recall.put(p.getUniqueId(), new Object[]{p.getLocation().clone(), now + t.seconds() * 1000L});
        p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation(), 30, 0.3, 1, 0.3, 0.02);
        plugin.messages().send(p, "recall-marked", "seconds", t.seconds());
    }

    public boolean isTemporary(BlockPos pos) {
        return temporary.contains(pos);
    }

    /** Removes every temporary block (plugin disable). */
    public void clearTemporary() {
        for (BlockPos pos : temporary) {
            Block b = pos.block();
            org.bukkit.block.data.BlockData old = replaced.get(pos);
            if (b != null) {
                if (old != null) b.setBlockData(old, false);
                else b.setType(Material.AIR, false);
            }
        }
        temporary.clear();
        lockedTemporary.clear();
        replaced.clear();
    }

    // ------------------------------------------------------------------ listeners

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        // WorldGuard (or another plugin) already denied using the item here: its message is enough
        if (event.useItemInHand() == org.bukkit.event.Event.Result.DENY) return;
        Action a = event.getAction();
        if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        GenItems.Kind kind = plugin.items().kind(item);
        if (kind == GenItems.Kind.TOTEM) {
            event.setCancelled(true);
            Extras.Totem t = plugin.items().extras().totem(plugin.items().id(item));
            // Pika: totems are placed (floating head + timer); right click in the air does nothing
            if (t != null && plugin.placedTotems() != null
                    && plugin.placedTotems().place(event.getPlayer(), t, event.getClickedBlock(), event.getBlockFace(),
                    plugin.items().totemSeconds(item, t))) {
                consume(event.getPlayer());
            }
        } else if (kind == GenItems.Kind.TACTICAL) {
            event.setCancelled(true);
            Extras.Tactical t = plugin.items().extras().tactical(plugin.items().id(item));
            // a Generator Upgrade Token on a generator is handled by the build listener
            if (t != null && t.kind() == Extras.TacticalKind.GENERATOR_UPGRADE && event.getClickedBlock() != null
                    && plugin.gens().at(BlockPos.of(event.getClickedBlock())) != null) return;
            if (t != null) useTactical(event.getPlayer(), t);
        } else if (kind == GenItems.Kind.OFFLINE_TOKEN) {
            event.setCancelled(true);
            plugin.offline().useToken(event.getPlayer());
        } else if (kind == GenItems.Kind.ENCHANT_BOOK) {
            event.setCancelled(true);
            plugin.consumables().openBook(event.getPlayer(), plugin.items().id(item));
        }
    }


    /** Players with a book use waiting for the next tick: one at a time (several clicks in one tick = one use). */
    private final java.util.Set<UUID> bookPending = new java.util.HashSet<>();

    /**
     * Enchant +1 Level book on the cursor, clicked onto an item of the player's own inventory (no menu open).
     * Owner 01/12/2026 (dupe fix): the change is written on the next tick (a cancelled click resends the old slot and
     * cursor to the client) only when nothing moved meanwhile: the same inventory view still open, the very same book
     * stack on the cursor and the very same item in the slot. Anything else (inventory closed, item shift-clicked away,
     * cursor changed) cancels it: no book spent, nothing written, so nothing can be doubled.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBookDrop(org.bukkit.event.inventory.InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof org.bukkit.entity.Player p)) return;
        ItemStack cursor = event.getCursor();
        if (!plugin.items().is(cursor, GenItems.Kind.ENCHANT_BOOK)) return;
        if (!(event.getClickedInventory() instanceof org.bukkit.inventory.PlayerInventory)) return;
        ItemStack current = event.getCurrentItem();
        if (current == null || current.getType().isAir()) return;
        // the book stays on the cursor; the click never swaps it with the item
        event.setCancelled(true);
        if (!bookPending.add(p.getUniqueId())) return;
        ItemStack before = current.clone();
        ItemStack target = current.clone();
        ItemStack book = cursor.clone();
        int slot = event.getSlot();
        var view = event.getView();
        if (!plugin.consumables().applyBook(p, plugin.items().id(book), target)) {
            bookPending.remove(p.getUniqueId());
            return;
        }
        org.bukkit.Bukkit.getScheduler().runTask(plugin, () -> {
            bookPending.remove(p.getUniqueId());
            if (!p.isOnline() || p.getOpenInventory() != view) return;
            ItemStack nowCursor = p.getItemOnCursor();
            ItemStack nowItem = p.getInventory().getItem(slot);
            if (nowCursor == null || nowCursor.getAmount() != book.getAmount() || !nowCursor.isSimilar(book)) return;
            if (nowItem == null || nowItem.getAmount() != before.getAmount() || !nowItem.isSimilar(before)) return;
            p.getInventory().setItem(slot, target);
            ItemStack left = book.clone();
            left.setAmount(book.getAmount() - 1);
            p.setItemOnCursor(left.getAmount() <= 0 ? null : left);
            p.updateInventory();
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        BlockPos pos = BlockPos.of(event.getBlock());
        if (lockedTemporary.contains(pos)) {
            // cages cannot be broken out of (they vanish by themselves)
            event.setCancelled(true);
            return;
        }
        if (temporary.remove(pos)) {
            event.setDropItems(false);
            // a broken one leaves what it replaced, not air
            org.bukkit.block.data.BlockData old = replaced.remove(pos);
            if (old != null) {
                Block b = event.getBlock();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (b.getType().isAir()) b.setBlockData(old, false);
                });
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(org.bukkit.event.entity.EntityExplodeEvent event) {
        event.blockList().removeIf(b -> lockedTemporary.contains(BlockPos.of(b)));
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(org.bukkit.event.block.BlockExplodeEvent event) {
        event.blockList().removeIf(b -> lockedTemporary.contains(BlockPos.of(b)));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        recall.remove(event.getPlayer().getUniqueId());
        // expired cooldowns / money boosts are forgotten (running ones stay: relogging does not reset them)
        long now = System.currentTimeMillis();
        cooldowns.values().removeIf(until -> until <= now);
        money.values().removeIf(m -> m[1] < now);
    }
}
