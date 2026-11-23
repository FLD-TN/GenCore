package com.dex.gencore.world;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Settings;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Claiming cubes with a core, losing them, and the name floating over each core. Main thread. */
public final class CubeService {

    public enum ClaimResult { OK, WRONG_WORLD, NO_CLAN, TAKEN, NEAR_SPAWN, NEAR_AREA, OUTSIDE_MAP, NO_MONEY, CORE_BLOCKED,
        UNBREAKABLE, MAX_CUBES }

    private final GenCorePlugin plugin;
    private final Map<CubePos, UUID> holograms = new HashMap<>();

    public CubeService(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private Settings s() {
        return plugin.settings();
    }

    /** Extra money for the next core of a clan: the first core only costs its shop price. */
    public double extraFee(UUID clan) {
        return feeFor(plugin.cubes().count(clan));
    }

    /** Fee of the core a clan places when it owns {@code owned} cubes (config.yml core.placement-fees). */
    public double feeFor(int owned) {
        List<String> fees = plugin.cfg().list("core.placement-fees");
        if (!fees.isEmpty()) {
            String f = fees.get(Math.min(Math.max(0, owned), fees.size() - 1));
            try {
                return Math.max(0, Double.parseDouble(f.trim()));
            } catch (NumberFormatException ignored) {
                // old formula below
            }
        }
        return Math.max(0, s().corePrice(owned) - s().corePrice(0));
    }

    /** Most cubes a clan may own (config.yml core.max-per-clan, 0 = no limit). */
    public int maxCubes() {
        return Math.max(0, plugin.cfg().integer("core.max-per-clan", 8));
    }

    /**
     * Every rule of a claim, nothing changed (the block place event may still be cancelled by another plugin): the
     * claim itself is made by {@link #claim} once the event went through.
     */
    public ClaimResult check(Player p, Block coreBlock) {
        BlockPos pos = BlockPos.of(coreBlock);
        if (!plugin.rules().isBaseWorld(pos.world())) return ClaimResult.WRONG_WORLD;
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        if (clan == null) return ClaimResult.NO_CLAN;
        CubePos cube = pos.cube();
        if (plugin.cubes().claim(cube) != null) return ClaimResult.TAKEN;
        if (maxCubes() > 0 && plugin.cubes().count(clan) >= maxCubes()) return ClaimResult.MAX_CUBES;
        if (maxCubes() > 0 && plugin.cubes().count(clan) >= maxCubes()) return ClaimResult.MAX_CUBES;
        if (plugin.rules().cubeNearSpawn(cube)) return ClaimResult.NEAR_SPAWN;
        if (plugin.rules().cubeNearArea(cube) != null) return ClaimResult.NEAR_AREA;
        if (!plugin.rules().cubeInsideMap(cube)) return ClaimResult.OUTSIDE_MAP;
        if (coreWalledIn(pos)) return ClaimResult.CORE_BLOCKED;
        if (plugin.cfg().bool("core.deny-unbreakable-cubes", true) && hasUnbreakable(cube)) return ClaimResult.UNBREAKABLE;
        if (plugin.money().balance(p) < extraFee(clan)) return ClaimResult.NO_MONEY;
        return ClaimResult.OK;
    }

    /**
     * Pika 07/2026: a core placed among generators (which cannot be broken while the core stands, and bombs skip)
     * would be unraidable. No generator, turret or unbreakable block may touch the core.
     */
    public boolean coreWalledIn(BlockPos core) {
        int[][] faces = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int[] f : faces) {
            BlockPos q = core.offset(f[0], f[1], f[2]);
            if (plugin.gens().at(q) != null || plugin.turrets().at(q) != null || plugin.turrets().at(q.offset(0, -1, 0)) != null) {
                return true;
            }
            Block b = q.block();
            if (b != null && unbreakable(b.getType())) return true;
        }
        return false;
    }

    static boolean unbreakable(Material m) {
        return m.isSolid() && m.getHardness() < 0;
    }

    /** Pika 04/2026: bases behind blocks of the map nobody can break (bedrock, barrier...) are unraidable. */
    public boolean hasUnbreakable(CubePos cube) {
        org.bukkit.World w = Bukkit.getWorld(cube.world());
        if (w == null) return false;
        int minY = Math.max(w.getMinHeight(), cube.minY());
        int maxY = Math.min(w.getMaxHeight() - 1, cube.minY() + 15);
        for (int x = cube.minX(); x < cube.minX() + 16; x++) {
            for (int z = cube.minZ(); z < cube.minZ() + 16; z++) {
                for (int y = minY; y <= maxY; y++) {
                    if (unbreakable(w.getType(x, y, z))) return true;
                }
            }
        }
        return false;
    }

    /** Claims (the core block is already placed by the event). Takes the extra fee. */
    public ClaimResult claim(Player p, Block coreBlock) {
        ClaimResult r = check(p, coreBlock);
        if (r != ClaimResult.OK) return r;
        BlockPos pos = BlockPos.of(coreBlock);
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        CubePos cube = pos.cube();
        double fee = extraFee(clan);
        if (!plugin.money().take(p, fee)) return ClaimResult.NO_MONEY;
        plugin.cubes().add(cube, clan, pos, System.currentTimeMillis());
        Bukkit.getScheduler().runTask(plugin, () -> showHologram(plugin.cubes().claim(cube)));
        return ClaimResult.OK;
    }

