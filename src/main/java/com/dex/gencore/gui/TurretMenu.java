package com.dex.gencore.gui;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.config.Extras;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.world.Turrets;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/**
 * Right click on a turret of the clan ("Quản lý turret"): upgrade to the next tier (stats before and after) or
 * pick it up to move it (it keeps its health).
 */
public final class TurretMenu extends Gui {

    private final GenCorePlugin plugin;
    private final Turrets.Turret turret;

    public TurretMenu(GenCorePlugin plugin, Player viewer, Turrets.Turret turret) {
        super(viewer);
        this.plugin = plugin;
        this.turret = turret;
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    protected int rows() {
        return com.dex.gencore.gui.Layout.menu(gui(), "turret-menu").rows(1);
    }

    @Override
    protected String title() {
        return gui().str("turret-menu.title", "Quản lý turret");
    }

    @Override
    protected void draw() {
        if (plugin.turrets().at(turret.pos()) != turret) {
            viewer.closeInventory();
            return;
        }
        Extras.Turret type = plugin.items().extras().turret(turret.type());
        if (type == null) return;
        Extras.Turret next = plugin.items().extras().nextTurret(type);
        if (next == null) {
            set(com.dex.gencore.gui.Layout.menu(gui(), "turret-menu").slot('U'), Icons.of(gui(), "turret-menu.max", Material.NETHER_STAR, "name", type.name()), null);
        } else {
            double cost = plugin.items().extras().upgradeCost(type);
            boolean afford = plugin.money().balance(viewer) >= cost;
            set(com.dex.gencore.gui.Layout.menu(gui(), "turret-menu").slot('U'), Icons.of(gui(), afford ? "turret-menu.upgrade" : "turret-menu.upgrade-poor", Material.SLIME_BALL,
                    "from", type.name(), "to", next.name(), "cost", Numbers.money(cost),
                    "health", Numbers.grouped(type.health()), "next_health", Numbers.grouped(next.health()),
                    "delay", Numbers.format(type.delayTicks() / 20.0), "next_delay", Numbers.format(next.delayTicks() / 20.0),
                    "targets", type.targets(), "next_targets", next.targets(),
                    "range", Numbers.format(type.range()), "next_range", Numbers.format(next.range())),
                    click -> {
                        if (!afford) {
                            plugin.messages().send(viewer, "not-enough-money", "price", Numbers.money(cost),
                                    "balance", Numbers.money(plugin.money().balance(viewer)));
                            plugin.sounds().error(viewer);
                            return;
                        }
                        ConfirmMenu.ask(plugin, viewer, "upgrade", next.name(), Numbers.money(cost),
                                () -> upgrade(type, next, cost), () -> new TurretMenu(plugin, viewer, turret).open(), null);
                    });
        }
        set(com.dex.gencore.gui.Layout.menu(gui(), "turret-menu").slot('P'), Icons.of(gui(), "turret-menu.pickup", Material.FIRE_CORAL, "health", Numbers.grouped(turret.health()),
                "max", Numbers.grouped(type.health())), click -> ConfirmMenu.ask(plugin, viewer, "pickup", type.name(),
                "-", () -> pickUp(type), null, null));
    }

    private void pickUp(Extras.Turret type) {
        if (gone()) return;
        viewer.closeInventory();
        plugin.turretService().destroy(turret);
        viewer.getInventory().addItem(plugin.items().turret(type, turret.health())).values()
                .forEach(left -> viewer.getWorld().dropItemNaturally(viewer.getLocation(), left));
        plugin.messages().send(viewer, "turret-picked-up", "name", type.name());
        plugin.sounds().success(viewer);
    }

    /** Owner 01/12/2026 (dupe fix): picked up / destroyed meanwhile, or the viewer left its clan: nothing happens. */
    private boolean gone() {
        java.util.UUID mine = plugin.clans().clanOf(viewer.getUniqueId());
        if (plugin.turrets().at(turret.pos()) == turret && mine != null && mine.equals(turret.clan())) return false;
        // placed without a clan before 01/12/2026: the one who placed it can still take it back
        if (plugin.turrets().at(turret.pos()) == turret && turret.clan() == null
                && viewer.getUniqueId().equals(turret.owner())) return false;
        viewer.closeInventory();
        plugin.messages().send(viewer, "turret-gone");
        plugin.sounds().error(viewer);
        return true;
    }

    private void upgrade(Extras.Turret type, Extras.Turret next, double cost) {
        if (gone()) return;
        if (!plugin.money().take(viewer, cost)) {
            plugin.messages().send(viewer, "not-enough-money", "price", Numbers.money(cost),
                    "balance", Numbers.money(plugin.money().balance(viewer)));
            plugin.sounds().error(viewer);
            return;
        }
        // the upgraded turret starts with the full health of its new tier (owner 19/11/2026)
        plugin.turretService().upgrade(turret, next, next.health());
        plugin.messages().send(viewer, "turret-upgraded", "name", next.name(), "cost", Numbers.money(cost));
        plugin.sounds().success(viewer);
        refresh();
    }
}
