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
            if (!plugin.clans().anyOnline(clan)) plugin.kv(CLAN_OFFLINE + clan, String.valueOf(System.currentTimeMillis()));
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
        for (UUID m : plugin.clans().members(clan)) {
            long owed = Math.min(cap, data().getLong(m, PlayerData.OFFLINE_SECONDS, 0) + seconds);
            data().set(m, PlayerData.OFFLINE_SECONDS, owed);
        }
    }

    public long owedSeconds(UUID p) {
        return data().getLong(p, PlayerData.OFFLINE_SECONDS, 0);
    }

    /** Money per second of the player's working generators. */
    public double rate(UUID p) {
        double sum = 0;
        for (Generators.Placed g : plugin.gens().ownedBy(p)) {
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

    /** {@code -1} when Gold cannot be read (no PlaceholderAPI or no placeholder). */
    public double gold(Player p) {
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
        double amount = rate(p.getUniqueId()) * seconds * freePercent(p.getUniqueId()) / 100.0;
        data().set(p.getUniqueId(), PlayerData.OFFLINE_SECONDS, null);
        plugin.money().give(p, amount);
        plugin.messages().send(p, "offline-claimed", "money", Numbers.money(amount));
        plugin.sounds().sell(p);
    }

    public void claimWithGold(Player p) {
        long seconds = owedSeconds(p.getUniqueId());
        if (seconds <= 0) return;
        int cost = goldCost(seconds);
        double gold = gold(p);
        if (gold < 0) {
            plugin.messages().send(p, "offline-no-gold-plugin");
            return;
        }
        if (gold < cost) {
            plugin.messages().send(p, "offline-not-enough-gold", "cost", cost, "gold", Numbers.format(gold));
            plugin.sounds().error(p);
            return;
        }
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                Text.fill(s().goldTakeCommand(), "player", p.getName(), "amount", cost));
        double amount = rate(p.getUniqueId()) * seconds;
        data().set(p.getUniqueId(), PlayerData.OFFLINE_SECONDS, null);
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
            return 3;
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
            double rate = rate(id);
            double full = rate * seconds;
            double pct = freePercent(id);
            set(11, Icons.of(gui(), "offline.free", Material.LIME_DYE, "percent", Numbers.format(pct),
                    "money", Numbers.money(full * pct / 100), "time", WeekClock.duration(seconds * 1000)), click -> {
                viewer.closeInventory();
                claimFree(viewer);
            });
            set(13, Icons.of(gui(), "offline.info", Material.CLOCK, "time", WeekClock.duration(seconds * 1000),
                    "rate", Numbers.money(rate)), null);
            set(15, Icons.of(gui(), "offline.gold", Material.GOLD_INGOT, "cost", goldCost(seconds),
                    "money", Numbers.money(full), "time", WeekClock.duration(seconds * 1000)), click -> {
                viewer.closeInventory();
                claimWithGold(viewer);
            });
        }
    }
}
