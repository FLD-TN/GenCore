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
            Types.Generator max = gs.maxReachable(viewer, type);
            set(l.slot('M'), Icons.of(gui(), "gen-menu.upgrade-max", Material.ENCHANTED_BOOK,
                    "next", max == null ? "-" : max.name(),
                    "cost", max == null ? "-" : Numbers.money(gs.upgradeCost(type, max))),
                    click -> {
                        if (click == ClickType.LEFT && max != null) upgrade(max);
                    });
        }
        int missing = type.durability() - gen.durability();
        set(l.slot('R'), Icons.of(gui(), missing > 0 ? "gen-menu.repair" : "gen-menu.repair-full", Material.ANVIL,
                "cost", Numbers.money(gs.repairCost(type, 1)), "durability", gen.durability(),
                "max_durability", type.durability()), click -> {
            if (click != ClickType.LEFT || missing <= 0) return;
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

    private String name(Generators.Placed g) {
        String n = org.bukkit.Bukkit.getOfflinePlayer(g.owner()).getName();
        return n == null ? "?" : n;
    }

    private void upgrade(Types.Generator to) {
        Types.Generator from0 = plugin.types().generator(gen.type());
        double cost0 = from0 == null ? 0 : plugin.genService().upgradeCost(from0, to);
        GenService.UpgradeResult r = plugin.genService().upgrade(viewer, gen, to);
        switch (r) {
            case OK -> {
                plugin.messages().send(viewer, "gen-upgraded", "name", to.name(), "cost", Numbers.money(cost0));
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
