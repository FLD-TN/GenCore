package com.dex.gencore.gui;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.season.WeekClock;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.world.PlayerData;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Pika "Raid Shield": one item (slot 13) shows the clan's shield (remaining, ACTIVE / INACTIVE) and buys
 * {@code shield.amount-hours} more. Buying while it runs adds the time; every purchase of the same running shield
 * costs {@code shield.price-multiplier} times more (Pika: $10,000 then $100,000). After it ends a cooldown runs.
 */
public final class ShieldMenu extends Gui {

    /** Purchases of the running shield (clan profile), reset when a new shield starts. */
    private static final String STACK = "shield.stack";

    private final GenCorePlugin plugin;

    public ShieldMenu(GenCorePlugin plugin, Player viewer) {
        super(viewer);
        this.plugin = plugin;
    }

    private Cfg gui() {
        return plugin.gui();
    }

    private Cfg cfg() {
        return plugin.cfg();
    }

    @Override
    protected int rows() {
        return com.dex.gencore.gui.Layout.menu(gui(), "shield-menu").rows(3);
    }

    @Override
    protected String title() {
        return gui().str("shield-menu.title", "Khiên chống raid");
    }

    private int hours() {
        return Math.max(1, cfg().integer("shield.amount-hours", 2));
    }

    private double price(UUID clan) {
        int stack = stack(clan);
        return cfg().num("shield.price", 10000) * Math.pow(Math.max(1, cfg().num("shield.price-multiplier", 10)), stack);
    }

