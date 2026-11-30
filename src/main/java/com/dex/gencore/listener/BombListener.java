package com.dex.gencore.listener;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Extras;
import com.dex.gencore.defense.BombService;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

/** Using raid tools: placing charges and mines, throwing rockets and grenades, right-click tools, stepping on mines. */
public final class BombListener implements Listener {

    private final GenCorePlugin plugin;

    public BombListener(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private BombService bombs() {
        return plugin.bombs();
    }

    /** TNT / nukes are lit instead of placed; mines are placed (recorded after the build rules agree). */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Extras.Bomb b = bombs().bombOf(event.getItemInHand());
        if (b == null) return;
        // owner 01/12/2026: bombs only from the main hand (the off hand placed them without spending one)
        if (event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "bomb-main-hand");
            return;
        }
        if (b.kind() == Extras.BombKind.LANDMINE) {
            if (!bombs().ready(event.getPlayer(), b, event.getBlockPlaced().getLocation())) event.setCancelled(true);
            return;
        }
        event.setCancelled(true);
        Player p = event.getPlayer();
        if (b.kind() != Extras.BombKind.TNT && b.kind() != Extras.BombKind.NUKE) return;
        if (!bombs().ready(p, b, event.getBlockPlaced().getLocation())) return;
        bombs().prime(p, b, event.getBlockPlaced());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMinePlaced(BlockPlaceEvent event) {
        Extras.Bomb b = bombs().bombOf(event.getItemInHand());
        if (b == null || b.kind() != Extras.BombKind.LANDMINE) return;
        if (!plugin.rules().isBaseWorld(event.getBlock().getWorld().getName())) return;
        // no block stays: the mine is a plate model only its owner sees (owner 20/11/2026)
        event.getBlockPlaced().setType(org.bukkit.Material.AIR, false);
        bombs().startCooldown(event.getPlayer(), b);
        bombs().placeMine(event.getPlayer(), b, event.getBlockPlaced());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        // WorldGuard (or another plugin) already denied using the item here: its message is enough
        if (event.useItemInHand() == org.bukkit.event.Event.Result.DENY
                && event.getAction() != org.bukkit.event.block.Action.PHYSICAL) return;
        Player p = event.getPlayer();
        if (event.getAction() == Action.PHYSICAL) {
            if (event.getClickedBlock() != null) bombs().stepped(p, event.getClickedBlock());
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Extras.Bomb b = bombs().bombOf(event.getItem());
        if (b == null) return;
        switch (b.kind()) {
            case TNT, NUKE, LANDMINE -> {
                return;
            }
            default -> event.setCancelled(true);
        }
        Block target = event.getClickedBlock();
        switch (b.kind()) {
            case RPG, GRENADE, DRILL -> {
                if (!bombs().ready(p, b, p.getLocation())) return;
                if (b.kind() == Extras.BombKind.RPG) bombs().rpg(p, b);
                else if (b.kind() == Extras.BombKind.DRILL) bombs().throwDrill(p, b);
                else bombs().grenade(p, b);
            }
            default -> {
                if (target == null) {
                    plugin.messages().send(p, "bomb-need-block");
                    return;
                }
                if (!bombs().ready(p, b, target.getLocation())) return;
                switch (b.kind()) {
                    case C4 -> bombs().c4(p, b, target, event.getBlockFace());
                    case INSTANT_BREAKER -> bombs().instantBreak(p, b, target);
                    case MORTAR -> bombs().mortar(p, b, target);
                    default -> {
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onExplode(EntityExplodeEvent event) {
        if (event.getEntity() instanceof TNTPrimed tnt && bombs().exploded(tnt)) event.setCancelled(true);
    }

}
