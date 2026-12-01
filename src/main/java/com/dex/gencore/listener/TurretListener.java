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
        ItemStack hand = event.getItem();
        if (!plugin.items().is(hand, GenItems.Kind.TURRET)) return;
        // owner 01/12/2026: a turret in the off hand is never placed as a plain head (the item was lost)
        if (event.getHand() != EquipmentSlot.HAND) {
            event.setCancelled(true);
            if (event.getAction() == Action.RIGHT_CLICK_BLOCK) plugin.messages().send(event.getPlayer(), "turret-main-hand");
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        event.setCancelled(true);
        Player p = event.getPlayer();
        Block clicked = event.getClickedBlock();
        if (clicked == null) return;
        Block at = clicked.getRelative(event.getBlockFace());
        Extras.Turret type = plugin.items().extras().turret(plugin.items().id(hand));
        if (type == null) return;
        // owner 30/11/2026: a turret of a later week (crate, gift) waits for its week
        if (type.unlockWeek() > plugin.week().week()) {
            plugin.messages().send(p, "place-locked-week", "week", type.unlockWeek(), "now", plugin.week().week());
            return;
        }
        BlockPos pos = BlockPos.of(at);
        if (!canPlace(p, at, pos)) return;
        int inCube = plugin.turrets().in(pos.cube()).size();
        int free = plugin.more().turretsPerCube();
        if (inCube < free) {
            place(p, pos, type);
            return;
        }
        // Pika "Place Extra Turret": past the free ones of a cube, one more costs Xu
        long price = extraPrice(inCube - free);
        com.dex.gencore.gui.ConfirmMenu.ask(plugin, p, "turret-extra", String.valueOf(inCube), price + " Xu", () -> {
            Block now = pos.block();
            if (now == null || !canPlace(p, now, pos) || plugin.turrets().in(pos.cube()).size() != inCube) return;
            ItemStack held = p.getInventory().getItemInMainHand();
            if (!plugin.items().is(held, GenItems.Kind.TURRET) || !type.id().equals(plugin.items().id(held))) {
                plugin.messages().send(p, "turret-place-gone");
                return;
            }
            if (!plugin.xu().take(p, price)) {
                plugin.messages().send(p, "turret-extra-no-xu", "price", price);
                plugin.sounds().error(p);
                return;
            }
            place(p, pos, type);
        }, null, null);
    }

    /** Every rule of a turret spot; the error is sent. */
    private boolean canPlace(Player p, Block at, BlockPos pos) {
        if (!plugin.rules().isBaseWorld(pos.world())) {
            plugin.messages().send(p, "only-base-world");
            return false;
        }
        // owner 01/12/2026: a turret belongs to a clan (picked up / upgraded by it): no clan, no turret
        if (plugin.clans().clanOf(p.getUniqueId()) == null) return deny(p, "turret-need-clan");
        if (!at.getType().isAir() || !at.getRelative(0, 1, 0).getType().isAir()
                || plugin.turrets().at(pos) != null || plugin.turrets().at(pos.offset(0, -1, 0)) != null) {
            return deny(p, "turret-no-space");
        }
        // a turret goes anywhere on the base map (own cube, another clan's cube, a free cube): only the limits count,
        // but not into the cube of a clan that cannot be raided now (peace, shield)
        // owner 01/12/2026: never in spawn, a no-build area (KOTH...), an event zone, or (turrets.only-claimed-cubes)
        // outside a claimed cube (roads, free cubes): turrets held KOTH and roads, alts lifted the per-player limit
        // owner 01/12/2026: an admin skips these only in creative (like building), in survival he plays by the rules
        if (!(p.hasPermission("gencore.admin") && p.getGameMode() == org.bukkit.GameMode.CREATIVE)) {
            if (plugin.rules().inSpawn(pos) || plugin.rules().areaAt(pos) != null
                    || com.dex.gencore.api.GenMenuApi.eventZone(at.getLocation()) != null) {
                return deny(p, "no-place-here");
            }
            if (plugin.cfg().bool("turrets.only-claimed-cubes", true) && plugin.cubes().owner(pos) == null) {
                return deny(p, "turret-not-in-cube");
            }
        }
        java.util.UUID owner = plugin.cubes().owner(pos);
        java.util.UUID myClan = plugin.clans().clanOf(p.getUniqueId());
        if (owner != null && !owner.equals(myClan) && plugin.raidGate().blocked(owner) != null) {
            return deny(p, "turret-protected-cube");
        }
        int coreGap = Math.max(0, plugin.cfg().integer("core.place-gap", plugin.cfg().integer("core.protection-gap", 2)));
        if (coreGap > 0 && coreNear(pos, coreGap)) return deny(p, "near-core", "blocks", coreGap);
        int gap = Math.max(0, plugin.cfg().integer("turrets.min-gap", 2));
        if (gap > 0 && turretNear(pos, gap)) return deny(p, "turret-too-close", "blocks", gap);
        int perPlayer = plugin.cfg().integer("turrets.per-player", 6);
        if (perPlayer > 0) {
            long mine = plugin.turrets().all().stream().filter(t -> p.getUniqueId().equals(t.owner())).count();
            if (mine >= perPlayer) return deny(p, "turret-limit", "count", mine, "limit", perPlayer);
        }
        int max = Math.max(plugin.more().turretsPerCube(), plugin.cfg().integer("turrets.max-per-cube", 6));
        if (plugin.turrets().in(pos.cube()).size() >= max) return deny(p, "turret-cube-full", "max", max);
        return true;
    }

    private boolean deny(Player p, String key, Object... ph) {
        plugin.messages().send(p, key, ph);
        plugin.sounds().error(p);
        return false;
    }

    /** Xu of the n-th turret past the free ones of a cube (turrets.extra-prices, the last price repeats). */
    private long extraPrice(int n) {
        java.util.List<String> prices = plugin.cfg().list("turrets.extra-prices");
        if (prices.isEmpty()) return 50;
        try {
            return Math.max(0, Long.parseLong(prices.get(Math.min(n, prices.size() - 1)).trim()));
        } catch (NumberFormatException ex) {
            return 50;
        }
    }

    /** Puts the turret in the main hand down (its health kept). */
    private void place(Player p, BlockPos pos, Extras.Turret type) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        int health = plugin.items().turretHealth(hand, type.health());
        hand.setAmount(hand.getAmount() - 1);
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        Turrets.Turret t = plugin.turrets().add(pos, type.id(), health, clan, p.getUniqueId());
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
        int dmg = plugin.turretService().hitDamage(p);
        if (dmg <= 0) return;
        plugin.turretService().damage(t, dmg, p);
    }

    /** A cube core within {@code gap} blocks of the turret (both of its blocks). */
    private boolean coreNear(BlockPos pos, int gap) {
        for (int dx = -gap; dx <= gap; dx++) {
            for (int dy = -gap; dy <= gap + 1; dy++) {
                for (int dz = -gap; dz <= gap; dz++) {
                    if (plugin.cubes().coreAt(pos.offset(dx, dy, dz)) != null) return true;
                }
            }
        }
        return false;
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

    /** Last line of defence: a turret item never becomes a vanilla head block, whatever the hand. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTurretBlock(org.bukkit.event.block.BlockPlaceEvent event) {
        if (plugin.items().is(event.getItemInHand(), GenItems.Kind.TURRET)) event.setCancelled(true);
    }
}
