package com.dex.gencore.gui;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.config.Types;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import com.dex.gencore.world.Cubes;
import com.dex.gencore.world.Generators;
import com.dex.gencore.world.Protections;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.ArrayList;
import java.util.List;

/**
 * Right click on a cube core ("Tổng quan cube"): shield (phase 2), generators of the cube, protection blocks,
 * turrets (phase 2), and giving the cube up (Minh Chủ / Phó Bang, two clicks).
 */
public final class CubeMenu extends Gui {

    private final GenCorePlugin plugin;
    private final Cubes.Claim claim;
    private boolean showGens;
    private long confirmUntil;

    public CubeMenu(GenCorePlugin plugin, Player viewer, Cubes.Claim claim) {
        super(viewer);
        this.plugin = plugin;
        this.claim = claim;
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    protected int rows() {
        return showGens ? 4 : 3;
    }

    @Override
    protected String title() {
        return gui().str(showGens ? "cube-menu.gens-title" : "cube-menu.title", "Tổng quan cube");
    }

    @Override
    protected void draw() {
        ItemFill.fill(this, Icons.filler(Material.GRAY_STAINED_GLASS_PANE), rows());
        if (plugin.cubes().claim(claim.cube()) != claim) {
            viewer.closeInventory();
            return;
        }
        if (showGens) {
            drawGens();
            return;
        }
        List<Generators.Placed> gens = plugin.gens().in(claim.cube());
        Protections.Totals t = plugin.protections().totals(claim.cube(), id -> {
            Types.Protection p = plugin.types().protection(id);
            return p == null ? 0 : p.hits();
        });
        long shield = plugin.shields().activeLeft(claim.clan());
        set(10, Icons.of(gui(), shield > 0 ? "cube-menu.shield-on" : "cube-menu.shield", Material.SHIELD,
                "time", com.dex.gencore.season.WeekClock.duration(shield),
                "cooldown", com.dex.gencore.season.WeekClock.duration(plugin.shields().cooldownLeft(claim.clan()))),
                click -> new ShieldMenu(plugin, viewer).open());
        set(12, Icons.of(gui(), "cube-menu.generators", Material.FURNACE, "count", gens.size(),
                "max", plugin.settings().gensPerCube()), click -> {
            showGens = true;
            open();
        });
        set(14, Icons.of(gui(), "cube-menu.protection", Material.CRYING_OBSIDIAN, "count", t.blocks(),
                "hits", Numbers.grouped(t.hits()), "max_hits", Numbers.grouped(t.maxHits())), null);
        var turrets = plugin.turrets().in(claim.cube());
        set(16, Icons.of(gui(), "cube-menu.turrets", Material.DISPENSER, "count", turrets.size(),
                "max", plugin.more().turretsPerCube()), null);
        if (plugin.clans().manages(viewer.getUniqueId())) {
            set(22, Icons.of(gui(), "cube-menu.unclaim", Material.BARRIER), click -> {
                if (click != ClickType.SHIFT_LEFT) return;
                long now = System.currentTimeMillis();
                if (confirmUntil < now) {
                    confirmUntil = now + 5000;
                    plugin.messages().send(viewer, "unclaim-confirm");
                    return;
                }
                viewer.closeInventory();
                plugin.cubeService().unclaimByOwner(viewer, claim);
            });
        }
    }

    private void drawGens() {
        List<Generators.Placed> gens = plugin.gens().in(claim.cube());
        for (int i = 0; i < gens.size() && i < 27; i++) {
            Generators.Placed g = gens.get(i);
            Types.Generator type = plugin.types().generator(g.type());
            if (type == null) continue;
            String owner = org.bukkit.Bukkit.getOfflinePlayer(g.owner()).getName();
            List<String> lore = new ArrayList<>(Text.fill(gui().list("cube-menu.gen-lore"),
                    "income", Numbers.money(type.income()), "durability", g.durability(),
                    "max_durability", type.durability(), "owner", owner == null ? "?" : owner,
                    "x", g.pos().x(), "y", g.pos().y(), "z", g.pos().z()));
            set(i, Icons.of(type.block(), type.name(), lore), null);
        }
        set(31, Icons.of(gui(), "cube-menu.back", Material.ARROW), click -> {
            showGens = false;
            open();
        });
    }
}
