package com.dex.gencore.profile;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Xu (PlayerPoints) through the placeholder and the take command of config.yml (offline-income). */
public final class Xu {

    private final GenCorePlugin plugin;

    public Xu(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    /** Balance, {@code -1} when PlayerPoints is missing. PlayerPoints' API first, the placeholder otherwise. */
    public double balance(Player p) {
        int api = com.dex.gencore.hook.PlayerPointsHook.balance(p.getUniqueId());
        if (api >= 0) return api;
        return plugin.offline().placeholderGold(p);
    }

    /** Takes Xu with messages; false (and a message) when the player has too little. */
    public boolean take(Player p, long amount) {
        if (amount <= 0) return true;
        double xu = balance(p);
        if (xu < 0) {
            plugin.messages().send(p, "offline-no-gold-plugin");
            plugin.sounds().error(p);
            return false;
        }
        if (xu < amount) {
            plugin.messages().send(p, "offline-not-enough-gold", "cost", Numbers.grouped(amount),
                    "gold", Numbers.grouped((long) xu));
            plugin.sounds().error(p);
            return false;
        }
        if (com.dex.gencore.hook.PlayerPointsHook.available()) {
            // exact: false when PlayerPoints did not take it (nothing is given then)
            if (com.dex.gencore.hook.PlayerPointsHook.take(p.getUniqueId(), (int) Math.min(Integer.MAX_VALUE, amount))) {
                return true;
            }
            plugin.messages().send(p, "offline-not-enough-gold", "cost", Numbers.grouped(amount),
                    "gold", Numbers.grouped((long) Math.max(0, balance(p))));
            plugin.sounds().error(p);
            return false;
        }
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                Text.fill(plugin.more().goldTakeCommand(), "player", p.getName(), "amount", amount));
        return true;
    }
}
