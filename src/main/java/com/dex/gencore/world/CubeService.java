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

    public enum ClaimResult { OK, WRONG_WORLD, NO_CLAN, TAKEN, NEAR_SPAWN, OUTSIDE_MAP, NO_MONEY }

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
        int owned = plugin.cubes().count(clan);
        return Math.max(0, s().corePrice(owned) - s().corePrice(0));
    }

    /** Checks and claims (the core block is already placed by the event). Takes the extra fee. */
    public ClaimResult claim(Player p, Block coreBlock) {
        BlockPos pos = BlockPos.of(coreBlock);
        if (!plugin.rules().isBaseWorld(pos.world())) return ClaimResult.WRONG_WORLD;
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        if (clan == null) return ClaimResult.NO_CLAN;
        CubePos cube = pos.cube();
        if (plugin.cubes().claim(cube) != null) return ClaimResult.TAKEN;
        if (plugin.rules().cubeNearSpawn(cube)) return ClaimResult.NEAR_SPAWN;
        if (!plugin.rules().cubeInsideMap(cube)) return ClaimResult.OUTSIDE_MAP;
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

    /** Minh Chủ / Phó Bang gives a cube up: the core comes back as an item. */
    public void unclaimByOwner(Player p, Cubes.Claim claim) {
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        if (clan == null || !clan.equals(claim.clan()) || !plugin.clans().manages(p.getUniqueId())) {
            plugin.messages().send(p, "no-permission");
            return;
        }
        remove(claim, true);
        p.getInventory().addItem(plugin.items().core()).values()
                .forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
        plugin.messages().send(p, "cube-unclaimed", "x", claim.cube().minX(), "y", claim.cube().minY(),
                "z", claim.cube().minZ());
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
            if (p == null) continue;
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
