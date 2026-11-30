package com.dex.gencore.gui;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.config.Types;
import com.dex.gencore.gen.GenService;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import com.dex.gencore.world.Generators;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

/**
 * Right click on a generator: its info, upgrade one tier, upgrade as far as money and the week allow, repair one
 * point of durability. Owners and clan mates only.
 */
public final class GenMenu extends Gui {

    private final GenCorePlugin plugin;
    private final Generators.Placed gen;

    public GenMenu(GenCorePlugin plugin, Player viewer, Generators.Placed gen) {
        super(viewer);
        this.plugin = plugin;
        this.gen = gen;
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    protected int rows() {
        return com.dex.gencore.gui.Layout.menu(gui(), "gen-menu").rows(3);
    }

    @Override
    protected String title() {
        Types.Generator t = plugin.types().generator(gen.type());
        return Text.fill(gui().str("gen-menu.title", "%name%"), "name", t == null ? gen.type() : Text.plain(t.name()));
    }

    @Override
    protected void draw() {
        ItemFill.fill(this, Icons.filler(Material.GRAY_STAINED_GLASS_PANE), rows());
        Types.Generator type = plugin.types().generator(gen.type());
        if (type == null || plugin.gens().at(gen.pos()) != gen) {
            viewer.closeInventory();
            return;
        }
        GenService gs = plugin.genService();
        var l = com.dex.gencore.gui.Layout.menu(gui(), "gen-menu");
        set(l.slot('I'), Icons.of(type.block(), type.name(), Text.fill(gui().list("gen-menu.info-lore"),
                "income", Numbers.money(type.income()), "durability", gen.durability(),
                "max_durability", type.durability(), "owner", name(gen))), null);

        Types.Generator next = plugin.types().next(type);
        if (next == null) {
            set(l.slot('U'), Icons.of(gui(), "gen-menu.max-tier", Material.NETHER_STAR), null);
        } else {
            boolean locked = next.unlockWeek() > plugin.week().week();
            set(l.slot('U'), Icons.of(gui(), locked ? "gen-menu.upgrade-locked" : "gen-menu.upgrade", Material.EXPERIENCE_BOTTLE,
                    "next", next.name(), "income", Numbers.money(next.income()),
                    "cost", Numbers.money(gs.upgradeCost(type, next)), "week", next.unlockWeek()),
                    click -> {
                        if (click == ClickType.LEFT) upgrade(next);
                    });
        }
        // owner 29/11/2026: "Nâng tối đa" gone; the clan takes the generator back into the bag, no pickaxe needed
        java.util.UUID mine = plugin.clans().clanOf(viewer.getUniqueId());
        if (mine != null && mine.equals(gen.clan()) && plugin.rules().active(gen.pos(), gen.clan())) {
            set(l.slot('P'), Icons.of(gui(), "gen-menu.pickup", Material.HOPPER, "durability", gen.durability(),
                    "max_durability", type.durability(), "left", Math.max(0, gen.durability() - 1)), click -> {
                if (click == ClickType.LEFT) pickUp(type);
            });
        }
        int missing = type.durability() - gen.durability();
        // full durability: no button (the info item shows it)
        if (missing > 0) set(l.slot('R'), Icons.of(gui(), "gen-menu.repair", Material.ANVIL,
                "cost", Numbers.money(gs.repairCost(type, 1)), "durability", gen.durability(),
                "max_durability", type.durability()), click -> {
            if (click != ClickType.LEFT) return;
            if (gone()) return;
            double cost = gs.repairCost(type, 1);
            if (!plugin.money().take(viewer, cost)) {
                plugin.messages().send(viewer, "not-enough-money", "price", Numbers.money(cost),
                        "balance", Numbers.money(plugin.money().balance(viewer)));
                plugin.sounds().error(viewer);
                return;
            }
            plugin.gens().change(gen, gen.type(), gen.durability() + 1);
            plugin.messages().send(viewer, "repaired", "count", 1, "cost", Numbers.money(cost));
            plugin.sounds().success(viewer);
            refresh();
        });
    }

    /** Into the bag (owner 29/11/2026): one durability less, like a pickaxe; the last one breaks (asks first). */
    private void pickUp(Types.Generator type) {
        if (gone()) return;
        int left = gen.durability() - 1;
        Runnable take = () -> {
            if (gone()) return;
            plugin.gens().remove(gen.pos());
            org.bukkit.block.Block b = gen.pos().block();
            if (b != null) b.setType(Material.AIR);
            if (left <= 0) {
                plugin.messages().send(viewer, "gen-destroyed", "name", type.name());
                return;
            }
            for (var rest : viewer.getInventory().addItem(plugin.items().generator(type, left, gen.offline())).values()) {
                viewer.getWorld().dropItemNaturally(viewer.getLocation(), rest);
            }
            plugin.messages().send(viewer, "gen-picked-up", "name", type.name(), "durability", left,
                    "max_durability", type.durability());
            plugin.sounds().success(viewer);
        };
        viewer.closeInventory();
        if (left <= 0) ConfirmMenu.ask(plugin, viewer, "gen-break-last", type.name(), "", take, null, null);
        else take.run();
    }

    private String name(Generators.Placed g) {
        String n = org.bukkit.Bukkit.getOfflinePlayer(g.owner()).getName();
        return n == null ? "?" : n;
    }

    /**
     * Owner 01/12/2026 (dupe fix): the generator was picked up / stolen meanwhile, or the viewer is no longer in its
     * clan (kicked, left): the menu closes and nothing happens (no money taken, nothing written back).
     */
    private boolean gone() {
        java.util.UUID mine = plugin.clans().clanOf(viewer.getUniqueId());
        if (plugin.gens().at(gen.pos()) == gen && mine != null && mine.equals(gen.clan())) return false;
        viewer.closeInventory();
        plugin.messages().send(viewer, "gen-gone");
        plugin.sounds().error(viewer);
        return true;
    }

    private void upgrade(Types.Generator to) {
        if (gone()) return;
        Types.Generator from0 = plugin.types().generator(gen.type());
        double cost0 = from0 == null ? 0 : plugin.genService().upgradeCost(from0, to);
        GenService.UpgradeResult r = plugin.genService().upgrade(viewer, gen, to);
        switch (r) {
            case OK -> {
                plugin.messages().send(viewer, "gen-upgraded", "name", to.name(), "cost", Numbers.money(cost0));
                com.dex.gencore.api.GenMenuApi.tutorialEvent(viewer, "gen-upgrade");
                plugin.sounds().success(viewer);
                refresh();
            }
            case LOCKED -> {
                plugin.messages().send(viewer, "shop-locked", "week", to.unlockWeek());
                plugin.sounds().error(viewer);
            }
            case NO_MONEY -> {
                Types.Generator from = plugin.types().generator(gen.type());
                plugin.messages().send(viewer, "not-enough-money",
                        "price", Numbers.money(plugin.genService().upgradeCost(from, to)),
                        "balance", Numbers.money(plugin.money().balance(viewer)));
                plugin.sounds().error(viewer);
            }
            case MAX_TIER -> plugin.sounds().error(viewer);
        }
    }
}