    /** The fee shown in the error when a claim lacks money. */
    public String feeText(UUID clan) {
        return Numbers.money(extraFee(clan));
    }

    /** A member with the BREAK_CORE clan permission gives a cube up: the core comes back as an item. */
    public void unclaimByOwner(Player p, Cubes.Claim claim) {
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        if (clan == null || !clan.equals(claim.clan())) {
            plugin.messages().send(p, "no-permission");
            return;
        }
        if (!plugin.clans().can(p.getUniqueId(), "BREAK_CORE")) {
            plugin.messages().send(p, "core-no-break-permission");
            return;
        }
        if (plugin.cubes().claim(claim.cube()) != claim) return; // gone meanwhile
        remove(claim, true);
        p.getInventory().addItem(plugin.items().core()).values()
                .forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
        tellClan(clan, "cube-unclaimed-clan", p.getName(), claim.cube());
    }

    /** A message to every online member of a clan (%player% %x% %y% %z% of the cube). */
    public void tellClan(UUID clan, String key, String player, CubePos cube) {
        for (UUID m : plugin.clans().members(clan)) {
            Player p = Bukkit.getPlayer(m);
            if (p != null) plugin.messages().send(p, key, "player", player, "x", cube.minX(), "y", cube.minY(),
                    "z", cube.minZ());
        }
    }

    /** An outsider broke a core: the cube is lost, the clan is warned. */
    public void coreBroken(Player breaker, Cubes.Claim claim) {
        coreBroken(breaker.getName(), breaker, claim, false);
    }

    /** {@code breaker} may be offline (a bomb); {@code removeBlock} for bombs (the event did not break it). */
    public void coreBroken(String name, Player breaker, Cubes.Claim claim, boolean removeBlock) {
        remove(claim, removeBlock);
        for (UUID m : plugin.clans().members(claim.clan())) {
            Player p = Bukkit.getPlayer(m);
            if (p == null) {
                plugin.offlineRaids().add(m, "offline-raid-core-lost", "player", name,
                        "x", claim.core().x(), "y", claim.core().y(), "z", claim.core().z());
                continue;
            }
            plugin.messages().send(p, "core-lost", "x", claim.core().x(), "y", claim.core().y(),
                    "z", claim.core().z(), "player", name);
            plugin.messages().title(p, "core-lost-title", "player", name);
            plugin.sounds().error(p);
        }
        if (breaker != null) plugin.messages().send(breaker, "core-broken", "clan", plugin.clans().name(claim.clan()));
        Bukkit.getPluginManager().callEvent(new com.dex.gencore.api.event.CoreBreakEvent(claim.cube(), claim.clan(),
                breaker == null ? null : breaker.getUniqueId()));
    }

    /** A clan was disbanded: all its cubes are freed and their cores removed. */
    public void disbanded(UUID clan) {
        for (Cubes.Claim c : plugin.cubes().of(clan)) remove(c, true);
    }

    /** Removes the claim (and the core block when {@code removeBlock}). */
    public void remove(Cubes.Claim claim, boolean removeBlock) {
        plugin.cubes().remove(claim.cube());
        hideHologram(claim.cube());
        if (removeBlock) {
            Block b = claim.core().block();
            if (b != null && b.getType() == s().coreMaterial()) b.setType(Material.AIR, false);
        }
    }

    // ------------------------------------------------------------------ holograms

    public void syncHolograms() {
        for (Cubes.Claim c : List.copyOf(plugin.cubes().all())) showHologram(c);
        holograms.keySet().removeIf(cube -> {
            if (plugin.cubes().claim(cube) != null) return false;
            Entity e = Bukkit.getEntity(holograms.get(cube));
            if (e != null) e.remove();
            return true;
        });
    }

    private void showHologram(Cubes.Claim c) {
        if (c == null || !c.core().chunkLoaded()) return;
        String text = Text.fill(s().coreHologram(), "clan", plugin.clans().name(c.clan()));
        UUID id = holograms.get(c.cube());
        Entity e = id == null ? null : Bukkit.getEntity(id);
        if (e instanceof TextDisplay td && td.isValid()) {
            td.text(Text.color(text));
            return;
        }
        Location at = c.core().center();
        if (at == null) return;
        at.add(0, s().coreHologramHeight() - 0.5, 0);
        TextDisplay td = at.getWorld().spawn(at, TextDisplay.class, d -> {
            d.setPersistent(false);
            d.setBillboard(Display.Billboard.CENTER);
            d.text(Text.color(text));
            d.setShadowed(true);
        });
        holograms.put(c.cube(), td.getUniqueId());
    }

    private void hideHologram(CubePos cube) {
        UUID id = holograms.remove(cube);
        Entity e = id == null ? null : Bukkit.getEntity(id);
        if (e != null) e.remove();
    }

    public void removeAllHolograms() {
        for (UUID id : holograms.values()) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        holograms.clear();
    }
}
