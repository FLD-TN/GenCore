package com.dex.gencore.listener;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Extras;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.world.Rules;
import com.dex.gencore.world.Turrets;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/**
 * Turrets: placed with a right click on the top of a block (two free blocks above), hit through their invisible
 * box, and their arrows (damage of the turret type, never on the clan or allies).
 */
public final class TurretListener implements Listener {

    private final GenCorePlugin plugin;

    public TurretListener(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPlace(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack hand = event.getItem();
        if (!plugin.items().is(hand, GenItems.Kind.TURRET)) return;
        event.setCancelled(true);
        Player p = event.getPlayer();
        Block clicked = event.getClickedBlock();
        if (clicked == null) return;
        Block at = clicked.getRelative(event.getBlockFace());
        Extras.Turret type = plugin.items().extras().turret(plugin.items().id(hand));
        if (type == null) return;
        BlockPos pos = BlockPos.of(at);
        if (!plugin.rules().isBaseWorld(pos.world())) {
            plugin.messages().send(p, "only-base-world");
            return;
        }
        if (!at.getType().isAir() || !at.getRelative(0, 1, 0).getType().isAir()
                || plugin.turrets().at(pos) != null || plugin.turrets().at(pos.offset(0, -1, 0)) != null) {
            plugin.messages().send(p, "turret-no-space");
            plugin.sounds().error(p);
            return;
        }
        // Pika: a turret is a utility, so it goes in the team's cubes and in cubes nobody claimed
        if (plugin.rules().relation(p.getUniqueId(), pos) != Rules.Relation.OWNER && plugin.cubes().owner(pos) != null) {
            plugin.messages().send(p, "turret-need-own-cube");
            plugin.sounds().error(p);
            return;
        }
        int gap = Math.max(0, plugin.cfg().integer("turrets.min-gap", 2));
        if (gap > 0 && turretNear(pos, gap)) {
            plugin.messages().send(p, "turret-too-close", "blocks", gap);
            plugin.sounds().error(p);
            return;
        }
        int max = plugin.more().turretsPerCube();
        if (plugin.turrets().in(pos.cube()).size() >= max) {
            plugin.messages().send(p, "turret-cube-full", "max", max);
            plugin.sounds().error(p);
            return;
        }
        hand.setAmount(hand.getAmount() - 1);
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        Turrets.Turret t = plugin.turrets().add(pos, type.id(), plugin.items().turretHealth(hand, type.health()),
                clan, p.getUniqueId());
        t.look(p.getLocation().getYaw(), 0f);
        plugin.turretService().showModel(t);
        plugin.messages().send(p, "turret-placed", "name", type.name());
        plugin.sounds().success(p);
    }

    /** Left click on the hit box. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onHit(PrePlayerAttackEntityEvent event) {
        Turrets.Turret t = plugin.turretService().byHitbox(event.getAttacked());
        if (t == null) return;
        event.setCancelled(true);
        Player p = event.getPlayer();
        Extras.Turret type = plugin.items().extras().turret(t.type());
        Rules.Relation rel = plugin.rules().relationTo(p.getUniqueId(), t.clan());
        if (rel == Rules.Relation.OWNER) {
            plugin.messages().actionbar(p, "turret-pickup-hint");
            return;
        }
        if (rel == Rules.Relation.ALLY) {
            plugin.messages().send(p, "ally-cube", "clan", plugin.clans().name(t.clan()));
            return;
        }
        if (!plugin.raidGate().allow(p, t.clan())) return;
        if (p.getAttackCooldown() < 0.9f) return;
        plugin.turretService().damage(t, plugin.more().turretHitDamage(), p);
    }

    /** Another turret within {@code gap} blocks (fence or head, any direction). */
    private boolean turretNear(BlockPos pos, int gap) {
        for (int dx = -gap; dx <= gap; dx++) {
            for (int dy = -gap - 1; dy <= gap + 1; dy++) {
                for (int dz = -gap; dz <= gap; dz++) {
                    if (plugin.turrets().at(pos.offset(dx, dy, dz)) != null) return true;
                }
            }
        }
        return false;
    }

    /** Right click: the clan manages it (upgrade / pick up). */
    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEntityEvent event) {
        Turrets.Turret t = plugin.turretService().byHitbox(event.getRightClicked());
        if (t == null) return;
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player p = event.getPlayer();
        if (plugin.rules().relationTo(p.getUniqueId(), t.clan()) == Rules.Relation.OWNER
                || p.getUniqueId().equals(t.owner())) {
            // own turret always; another member's needs the MANAGE_TURRETS clan permission
            if (!p.getUniqueId().equals(t.owner()) && !plugin.clans().can(p.getUniqueId(), "MANAGE_TURRETS")) {
                plugin.messages().send(p, "turret-no-permission");
                plugin.sounds().error(p);
                return;
            }
            new com.dex.gencore.gui.TurretMenu(plugin, p, t).open();
        } else {
            plugin.messages().actionbar(p, "turret-of", "clan", plugin.clans().name(t.clan()));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArrow(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof AbstractArrow arrow)) return;
        String[] data = plugin.turretService().arrowData(arrow);
        if (data == null) return;
        if (event.getEntity() instanceof Player victim) {
            UUID clan = plugin.clans().clanOf(victim.getUniqueId());
            UUID turretClan;
            try {
                turretClan = UUID.fromString(data[0]);
            } catch (IllegalArgumentException ex) {
                turretClan = null;
            }
            if (clan != null && turretClan != null && plugin.clans().friendly(clan, turretClan)) {
                event.setCancelled(true);
                return;
            }
        }
        try {
            event.setDamage(Double.parseDouble(data[1]));
        } catch (NumberFormatException ignored) {
            // vanilla damage
        }
    }

    /** Turret arrows vanish when they land. */
    @EventHandler
    public void onLand(ProjectileHitEvent event) {
        if (event.getEntity() instanceof AbstractArrow arrow && plugin.turretService().arrowData(arrow) != null
                && event.getHitBlock() != null) {
            Bukkit.getScheduler().runTaskLater(plugin, arrow::remove, 1L);
        }
    }
}
