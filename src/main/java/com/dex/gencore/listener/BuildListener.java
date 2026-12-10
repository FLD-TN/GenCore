package com.dex.gencore.listener;

import com.dex.gencore.gui.ConfirmMenu;
import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Settings;
import com.dex.gencore.config.Types;
import com.dex.gencore.gui.CubeMenu;
import com.dex.gencore.gui.GenMenu;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.world.Beacons;
import com.dex.gencore.world.CubeService;
import com.dex.gencore.world.Cubes;
import com.dex.gencore.world.Generators;
import com.dex.gencore.world.Protections;
import com.dex.gencore.world.Rules;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Placing and breaking in the base world: cores, generators, protection blocks, respawn beacons, and the cube
 * rules for normal blocks (owner builds, allies cannot touch, outsiders may break but not place).
 */
public final class BuildListener implements Listener {

    private record Pending(BlockPos pos, long until) {
    }

    private final GenCorePlugin plugin;
    /** Last-break confirmation of a generator with 1 durability left. */
    private final Map<UUID, Pending> finalBreak = new HashMap<>();

    public BuildListener(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private Settings s() {
        return plugin.settings();
    }

    private boolean bypass(Player p) {
        return p.hasPermission("gencore.bypass") && p.getGameMode() == GameMode.CREATIVE;
    }

    /** Whether something of the plugin sits on this block. */
    private boolean registered(BlockPos pos) {
        return plugin.cubes().coreAt(pos) != null || plugin.gens().at(pos) != null
                || plugin.protections().at(pos) != null || physicalBeacon(pos) != null
                || plugin.turrets().at(pos) != null || plugin.bombs().mineAt(pos) != null;
    }

    /** {@code cube.lock-unclaimed}: cubes of the base world nobody owns keep the map as it is. */
    private boolean lockedWild(BlockPos pos) {
        return plugin.cfg().bool("cube.lock-unclaimed", true) && plugin.rules().isBaseWorld(pos.world());
    }

    /**
     * {@code cube.map-locked}: the base map (everything GenMap built) is never broken or built on, in any cube;
     * only utility items, protection blocks, cores (and gens / turrets / mines by their own rules) (owner 20/11/2026).
     */
    private boolean mapLocked(BlockPos pos) {
        return plugin.cfg().bool("cube.map-locked", true) && plugin.rules().isBaseWorld(pos.world());
    }

    /** In a cube nobody owns: utility items (wall signs too) and temporary tactical blocks can still be broken. */
    private boolean wildBreakable(Block block, BlockPos pos) {
        if (plugin.combatItems() != null && plugin.combatItems().isTemporary(pos)) return true;
        Material m = block.getBlockData().getPlacementMaterial();
        return plugin.cfg().list("cube.place-anywhere").contains(m.name())
                || plugin.cfg().list("cube.place-anywhere").contains(block.getType().name());
    }

    /** Spawn or a no-build area (KOTH...): tells the player and returns true (admins in creative build anyway). */
    /** Spawn / KOTH / roads: nothing placed or broken. Short texts that do not tell where the areas end. */
    private boolean noBuild(Player p, BlockPos pos, boolean place) {
        if (bypass(p)) return false;
        if (!plugin.rules().inSpawn(pos) && plugin.rules().areaAt(pos) == null) return false;
        deny(p, place ? "no-place-here" : "no-break-here");
        return true;
    }

    private UUID clanOf(Player p) {
        return plugin.clans().clanOf(p.getUniqueId());
    }

    /** Blocks generators, protection blocks and turrets keep from a cube core (core.place-gap, Pika 2). */
    private int coreGap() {
        return Math.max(0, plugin.cfg().integer("core.place-gap", plugin.cfg().integer("core.protection-gap", 2)));
    }

    /** A cube core within {@link #coreGap()} blocks. */
    private boolean nearCore(BlockPos pos) {
        return nearCore(pos, coreGap());
    }

    private boolean nearCore(BlockPos pos, int gap) {
        return gap > 0 && near(pos, gap, q -> plugin.cubes().coreAt(q) != null);
    }

    /** A generator within {@link #generatorGap()} blocks (placing a core). */
    private boolean nearGenerator(BlockPos pos) {
        int gap = generatorGap();
        return gap > 0 && near(pos, gap, q -> plugin.gens().at(q) != null);
    }

    /** Blocks a generator keeps from a cube core (core.generator-gap, owner 26/11/2026: 1, protection blocks 2). */
    private int generatorGap() {
        return Math.max(0, plugin.cfg().integer("core.generator-gap", 1));
    }

    /** A turret within 1 block of a placed block (a turret stands 2 blocks high). */
    private boolean turretAround(BlockPos pos) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = -2; dy <= 1; dy++) {
                    if (plugin.turrets().at(pos.offset(dx, dy, dz)) != null) return true;
                }
            }
        }
        return false;
    }

    /** A block of the utility list (cube.place-anywhere); wall signs count as signs. */
    private boolean utilityBlock(Material m) {
        String n = m.name().replace("_WALL_SIGN", "_SIGN");
        return plugin.cfg().list("cube.place-anywhere").contains(n);
    }

    /**
     * Not the player's own cube, one message per cause (owner 07/12/2026: players asked for clear errors with the
     * command that fixes them): {@code <item>-need-clan} without a clan, {@code <item>-no-cube} when the clan owns no
     * cube yet, {@code <item>-need-own-cube} on a cube nobody owns, {@code ally-cube} / {@code cube-not-yours} on a
     * cube of another clan.
     */
    private void denyNotOwn(Player p, BlockPos pos, String item) {
        UUID mine = clanOf(p);
        UUID owner = plugin.cubes().owner(pos);
        if (mine == null) {
            deny(p, item + "-need-clan");
        } else if (owner == null) {
            deny(p, plugin.cubes().count(mine) == 0 ? item + "-no-cube" : item + "-need-own-cube");
        } else if (!owner.equals(mine)) {
            deny(p, plugin.clans().isAlly(mine, owner) ? "ally-cube" : "cube-not-yours", "clan", plugin.clans().name(owner));
        } else {
            deny(p, "no-place-here");
        }
    }

    private void deny(Player p, String key, Object... ph) {
        plugin.messages().send(p, key, ph);
        plugin.sounds().error(p);
    }

    private static void give(Player p, ItemStack item, Location fallback) {
        for (ItemStack left : p.getInventory().addItem(item).values()) {
            fallback.getWorld().dropItemNaturally(fallback, left);
        }
    }

    // ================================================================== placing

    /**
     * Checks only: nothing is saved here because another plugin (anti-cheat, protection) may still cancel the event
     * after this one; generators, cores, protection blocks and beacons are recorded in {@link #onPlaced} (MONITOR).
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Player p = event.getPlayer();
        Block block = event.getBlockPlaced();
        BlockPos pos = BlockPos.of(block);
        ItemStack hand = event.getItemInHand();
        GenItems.Kind kind = plugin.items().kind(hand);
        if (plugin.resetService().resetting()) {
            event.setCancelled(true);
            return;
        }
        if (kind == GenItems.Kind.DROP || kind == GenItems.Kind.MENU) {
            event.setCancelled(true);
            return;
        }
        if (bypass(p) && kind == null) return;
        if (!bypass(p) && turretAround(pos)) {
            event.setCancelled(true);
            deny(p, "turret-no-build-near");
            return;
        }
        if (noBuild(p, pos, true)) {
            event.setCancelled(true);
            return;
        }
        boolean base = plugin.rules().isBaseWorld(pos.world());
        if (kind != null && kind != GenItems.Kind.PICKAXE && !base) {
            event.setCancelled(true);
            deny(p, "only-base-world");
            return;
        }
        if (plugin.turrets().at(pos) != null || plugin.turrets().at(pos.offset(0, -1, 0)) != null) {
            event.setCancelled(true);
            deny(p, "turret-no-space");
            return;
        }
        if (kind == GenItems.Kind.CORE) {
            checkCore(event, p, block);
            return;
        }
        Rules.Relation rel = plugin.rules().relation(p.getUniqueId(), pos);
        // Pika: utility items (ladder, scaffolding, chest...) can be placed in any cube, so players can build
        // up through other teams' cubes to claim the empty cubes above
        boolean utility = kind == null && plugin.cfg().list("cube.place-anywhere").contains(hand.getType().name());
        // utility items go in any cube, during peace and shields too (owner 19/11/2026)
        // Pika: a cube nobody owns takes only utility items (and the core that claims it)
        // and no normal block at all goes into the base map (it could never be broken again)
        if (kind == null && !utility && (mapLocked(pos) || (rel == Rules.Relation.UNCLAIMED && lockedWild(pos)))) {
            event.setCancelled(true);
            deny(p, "block-no-place");
            return;
        }
        if (!utility && (rel == Rules.Relation.ALLY || (rel == Rules.Relation.OUTSIDER && !s().outsiderPlace()))) {
            if (!bypass(p)) {
                event.setCancelled(true);
                deny(p, rel == Rules.Relation.ALLY ? "ally-cube" : "cube-not-yours",
                        "clan", plugin.clans().name(plugin.cubes().owner(pos)));
                return;
            }
        }
        if (kind == null) return;
        switch (kind) {
            case GENERATOR -> checkGenerator(event, p, pos, hand, rel);
            case PROTECTION -> checkProtection(event, p, pos, hand, rel);
            case BEACON_CLAN -> {
                // the team respawn beacon was removed (18/11): the clan home of GenClans replaces it
                event.setCancelled(true);
                deny(p, "beacon-clan-removed");
            }
            case BEACON_PERSONAL -> {
                event.setCancelled(true);
                if (rel != Rules.Relation.OWNER) {
                    denyNotOwn(p, pos, "beacon");
                    return;
                }
                // owner 27/11/2026: used like a consumable: no block, the spot is saved, the item is used up
                ItemStack used = event.getItemInHand();
                if (p.getGameMode() != GameMode.CREATIVE) {
                    ItemStack inHand = p.getInventory().getItem(event.getHand());
                    if (inHand != null && inHand.isSimilar(used)) {
                        inHand.setAmount(inHand.getAmount() - 1);
                        p.getInventory().setItem(event.getHand(), inHand.getAmount() > 0 ? inHand : null);
                    }
                }
                placeBeacon(p, pos, kind);
            }
            case TURRET -> event.setCancelled(true);
            case TOTEM, TACTICAL, OFFLINE_TOKEN, SELL_WAND, OFFLINE_UPGRADE -> event.setCancelled(true);
            default -> {
            }
        }
    }

    /** The place went through every plugin: record what was placed. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlaced(BlockPlaceEvent event) {
        Player p = event.getPlayer();
        Block block = event.getBlockPlaced();
        BlockPos pos = BlockPos.of(block);
        ItemStack hand = event.getItemInHand();
        GenItems.Kind kind = plugin.items().kind(hand);
        if (kind == null) return;
        switch (kind) {
            case CORE -> placeCore(event, p, block);
            case GENERATOR -> placeGenerator(p, pos, hand);
            case PROTECTION -> {
                Types.Protection type = plugin.types().protection(plugin.items().id(hand));
                // a worn block lifted earlier keeps its hits left
                if (type != null) plugin.protections().add(pos, type.id(), plugin.items().protectionHits(hand, type), clanOf(p));
            }
            case BEACON_PERSONAL -> placeBeacon(p, pos, kind);
            default -> {
            }
        }
    }

    private void checkCore(BlockPlaceEvent event, Player p, Block block) {
        if (s().requireClan() && clanOf(p) == null) {
            event.setCancelled(true);
            deny(p, "need-clan");
            return;
        }
        UUID clan = clanOf(p);
        int gap = plugin.cfg().integer("core.protection-gap", 2);
        if (gap > 0 && near(BlockPos.of(block), gap, q -> plugin.protections().at(q) != null)) {
            event.setCancelled(true);
            deny(p, "core-near-protection", "blocks", gap);
            return;
        }
        // the same gap the other way: a core is never placed next to a generator (core.generator-gap)
        if (nearGenerator(BlockPos.of(block))) {
            event.setCancelled(true);
            deny(p, "core-near-generator", "blocks", generatorGap());
            return;
        }
        CubeService.ClaimResult r = plugin.cubeService().check(p, block);
        if (r != CubeService.ClaimResult.OK) {
            event.setCancelled(true);
            claimDenied(p, r, clan, block);
            return;
        }
        if (!bypass(p) && !plugin.clans().can(p.getUniqueId(), "PLACE_CORE")) {
            event.setCancelled(true);
            deny(p, "core-no-place-permission");
            return;
        }
        // the core is placed only after "Bạn chắc chứ?" (the event is cancelled, the block placed by hand then)
        event.setCancelled(true);
        org.bukkit.inventory.EquipmentSlot hand = event.getHand();
        org.bukkit.block.data.BlockData data = event.getBlockPlaced().getBlockData().clone();
        org.bukkit.Location at = block.getLocation();
        CubePos c = BlockPos.of(block).cube();
        ConfirmMenu.ask(plugin, p, "place-core", c.minX() + " " + c.minY() + " " + c.minZ(),
                Numbers.money(clan == null ? 0 : plugin.cubeService().extraFee(clan)),
                // next tick: with the prompt off in /settings the action runs inside this BlockPlaceEvent, while the
                // core block still stands in the world (the cancel reverts it only afterwards), so every check failed
                () -> plugin.getServer().getScheduler().runTask(plugin, () -> placeConfirmed(p, at, hand, data)),
                null, null);
    }

    /** "Bạn chắc chứ?" said yes: every check again (things may have changed), then the core is placed. */
    private void placeConfirmed(Player p, org.bukkit.Location at, org.bukkit.inventory.EquipmentSlot hand,
                                org.bukkit.block.data.BlockData data) {
        if (!p.isOnline()) return;
        Block block = at.getBlock();
        ItemStack item = p.getInventory().getItem(hand);
        if (!plugin.items().is(item, GenItems.Kind.CORE) || !(block.getType().isAir() || block.isReplaceable())
                || p.getWorld() != at.getWorld() || p.getLocation().distanceSquared(at.clone().add(0.5, 0.5, 0.5)) > 100) {
            deny(p, "core-place-gone");
            return;
        }
        UUID clan = clanOf(p);
        if (s().requireClan() && clan == null) {
            deny(p, "need-clan");
            return;
        }
        if (!bypass(p) && !plugin.clans().can(p.getUniqueId(), "PLACE_CORE")) {
            deny(p, "core-no-place-permission");
            return;
        }
        int gap = plugin.cfg().integer("core.protection-gap", 2);
        if (gap > 0 && near(BlockPos.of(block), gap, q -> plugin.protections().at(q) != null)) {
            deny(p, "core-near-protection", "blocks", gap);
            return;
        }
        if (nearGenerator(BlockPos.of(block))) {
            deny(p, "core-near-generator", "blocks", generatorGap());
            return;
        }
        org.bukkit.block.data.BlockData before = block.getBlockData();
        block.setBlockData(data, false);
        CubeService.ClaimResult r = plugin.cubeService().claim(p, block);
        if (r != CubeService.ClaimResult.OK) {
            block.setBlockData(before, false);
            claimDenied(p, r, clan, block);
            return;
        }
        if (p.getGameMode() != org.bukkit.GameMode.CREATIVE) item.setAmount(item.getAmount() - 1);
        CubePos c = BlockPos.of(block).cube();
        if (clan != null) {
            plugin.cubeService().tellClan(clan, "core-placed-clan", p.getName(), c);
            // Pika: "You now own N cube cores. The next one will cost $X"
            int owned = plugin.cubes().count(clan);
            int max = plugin.cubeService().maxCubes();
            if (max > 0 && owned >= max) plugin.messages().send(p, "core-next-max", "count", owned, "max", max);
            else plugin.messages().send(p, "core-next-price", "count", owned,
                    "price", Numbers.money(plugin.cubeService().feeFor(owned)));
        } else {
            plugin.messages().send(p, "cube-claimed", "x", c.minX(), "y", c.minY(), "z", c.minZ());
        }
        plugin.sounds().success(p);
    }

    private void claimDenied(Player p, CubeService.ClaimResult r, UUID clan, Block block) {
        switch (r) {
            case NEAR_AREA -> {
                com.dex.gencore.config.MapArea.Area a = plugin.rules().cubeNearArea(BlockPos.of(block).cube());
                deny(p, "cube-near-area", "name", a == null ? "" : a.name());
            }
            case WRONG_WORLD -> deny(p, "only-base-world");
            case NO_CLAN -> deny(p, "need-clan");
            case TAKEN -> {
                UUID owner = plugin.cubes().owner(BlockPos.of(block));
                deny(p, "cube-taken", "clan", owner == null ? "?" : plugin.clans().name(owner));
            }
            case NEAR_SPAWN -> deny(p, "cube-near-spawn");
            case OUTSIDE_MAP -> {
                String why = plugin.rules().outsideReason(BlockPos.of(block).cube());
                com.dex.gencore.config.MapArea m = plugin.map();
                if ("low".equals(why)) deny(p, "cube-too-low", "y", m.minY());
                else if ("high".equals(why)) deny(p, "cube-too-high", "y", m.maxY());
                else deny(p, "cube-outside-map");
            }
            case CORE_BLOCKED -> deny(p, "core-walled-in");
            case UNBREAKABLE -> deny(p, "cube-unbreakable");
            case MAX_CUBES -> deny(p, "core-max", "max", plugin.cubeService().maxCubes());
            case NO_MONEY -> deny(p, "core-fee", "fee", plugin.cubeService().feeText(clan),
                    "balance", Numbers.money(plugin.money().balance(p)));
            default -> {
            }
        }
    }

    private void placeCore(BlockPlaceEvent event, Player p, Block block) {
        if (s().requireClan() && clanOf(p) == null) {
            event.setCancelled(true);
            deny(p, "need-clan");
            return;
        }
        UUID clan = clanOf(p);
        // Pika: a core needs 2 blocks of space from any protection block
        int gap = plugin.cfg().integer("core.protection-gap", 2);
        if (gap > 0 && near(BlockPos.of(block), gap, q -> plugin.protections().at(q) != null)) {
            event.setCancelled(true);
            deny(p, "core-near-protection", "blocks", gap);
            return;
        }
        // the same gap the other way: a core is never placed next to a generator (core.generator-gap)
        if (nearGenerator(BlockPos.of(block))) {
            event.setCancelled(true);
            deny(p, "core-near-generator", "blocks", generatorGap());
            return;
        }
        CubeService.ClaimResult r = plugin.cubeService().claim(p, block);
        if (r == CubeService.ClaimResult.OK) {
            CubePos c = BlockPos.of(block).cube();
            plugin.messages().send(p, "cube-claimed", "x", c.minX(), "y", c.minY(), "z", c.minZ());
            plugin.sounds().success(p);
            return;
        }
        // changed between the check and now (should not happen in one tick): the core is not placed
        event.setCancelled(true);
        claimDenied(p, r, clan, block);
    }

    /** Whether a block within {@code r} blocks (a cube of side 2r+1, itself excluded) matches. */
    private static boolean near(BlockPos c, int r, java.util.function.Predicate<BlockPos> test) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if ((dx != 0 || dy != 0 || dz != 0) && test.test(c.offset(dx, dy, dz))) return true;
                }
            }
        }
        return false;
    }

    private void checkGenerator(BlockPlaceEvent event, Player p, BlockPos pos, ItemStack hand, Rules.Relation rel) {
        Types.Generator type = plugin.types().generator(plugin.items().id(hand));
        if (type == null) {
            event.setCancelled(true);
            return;
        }
        // owner 30/11/2026: a Generators of a later week (crate, gift) waits for its week
        if (type.unlockWeek() > plugin.week().week()) {
            event.setCancelled(true);
            deny(p, "place-locked-week", "week", type.unlockWeek(), "now", plugin.week().week());
            return;
        }
        if (rel != Rules.Relation.OWNER) {
            event.setCancelled(true);
            denyNotOwn(p, pos, "gen");
            return;
        }
        CubePos cube = pos.cube();
        if (plugin.gens().countIn(cube) >= s().gensPerCube()) {
            event.setCancelled(true);
            deny(p, "gen-cube-full", "max", s().gensPerCube());
            return;
        }
        Cubes.Claim claim = plugin.cubes().claim(cube);
        if (nearCore(pos, generatorGap())) {
            event.setCancelled(true);
            deny(p, "near-core", "blocks", generatorGap());
            return;
        }
        int limit = plugin.genLimit(p);
        if (plugin.gens().countOwnedBy(p.getUniqueId()) >= limit) {
            event.setCancelled(true);
            deny(p, "gen-limit", "limit", limit, "count", plugin.gens().countOwnedBy(p.getUniqueId()));
            return;
        }
        // a core must never be walled in by generators (N1)

    }

    private void placeGenerator(Player p, BlockPos pos, ItemStack hand) {
        Types.Generator type = plugin.types().generator(plugin.items().id(hand));
        if (type == null) return;
        int durability = plugin.items().durability(hand);
        var placed = plugin.gens().add(pos, type.id(), durability, p.getUniqueId(), clanOf(p), System.currentTimeMillis());
        if (plugin.items().offlineGenerator(hand)) plugin.gens().setOffline(placed, true);
        // Pika: placing a generator with its last durability warns that picking it up breaks it
        if (durability <= 1) plugin.messages().send(p, "gen-place-last", "name", type.name());
        plugin.messages().send(p, "gen-placed", "name", type.name(),
                "count", plugin.gens().countOwnedBy(p.getUniqueId()), "limit", plugin.genLimit(p));
    }

    private void checkProtection(BlockPlaceEvent event, Player p, BlockPos pos, ItemStack hand, Rules.Relation rel) {
        Types.Protection type = plugin.types().protection(plugin.items().id(hand));
        if (type == null) {
            event.setCancelled(true);
            return;
        }
        if (rel != Rules.Relation.OWNER) {
            event.setCancelled(true);
            denyNotOwn(p, pos, "protection");
            return;
        }
        if (nearCore(pos)) {
            event.setCancelled(true);
            deny(p, "near-core", "blocks", coreGap());
            return;
        }
        // Pika 07/2026: at most 10 fence gates and 10 pressure plates per cube (cheap blocks with many hits)
        String group = limitGroup(type.material());
        if (group != null) {
            int max = plugin.cfg().integer("protection.per-cube-limits." + group, 10);
            if (max >= 0 && plugin.protections().countIn(pos.cube(), b -> {
                Types.Protection t = plugin.types().protection(b.type());
                return t != null && group.equals(limitGroup(t.material()));
            }) >= max) {
                event.setCancelled(true);
                deny(p, "protection-cube-limit", "max", max, "name", type.name());
            }
        }
    }

    /** Group of {@code protection.per-cube-limits}: FENCE_GATE, PRESSURE_PLATE, or {@code null}. */
    private String limitGroup(Material m) {
        String n = m.name();
        for (String g : plugin.cfg().keys("protection.per-cube-limits")) if (n.endsWith(g)) return g;
        if (!plugin.cfg().has("protection.per-cube-limits")) {
            if (n.endsWith("FENCE_GATE")) return "FENCE_GATE";
            if (n.endsWith("PRESSURE_PLATE")) return "PRESSURE_PLATE";
        }
        return null;
    }

    private void placeTurret(BlockPlaceEvent event, Player p, BlockPos pos, ItemStack hand, Rules.Relation rel) {
        com.dex.gencore.config.Extras.Turret type = plugin.items().extras().turret(plugin.items().id(hand));
        if (type == null) {
            event.setCancelled(true);
            return;
        }
        if (type.unlockWeek() > plugin.week().week()) {
            event.setCancelled(true);
            deny(p, "place-locked-week", "week", type.unlockWeek(), "now", plugin.week().week());
            return;
        }
        if (rel != Rules.Relation.OWNER) {
            event.setCancelled(true);
            denyNotOwn(p, pos, "turret");
            return;
        }
        int max = plugin.turretService().maxPerCube();
        if (plugin.turrets().in(pos.cube()).size() >= max) {
            event.setCancelled(true);
            deny(p, "turret-cube-full", "max", max);
            return;
        }
        plugin.turrets().add(pos, type.id(), type.health(), clanOf(p), p.getUniqueId());
        plugin.messages().send(p, "turret-placed", "name", type.name());
    }

    private void placeBeacon(Player p, BlockPos pos, GenItems.Kind kind) {
        Beacons.Beacon old = plugin.beacons().set(Beacons.Kind.PERSONAL, p.getUniqueId(), pos);
        if (old != null && !old.pos().equals(pos)) {
            Block ob = old.pos().block();
            // a beacon block of the old kind (before 27/11/2026) goes back to the bag; a saved spot is just replaced
            if (ob != null && ob.getType() == s().personalBeaconMaterial()) {
                ob.setType(Material.AIR, false);
                give(p, plugin.items().personalBeacon(), p.getLocation());
                plugin.messages().send(p, "beacon-moved");
            } else {
                plugin.messages().send(p, "beacon-replaced");
            }
        }
        plugin.messages().send(p, "beacon-personal-set");
        plugin.sounds().success(p);
        p.getWorld().spawnParticle(org.bukkit.Particle.HAPPY_VILLAGER, pos.center(), 20, 0.4, 0.5, 0.4, 0);
    }

    /** A respawn beacon standing as a block here (the old kind); saved spots are no block. */
    private Beacons.Beacon physicalBeacon(BlockPos pos) {
        Beacons.Beacon b = plugin.beacons().at(pos);
        if (b == null) return null;
        Block block = pos.block();
        return block != null && block.getType() == s().personalBeaconMaterial() ? b : null;
    }

    // ================================================================== breaking

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(BlockDamageEvent event) {
        Player p = event.getPlayer();
        BlockPos pos = BlockPos.of(event.getBlock());
        UUID mine = clanOf(p);
        if (mine == null) return;
        Protections.Block pb = protectionAt(event.getBlock());
        if (pb != null && mine.equals(pb.clan()) && plugin.rules().active(pos, pb.clan())) {
            event.setInstaBreak(true);
            return;
        }
        // generators are mined like the vanilla block (its hardness, a pickaxe of the right tier) (owner 20/11/2026)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player p = event.getPlayer();
        Block block = event.getBlock();
        BlockPos pos = BlockPos.of(block);
        if (plugin.resetService().resetting()) {
            event.setCancelled(true);
            return;
        }
        if (noBuild(p, pos, false)) {
            event.setCancelled(true);
            return;
        }
        Cubes.Claim core = plugin.cubes().coreAt(pos);
        if (core != null) {
            breakCore(event, p, core);
            return;
        }
        Generators.Placed gen = plugin.gens().at(pos);
        if (gen != null) {
            breakGenerator(event, p, gen);
            return;
        }
        Protections.Block pb = protectionAt(block);
        if (pb != null) {
            breakProtection(event, p, pb);
            return;
        }
        Beacons.Beacon beacon = physicalBeacon(pos);
        if (beacon != null) {
            breakBeacon(event, p, beacon);
            return;
        }
        com.dex.gencore.world.Turrets.Turret turret = plugin.turrets().at(pos);
        if (turret != null) {
            breakTurret(event, p, turret);
            return;
        }
        com.dex.gencore.defense.BombService.Mine mine = plugin.bombs().mineAt(pos);
        if (mine != null) {
            if (!bypass(p) && !p.getUniqueId().equals(mine.owner()) && !friendlyTo(p, mine.clan())
                    && !plugin.raidGate().allow(p, mine.clan(), mine.pos(), plugin.raidGate().what("mine"))) {
                event.setCancelled(true);
                return;
            }
            event.setDropItems(false);
            plugin.bombs().mineRemoved(pos);
            return;
        }
        if (bypass(p)) return;
        Rules.Relation rel = plugin.rules().relation(p.getUniqueId(), pos);
        // Pika: the walls of a cube nobody owns cannot be broken (utility items and tactical blocks can)
        // the base map never breaks, owned cube or not: only utility items and tactical blocks
        if ((mapLocked(pos) || (rel == Rules.Relation.UNCLAIMED && lockedWild(pos))) && !wildBreakable(block, pos)) {
            event.setCancelled(true);
            deny(p, "block-no-break");
            return;
        }
        // utility items (ladders, chests...) break anywhere, during peace and shields too (owner 19/11/2026)
        if (rel == Rules.Relation.OUTSIDER && utilityBlock(event.getBlock().getType())) return;
        if (rel == Rules.Relation.ALLY) {
            event.setCancelled(true);
            deny(p, "ally-cube", "clan", plugin.clans().name(plugin.cubes().owner(pos)));
        } else if (rel == Rules.Relation.OUTSIDER && !s().outsiderBreakNormal()) {
            event.setCancelled(true);
            deny(p, "cube-not-yours-break", "clan", plugin.clans().name(plugin.cubes().owner(pos)));
        } else if (rel == Rules.Relation.OUTSIDER && !plugin.raidGate().allow(p, plugin.cubes().owner(pos), pos,
                plugin.raidGate().what("block"))) {
            // peace / shield: other teams' cubes cannot be touched at all
            event.setCancelled(true);
        }
    }

    private boolean friendlyTo(Player p, UUID clan) {
        UUID mine = clanOf(p);
        return mine != null && clan != null && plugin.clans().friendly(mine, clan);
    }

    private void breakTurret(BlockBreakEvent event, Player p, com.dex.gencore.world.Turrets.Turret t) {
        com.dex.gencore.config.Extras.Turret type = plugin.items().extras().turret(t.type());
        if (bypass(p) || type == null) {
            plugin.turretService().removeHologram(t);
            plugin.turrets().remove(t.pos());
            event.setDropItems(false);
            return;
        }
        Rules.Relation rel = plugin.rules().relationTo(p.getUniqueId(), t.clan());
        if (rel == Rules.Relation.OWNER) {
            plugin.turretService().removeHologram(t);
            plugin.turrets().remove(t.pos());
            event.setDropItems(false);
            if (t.health() >= type.health()) {
                give(p, plugin.items().turret(type), event.getBlock().getLocation().add(0.5, 0.5, 0.5));
            } else {
                plugin.messages().send(p, "turret-damaged-lost");
            }
            return;
        }
        event.setCancelled(true);
        if (rel == Rules.Relation.ALLY) {
            deny(p, "ally-cube", "clan", plugin.clans().name(t.clan()));
            return;
        }
        if (!plugin.raidGate().allow(p, t.clan(), t.pos(), type.name())) return;
        int dmg = plugin.turretService().hitDamage(p);
        if (dmg <= 0) return;
        p.damageItemStack(EquipmentSlot.HAND, 1);
        plugin.turretService().damage(t, dmg, p);
    }

    private void breakCore(BlockBreakEvent event, Player p, Cubes.Claim claim) {
        if (bypass(p)) {
            event.setDropItems(false);
            plugin.cubeService().remove(claim, false);
            return;
        }
        Rules.Relation rel = plugin.rules().relationTo(p.getUniqueId(), claim.clan());
        if (rel == Rules.Relation.OWNER) {
            // own core: give the cube up after "Bạn chắc chứ?" (BREAK_CORE clan permission)
            event.setCancelled(true);
            if (!plugin.clans().can(p.getUniqueId(), "BREAK_CORE")) {
                deny(p, "core-no-break-permission");
                return;
            }
            CubePos c = claim.cube();
            ConfirmMenu.ask(plugin, p, "break-core", c.minX() + " " + c.minY() + " " + c.minZ(), "",
                    () -> plugin.cubeService().unclaimByOwner(p, claim), null, null);
            return;
        }
        if (rel == Rules.Relation.ALLY) {
            event.setCancelled(true);
            deny(p, "ally-cube", "clan", plugin.clans().name(claim.clan()));
            return;
        }
        if (!plugin.raidGate().allow(p, claim.clan(), claim.core(), plugin.raidGate().what("core"))) {
            event.setCancelled(true);
            return;
        }
        event.setDropItems(false);
        plugin.cubeService().coreBroken(p, claim);
    }

    private void breakGenerator(BlockBreakEvent event, Player p, Generators.Placed g) {
        Types.Generator type = plugin.types().generator(g.type());
        UUID mine = clanOf(p);
        UUID cubeOwner = plugin.cubes().owner(g.pos());
        boolean ownClan = mine != null && mine.equals(g.clan());
        event.setCancelled(true);
        if (type == null) {
            plugin.gens().remove(g.pos());
            event.getBlock().setType(Material.AIR);
            return;
        }
        if (ownClan && (cubeOwner == null || cubeOwner.equals(g.clan()))) {
            // only a generator pickaxe of the shop takes a generator out (it drops on the ground)
            ItemStack tool = p.getInventory().getItemInMainHand();
            Types.Pickaxe pick = plugin.items().generatorPickaxe(tool);
            if (pick == null) {
                deny(p, "gen-need-pickaxe");
                return;
            }
            if (pick.maxTier() < type.tier()) {
                deny(p, "gen-pickaxe-too-weak", "name", type.name());
                return;
            }
            pickUp(p, g, type, event.getBlock());
            return;
        }
        if (cubeOwner != null && cubeOwner.equals(g.clan())) {
            deny(p, "gen-break-core-first");
            return;
        }
        if (mine != null && plugin.clans().isAlly(mine, g.clan())) {
            deny(p, "ally-cube", "clan", plugin.clans().name(g.clan()));
            return;
        }
        if (!plugin.raidGate().allow(p, g.clan(), BlockPos.of(event.getBlock()), type.name())) return;
        ItemStack tool = p.getInventory().getItemInMainHand();
        Types.Pickaxe pick = plugin.items().generatorPickaxe(tool);
        if (pick == null || pick.maxTier() < type.tier()) {
            deny(p, "gen-pickaxe-too-weak", "name", type.name());
            return;
        }
        steal(p, g, type, event.getBlock());
    }

    /** The owner's clan lifts a generator: one durability lost, the last one asks for a second break. */
    private void pickUp(Player p, Generators.Placed g, Types.Generator type, Block block) {
        int left = g.durability() - 1;
        if (left <= 0) {
            // Pika: "Are you sure? ... it will break if you pick it up"
            ConfirmMenu.ask(plugin, p, "gen-break-last", type.name(), "", () -> {
                Generators.Placed now = plugin.gens().at(g.pos());
                if (now != g) return; // gone or changed meanwhile
                plugin.gens().remove(g.pos());
                Block b = g.pos().block();
                if (b != null) b.setType(Material.AIR);
                plugin.messages().send(p, "gen-destroyed", "name", type.name());
            }, null, null);
            return;
        }
        plugin.gens().remove(g.pos());
        block.setType(Material.AIR);
        // dropped where it stood, like a mined block (Pika)
        block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5),
                plugin.items().generator(type, left, g.offline()));
        plugin.messages().send(p, "gen-picked-up", "name", type.name(), "durability", left,
                "max_durability", type.durability());
    }

    /** A raider takes a generator of a cube that lost its core. */
    private void steal(Player p, Generators.Placed g, Types.Generator type, Block block) {
        int left = g.durability() - 1;
        plugin.gens().remove(g.pos());
        block.setType(Material.AIR);
        p.damageItemStack(EquipmentSlot.HAND, 1);
        Location at = block.getLocation().add(0.5, 0.5, 0.5);
        if (left > 0) {
            at.getWorld().dropItemNaturally(at, plugin.items().generator(type, left, g.offline()));
            plugin.messages().send(p, "gen-stolen", "name", type.name(), "durability", left);
        } else {
            plugin.messages().send(p, "gen-shattered", "name", type.name());
        }
        Player owner = Bukkit.getPlayer(g.owner());
        if (owner != null) {
            plugin.messages().send(owner, "gen-stolen-notify", "name", type.name(), "player", p.getName(),
                    "x", g.pos().x(), "y", g.pos().y(), "z", g.pos().z());
        } else {
            // shown at the next join ("While you were offline", Pika)
            plugin.offlineRaids().add(g.owner(), left > 0 ? "offline-raid-gen-stolen" : "offline-raid-gen-shattered",
                    "name", type.name(), "player", p.getName(), "x", g.pos().x(), "y", g.pos().y(), "z", g.pos().z());
        }
    }

    private void breakProtection(BlockBreakEvent event, Player p, Protections.Block pb) {
        Types.Protection type = plugin.types().protection(pb.type());
        boolean active = plugin.rules().active(pb.pos(), pb.clan());
        boolean defended = plugin.raidGate().defenses();
        Rules.Relation relation = plugin.rules().relationTo(p.getUniqueId(), pb.clan());
        if (!defended && relation == Rules.Relation.OUTSIDER && plugin.raidGate().blocked(pb.clan()) == null) {
            // End of the Week: protection blocks are only decoration
            plugin.protections().remove(pb.pos());
            event.setDropItems(false);
            return;
        }
        if (bypass(p) || !active || type == null) {
            plugin.protections().remove(pb.pos());
            event.setDropItems(false);
            return;
        }
        Rules.Relation rel = plugin.rules().relationTo(p.getUniqueId(), pb.clan());
        if (rel == Rules.Relation.OWNER) {
            plugin.protections().remove(pb.pos());
            event.setDropItems(false);
            // owner 30/11/2026: a worn block (TNT, bombs, raiders) still goes back to the bag, with the hits it has
            // left (no repair by lifting it); protection.return-damaged is no longer used
            give(p, plugin.items().protection(type, 1, pb.hits()), event.getBlock().getLocation().add(0.5, 0.5, 0.5));
            return;
        }
        event.setCancelled(true);
        if (rel == Rules.Relation.ALLY) {
            deny(p, "ally-cube", "clan", plugin.clans().name(pb.clan()));
            return;
        }
        if (!plugin.raidGate().allow(p, pb.clan(), pb.pos(), type.name())) return;
        // Strength (pickaxe enchant, Pika): 1 more hit per level
        int left = plugin.protections().hit(pb, 1 + com.dex.gencore.item.CustomEnchants.strength(
                p.getInventory().getItemInMainHand()));
        p.damageItemStack(EquipmentSlot.HAND, 1);
        p.sendActionBar(com.dex.gencore.util.Text.color(com.dex.gencore.util.Text.fill(s().protectionActionbar(),
                "name", type.name(), "hits", Numbers.grouped(left), "max", Numbers.grouped(type.hits()))));
        if (left <= 0) event.getBlock().setType(Material.AIR);
    }

    private void breakBeacon(BlockBreakEvent event, Player p, Beacons.Beacon b) {
        UUID mine = clanOf(p);
        boolean own = b.kind() == Beacons.Kind.PERSONAL ? b.owner().equals(p.getUniqueId())
                : mine != null && mine.equals(b.owner());
        UUID beaconClan = b.kind() == Beacons.Kind.PERSONAL ? plugin.clans().clanOf(b.owner()) : b.owner();
        if (!own && !bypass(p) && mine != null && beaconClan != null
                && (mine.equals(beaconClan) || plugin.clans().isAlly(mine, beaconClan))) {
            event.setCancelled(true);
            deny(p, "beacon-not-yours");
            return;
        }
        if (!own && !bypass(p) && beaconClan != null && !plugin.raidGate().allow(p, beaconClan, b.pos(),
                plugin.raidGate().what("beacon"))) {
            event.setCancelled(true);
            return;
        }
        plugin.beacons().remove(b.pos());
        event.setDropItems(false);
        if (own) {
            give(p, plugin.items().personalBeacon(),
                    event.getBlock().getLocation().add(0.5, 0.5, 0.5));
        }
    }

    // ================================================================== using

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() == Action.PHYSICAL && event.getClickedBlock() != null
                && event.getClickedBlock().getType().name().endsWith("_PRESSURE_PLATE")) {
            Protections.Block plate = plugin.protections().at(BlockPos.of(event.getClickedBlock()));
            if (plate != null && !bypass(event.getPlayer())) {
                UUID mine = clanOf(event.getPlayer());
                if (mine == null || !mine.equals(plate.clan())) event.setCancelled(true);
            }
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        Block block = event.getClickedBlock();
        if (block == null) return;
        BlockPos pos = BlockPos.of(block);
        Player p = event.getPlayer();
        // a placed respawn beacon (BEACON block) does not open the vanilla beacon window
        if (physicalBeacon(pos) != null) event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        Generators.Placed g = plugin.gens().at(pos);
        if (g != null) {
            event.setCancelled(true);
            UUID mine = clanOf(p);
            if (mine == null || !mine.equals(g.clan())) return;
            ItemStack hand = p.getInventory().getItemInMainHand();
            if (plugin.items().is(hand, GenItems.Kind.OFFLINE_UPGRADE)) {
                applyOffline(p, g, hand);
                return;
            }
            if (plugin.items().is(hand, GenItems.Kind.TACTICAL)) {
                var t = plugin.items().extras().tactical(plugin.items().id(hand));
                if (t != null && t.kind() == com.dex.gencore.config.Extras.TacticalKind.GENERATOR_UPGRADE) {
                    plugin.consumables().upgradeGenerator(p, g, hand);
                    return;
                }
            }
            if (p.isSneaking()) quickUpgrade(p, g);
            else new GenMenu(plugin, p, g).open();
            return;
        }
        Cubes.Claim core = plugin.cubes().coreAt(pos);
        if (core != null) {
            event.setCancelled(true);
            UUID mine = clanOf(p);
            // only the own clan sees something (another clan's core: nothing)
            if (mine != null && mine.equals(core.clan())) new CubeMenu(plugin, p, core).open();
            return;
        }
        if (physicalBeacon(pos) != null || plugin.turrets().at(pos) != null) {
            event.setCancelled(true);
            return;
        }
        // doors, trapdoors, fence gates, buttons placed as protection blocks: only their team uses them
        if (usable(block) && !bypass(p) && plugin.rules().isBaseWorld(pos.world())) {
            UUID owner = plugin.cubes().owner(pos);
            UUID mine = clanOf(p);
            boolean friend = owner != null && mine != null && (owner.equals(mine) || plugin.clans().friendly(mine, owner));
            if (owner != null && !friend && plugin.raidGate().blocked(owner) != null) {
                event.setCancelled(true);
                plugin.messages().actionbar(p, "door-raid-blocked");
                return;
            }
        }
        Protections.Block pb = protectionAt(block);
        if (pb != null && usable(block) && !bypass(p)) {
            UUID mine = clanOf(p);
            if (mine == null || !mine.equals(pb.clan())) {
                event.setCancelled(true);
                plugin.messages().actionbar(p, "protection-team-only");
            }
        }
    }

    private static boolean usable(Block b) {
        var data = b.getBlockData();
        return data instanceof org.bukkit.block.data.type.Door || data instanceof org.bukkit.block.data.type.TrapDoor
                || data instanceof org.bukkit.block.data.type.Gate || data instanceof org.bukkit.block.data.type.Switch;
    }

    /** The protection block at a block; the top half of a door counts as its bottom half. */
    private Protections.Block protectionAt(Block b) {
        Protections.Block pb = plugin.protections().at(BlockPos.of(b));
        if (pb != null) return pb;
        if (b.getBlockData() instanceof org.bukkit.block.data.type.Door door
                && door.getHalf() == org.bukkit.block.data.Bisected.Half.TOP) {
            return plugin.protections().at(BlockPos.of(b.getRelative(0, -1, 0)));
        }
        return null;
    }

    /** Pika: right click a generator of the team with an Offline Generator Upgrade. */
    private void applyOffline(Player p, Generators.Placed g, ItemStack hand) {
        Types.Generator type = plugin.types().generator(g.type());
        String name = type == null ? g.type() : type.name();
        if (g.offline()) {
            deny(p, "offline-upgrade-already", "name", name);
            return;
        }
        hand.setAmount(hand.getAmount() - 1);
        plugin.gens().setOffline(g, true);
        plugin.messages().send(p, "offline-upgrade-applied", "name", name);
        plugin.sounds().success(p);
    }

    private void quickUpgrade(Player p, Generators.Placed g) {
        Types.Generator from = plugin.types().generator(g.type());
        Types.Generator next = from == null ? null : plugin.types().next(from);
        if (next == null) {
            deny(p, "gen-max-tier");
            return;
        }
        double cost = plugin.genService().upgradeCost(from, next);
        switch (plugin.genService().upgrade(p, g, next)) {
            case OK -> {
                plugin.messages().send(p, "gen-upgraded", "name", next.name(), "cost", Numbers.money(cost));
                com.dex.gencore.api.GenMenuApi.tutorialEvent(p, "gen-upgrade");
                plugin.sounds().success(p);
            }
            case LOCKED -> deny(p, "shop-locked", "week", next.unlockWeek());
            case NO_MONEY -> deny(p, "not-enough-money", "price",
                    Numbers.money(plugin.genService().upgradeCost(from, next)),
                    "balance", Numbers.money(plugin.money().balance(p)));
            case MAX_TIER -> deny(p, "gen-max-tier");
        }
    }

    // ================================================================== world protection

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::explosionProof);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::explosionProof);
    }

    /** Registered blocks never; any block of a cube that cannot be raided now (peace, shield, spawn). */
    private boolean explosionProof(Block b) {
        BlockPos pos = BlockPos.of(b);
        if (registered(pos)) return true;
        if (!plugin.rules().isBaseWorld(pos.world())) return false;
        if (plugin.rules().noBuild(pos)) return true;
        // vanilla explosions (TNT, creepers...) never break anything of the base map (owner 20/11/2026)
        if (plugin.cfg().bool("cube.map-locked", true)) return true;
        UUID owner = plugin.cubes().owner(pos);
        if (owner == null) return plugin.cfg().bool("cube.lock-unclaimed", true);
        return plugin.raidGate().blocked(owner) != null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (anyRegistered(event.getBlocks())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (anyRegistered(event.getBlocks())) event.setCancelled(true);
    }

    private boolean anyRegistered(List<Block> blocks) {
        for (Block b : blocks) if (registered(BlockPos.of(b))) return true;
        return false;
    }

    /** Falling dragon eggs, endermen, ravagers... never move a registered block. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChangeBlock(EntityChangeBlockEvent event) {
        if (registered(BlockPos.of(event.getBlock()))) event.setCancelled(true);
    }

    /** A dragon egg generator teleports through this event. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFromTo(BlockFromToEvent event) {
        if (registered(BlockPos.of(event.getBlock())) || registered(BlockPos.of(event.getToBlock()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (registered(BlockPos.of(event.getBlock()))) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFade(BlockFadeEvent event) {
        if (registered(BlockPos.of(event.getBlock()))) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onForm(BlockFormEvent event) {
        if (registered(BlockPos.of(event.getBlock()))) event.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        finalBreak.remove(event.getPlayer().getUniqueId());
    }
}
