package com.dex.gencore.gen;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.config.MoreSettings;
import com.dex.gencore.config.Types;
import com.dex.gencore.gui.Gui;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.season.WeekClock;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import com.dex.gencore.world.Generators;
import com.dex.gencore.world.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.UUID;

/**
 * Offline income: generators only drop while a clan member is online. The time the whole clan was offline (at most
 * {@code offline.max-hours}) is owed to every member; when they come back they take {@code free-percent} of what
 * their own generators would have made, or pay Gold per hour for all of it.
 */
public final class OfflineIncome implements Listener {

    private static final String CLAN_OFFLINE = "clan-offline:";
    /** Income per second of a member when the clan went offline (what is owed is never worth more than that). */
    private static final String RATE_AT_QUIT = "offline-rate-quit";
    /** Income per second the owed time is paid at (the lowest of every offline period not claimed yet). */
    private static final String RATE = "offline-rate";
    /** When the first unclaimed offline time was added; it expires after {@code offline.claim-hours}. */
    private static final String SINCE = "offline-since";

    private final GenCorePlugin plugin;

    public OfflineIncome(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private MoreSettings s() {
        return plugin.more();
    }

    private PlayerData data() {
        return plugin.playerData();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID clan = plugin.clans().clanOf(event.getPlayer().getUniqueId());
        if (clan == null) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (plugin.clans().anyOnline(clan)) return;
            plugin.kv(CLAN_OFFLINE + clan, String.valueOf(System.currentTimeMillis()));
            // the generators working now set what the offline time is worth (buying more later does not raise it)
            for (UUID m : plugin.clans().members(clan)) data().set(m, RATE_AT_QUIT, rate(m));
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        if (clan != null) settle(clan);
        if (!s().offlineEnabled()) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && owedSeconds(p.getUniqueId()) > 0 && rate(p.getUniqueId()) > 0) new Offer(p).open();
        }, 40L);
    }

    /** The clan comes back: the time it was empty is owed to every member (capped). */
    private void settle(UUID clan) {
        String since = plugin.kv(CLAN_OFFLINE + clan);
        if (since == null) return;
        plugin.kv(CLAN_OFFLINE + clan, null);
        long start;
        try {
            start = Long.parseLong(since);
        } catch (NumberFormatException ex) {
            return;
        }
        long seconds = Math.max(0, (System.currentTimeMillis() - start) / 1000);
        long cap = (long) (s().offlineMaxHours() * 3600);
        long now = System.currentTimeMillis();
        for (UUID m : plugin.clans().members(clan)) {
            long before = owedSeconds(m);
            long owed = Math.min(cap, before + seconds);
            data().set(m, PlayerData.OFFLINE_SECONDS, owed);
            double atQuit = doubleOf(m, RATE_AT_QUIT, rate(m));
            double r = before > 0 ? Math.min(doubleOf(m, RATE, atQuit), atQuit) : atQuit;
            data().set(m, RATE, r);
            data().set(m, RATE_AT_QUIT, null);
            if (before <= 0) data().set(m, SINCE, now);
        }
    }

    private double doubleOf(UUID p, String k, double fallback) {
        String v = data().get(p, k);
        if (v == null) return fallback;
        try {
            return Double.parseDouble(v);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    /** Owed offline time; it expires {@code offline.claim-hours} after it was earned (0 = never). */
    public long owedSeconds(UUID p) {
        long owed = data().getLong(p, PlayerData.OFFLINE_SECONDS, 0);
        if (owed <= 0) return 0;
        double hours = plugin.cfg().num("offline.claim-hours", 48);
        long since = data().getLong(p, SINCE, 0);
        if (hours > 0 && since > 0 && System.currentTimeMillis() - since > hours * 3_600_000L) {
            forget(p);
            return 0;
        }
        return owed;
    }

    private void forget(UUID p) {
        data().set(p, PlayerData.OFFLINE_SECONDS, null);
        data().set(p, RATE, null);
        data().set(p, SINCE, null);
    }

    /** Income per second the owed time is paid at: never more than when the clan went offline. */
    public double claimRate(UUID p) {
        double now = rate(p);
        String v = data().get(p, RATE);
        if (v == null) return now;
        try {
            return Math.min(now, Double.parseDouble(v));
        } catch (NumberFormatException ex) {
            return now;
        }
    }

    /**
     * Money per second of the player's working generators that have the Offline Generator Upgrade (Pika 07/2026:
     * only upgraded generators earn while offline; {@code offline.need-upgrade: false} = every generator).
     */
    public double rate(UUID p) {
        double sum = 0;
        boolean needUpgrade = plugin.cfg().bool("offline.need-upgrade", true);
        for (Generators.Placed g : plugin.gens().ownedBy(p)) {
            if (needUpgrade && !g.offline()) continue;
            Types.Generator t = plugin.types().generator(g.type());
            if (t != null && plugin.rules().active(g.pos(), g.clan())) sum += t.income();
        }
        return sum;
    }

    public double freePercent(UUID p) {
        double bonus = data().getLong(p, PlayerData.OFFLINE_BONUS, 0);
        return Math.min(100, s().offlineFreePercent() + bonus);
    }

    public int goldCost(long seconds) {
        return (int) Math.ceil(seconds / 3600.0 * s().offlineGoldPerHour());
    }

    /** Xu balance (PlayerPoints API, else the placeholder), {@code -1} when it cannot be read. */
    public double gold(Player p) {
        return plugin.xu().balance(p);
    }

    /** {@code -1} when Gold cannot be read (no PlaceholderAPI or no placeholder). */
    public double placeholderGold(Player p) {
        String ph = s().goldPlaceholder();
        if (ph.isBlank() || !plugin.papiEnabled()) return -1;
        try {
            String v = com.dex.gencore.hook.PapiHook.apply(p, ph).replace(",", "").trim();
            return Double.parseDouble(v);
        } catch (Throwable t) {
            return -1;
        }
    }

    public void claimFree(Player p) {
        long seconds = owedSeconds(p.getUniqueId());
        if (seconds <= 0) return;
        double amount = claimRate(p.getUniqueId()) * seconds * freePercent(p.getUniqueId()) / 100.0;
        forget(p.getUniqueId());
        plugin.money().give(p, amount);
        plugin.messages().send(p, "offline-claimed", "money", Numbers.money(amount));
        plugin.sounds().sell(p);
    }

    public void claimWithGold(Player p) {
        long seconds = owedSeconds(p.getUniqueId());
        if (seconds <= 0) return;
        int cost = goldCost(seconds);
        // PlayerPoints API when available: nothing is paid out unless the Xu were really taken
        if (!plugin.xu().take(p, cost)) return;
        double amount = claimRate(p.getUniqueId()) * seconds;
        forget(p.getUniqueId());
        plugin.money().give(p, amount);
        plugin.messages().send(p, "offline-claimed", "money", Numbers.money(amount));
        plugin.sounds().sell(p);
    }

    /** Offline upgrade token: +step% free share, up to the max. */
    public void useToken(Player p) {
        long bonus = data().getLong(p.getUniqueId(), PlayerData.OFFLINE_BONUS, 0);
        double max = s().offlineTokenMax() - s().offlineFreePercent();
        if (bonus >= max) {
            plugin.messages().send(p, "offline-token-max", "percent", Numbers.format(freePercent(p.getUniqueId())));
            return;
        }
        long next = (long) Math.min(max, bonus + s().offlineTokenStep());
        p.getInventory().getItemInMainHand().setAmount(p.getInventory().getItemInMainHand().getAmount() - 1);
        data().set(p.getUniqueId(), PlayerData.OFFLINE_BONUS, next);
        plugin.messages().send(p, "offline-token-used", "percent", Numbers.format(freePercent(p.getUniqueId())));
        plugin.sounds().success(p);
    }

    /** Opens the choice again ({@code /offline}). */
    public boolean open(Player p) {
        if (owedSeconds(p.getUniqueId()) <= 0) return false;
        new Offer(p).open();
        return true;
    }

    /** The choice: free share or full with Gold. */
    private final class Offer extends Gui {

        Offer(Player viewer) {
            super(viewer);
        }

        private Cfg gui() {
            return plugin.gui();
        }

        @Override
        protected int rows() {
            return com.dex.gencore.gui.Layout.menu(gui(), "offline").rows(3);
        }

        @Override
        protected String title() {
            return gui().str("offline.title", "Thu nhập offline");
        }

        @Override
        protected void draw() {
            for (int i = 0; i < 27; i++) set(i, Icons.filler(Material.GRAY_STAINED_GLASS_PANE), null);
            UUID id = viewer.getUniqueId();
            long seconds = owedSeconds(id);
            double rate = claimRate(id);
            double full = rate * seconds;
            double pct = freePercent(id);
            var l = com.dex.gencore.gui.Layout.menu(gui(), "offline");
            set(l.slot('F'), Icons.of(gui(), "offline.free", Material.LIME_DYE, "percent", Numbers.format(pct),
                    "money", Numbers.money(full * pct / 100), "time", WeekClock.duration(seconds * 1000)), click -> {
                viewer.closeInventory();
                claimFree(viewer);
            });
            set(l.slot('I'), Icons.of(gui(), "offline.info", Material.CLOCK, "time", WeekClock.duration(seconds * 1000),
                    "rate", Numbers.money(rate)), null);
            set(l.slot('G'), Icons.of(gui(), "offline.gold", Material.GOLD_INGOT, "cost", goldCost(seconds),
                    "money", Numbers.money(full), "time", WeekClock.duration(seconds * 1000)), click -> {
                viewer.closeInventory();
                claimWithGold(viewer);
            });
        }
    }
}
