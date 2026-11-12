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

    /** Balance, {@code -1} when PlaceholderAPI / PlayerPoints is missing. */
    public double balance(Player p) {
        return plugin.offline().gold(p);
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
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                Text.fill(plugin.more().goldTakeCommand(), "player", p.getName(), "amount", amount));
        return true;
    }
}