    /** Purchases in the running shield (0 when none runs). */
    private int stack(UUID clan) {
        if (!plugin.shields().active(clan)) return 0;
        try {
            String v = plugin.profiles().get(clan, STACK);
            return v == null ? 0 : Integer.parseInt(v.trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    /** Owner 30/11/2026: at most this many purchases (x amount-hours) in one shield, then it runs out and cools down. */
    private int maxBuys() {
        return Math.max(1, cfg().integer("shield.max-buys", 5));
    }

    /**
     * Why this player cannot buy now (message already sent, error sound played), else false. Checked before the
     * confirm box and again when confirmed.
     */
    private boolean denied(UUID clan) {
        // owner 30/11/2026: only the Minh Chủ and Phó Bang buy (a member cannot waste the clan's shield time)
        if (!plugin.clans().manages(viewer.getUniqueId())) {
            plugin.messages().send(viewer, "shield-not-manager");
            plugin.sounds().error(viewer);
            return true;
        }
        long joined = plugin.playerData().getLong(viewer.getUniqueId(), PlayerData.CLAN_JOINED, 0);
        long wait = joined + (long) (plugin.more().shieldClanJoinHours() * 3_600_000L) - System.currentTimeMillis();
        if (joined > 0 && wait > 0) {
            plugin.messages().send(viewer, "shield-new-member", "time", WeekClock.duration(wait));
            plugin.sounds().error(viewer);
            return true;
        }
        boolean running = plugin.shields().active(clan);
        long cooldown = plugin.shields().cooldownLeft(clan);
        if (!running && cooldown > 0) {
            plugin.messages().send(viewer, "shield-cooldown", "time", WeekClock.duration(cooldown));
            plugin.sounds().error(viewer);
            return true;
        }
        if (running && stack(clan) >= maxBuys()) {
            plugin.messages().send(viewer, "shield-max", "max", maxBuys(), "hours", maxBuys() * hours(),
                    "time", WeekClock.duration(plugin.shields().activeLeft(clan)));
            plugin.sounds().error(viewer);
            return true;
        }
        if (!plugin.season().defenses()) {
            plugin.messages().send(viewer, "shield-eotw");
            plugin.sounds().error(viewer);
            return true;
        }
        return false;
    }

    /** "1h 59m 59s". */
    private static String hms(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600;
        long m = s % 3600 / 60;
        long sec = s % 60;
        StringBuilder b = new StringBuilder();
        if (h > 0) b.append(h).append("h ");
        if (h > 0 || m > 0) b.append(m).append("m ");
        return b.append(sec).append('s').toString();
    }

    @Override
    protected void draw() {
        ItemFill.fill(this, Icons.filler(Material.GRAY_STAINED_GLASS_PANE), rows());
        UUID clan = plugin.clans().clanOf(viewer.getUniqueId());
        if (clan == null) {
            set(com.dex.gencore.gui.Layout.menu(gui(), "shield-menu").slot('S'), Icons.of(gui(), "shield-menu.no-team", Material.BARRIER), null);
            return;
        }
        long active = plugin.shields().activeLeft(clan);
        double price = price(clan);
        int h = hours();
        boolean afford = plugin.money().balance(viewer) >= price;
        set(com.dex.gencore.gui.Layout.menu(gui(), "shield-menu").slot('S'), Icons.of(gui(), afford ? "shield-menu.purchase" : "shield-menu.purchase-poor",
                afford ? Material.PAPER : Material.FIRE_CORAL,
                "remaining", active > 0 ? hms(active) : gui().str("shield-menu.none", "None"),
                "status", gui().str(active > 0 ? "shield-menu.active" : "shield-menu.inactive", active > 0 ? "&aĐang bật" : "&cĐang tắt"),
                "amount", h + " " + gui().str(h == 1 ? "shield-menu.hour" : "shield-menu.hours", "giờ"),
                "price", Numbers.money(price), "buys", stack(clan), "max", maxBuys()), click -> {
            if (denied(clan)) return;
            if (afford) {
                ask(clan, h, price);
                return;
            }
            plugin.messages().send(viewer, "not-enough-money", "price", Numbers.money(price),
                    "balance", Numbers.money(plugin.money().balance(viewer)));
            plugin.sounds().error(viewer);
        });
    }

    private void ask(UUID clan, int hours, double price) {
        String name = gui().str("shield-menu.confirm-item", "&aKhiên chống raid &f(%hours% giờ)").replace("%hours%", String.valueOf(hours));
        ConfirmMenu.ask(plugin, viewer, "buy", name, Numbers.money(price), () -> buy(clan, hours, price),
                () -> new ShieldMenu(plugin, viewer).open(), null);
    }

    private void buy(UUID clan, int hours, double price) {
        if (denied(clan)) return;
        boolean running = plugin.shields().active(clan);
        // the price may have changed while the prompt was open
        double now = price(clan);
        if (!plugin.money().take(viewer, now)) {
            plugin.messages().send(viewer, "not-enough-money", "price", Numbers.money(now),
                    "balance", Numbers.money(plugin.money().balance(viewer)));
            plugin.sounds().error(viewer);
            return;
        }
        int stack = 0;
        if (running) {
            try {
                String v = plugin.profiles().get(clan, STACK);
                stack = v == null ? 0 : Integer.parseInt(v.trim());
            } catch (NumberFormatException ignored) {
                stack = 0;
            }
        }
        plugin.profiles().set(clan, STACK, stack + 1);
        plugin.shields().extend(clan, hours * 3_600_000L, (long) (plugin.more().shieldCooldownHours() * 3_600_000L));
        // clan only: who bought, how much, which purchase of the shield, what is left; End of the Week cuts it
        long left = plugin.shields().activeLeft(clan);
        long toEotw = plugin.season().untilEotw();
        boolean cut = toEotw >= 0 && left > toEotw;
        for (UUID m : plugin.clans().members(clan)) {
            Player p = org.bukkit.Bukkit.getPlayer(m);
            if (p == null) continue;
            plugin.messages().send(p, "shield-started", "player", viewer.getName(), "hours", hours,
                    "buys", stack + 1, "max", maxBuys(), "time", WeekClock.duration(left));
            if (cut) plugin.messages().send(p, "shield-eotw-note", "time", WeekClock.duration(toEotw));
        }
        plugin.sounds().success(viewer);
        new ShieldMenu(plugin, viewer).open();
    }
}
