package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.storage.Database;
import org.bukkit.Bukkit;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Items the server owes a player who was offline (owner 22/11/2026: /mail removed from the server). Online players get
 * them at once; offline ones on their next join. Into the inventory, what does not fit drops at their feet. No box, no
 * command: players cannot send each other anything. Kept in the old {@code mail} table, so waiting mail of the old
 * /mail is handed out the same way.
 */
public final class Deliveries implements Listener {

    private record Pending(long id, ItemStack[] items) {
    }

    private final GenCorePlugin plugin;
    private final Map<UUID, List<Pending>> waiting = new HashMap<>();
    private long nextId = 1;

    public Deliveries(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    public void load(List<Database.MailRow> rows) {
        for (Database.MailRow r : rows) {
            ItemStack[] items;
            try {
                items = ItemStack.deserializeItemsFromBytes(r.items());
            } catch (Exception ex) {
                plugin.getLogger().warning("Delivery " + r.id() + " could not be read: " + ex.getMessage());
                continue;
            }
            waiting.computeIfAbsent(r.receiver(), k -> new ArrayList<>()).add(new Pending(r.id(), items));
            nextId = Math.max(nextId, r.id() + 1);
        }
    }

    /** Gives items to a player: now when online, else on the next join. */
    public void give(UUID receiver, List<ItemStack> items) {
        List<ItemStack> real = new ArrayList<>();
        for (ItemStack i : items) if (i != null && !i.getType().isAir()) real.add(i);
        if (real.isEmpty()) return;
        Player online = Bukkit.getPlayer(receiver);
        if (online != null) {
            if (hand(online, real.toArray(new ItemStack[0]))) plugin.messages().send(online, "delivery-dropped");
            return;
        }
        ItemStack[] arr = real.toArray(new ItemStack[0]);
        Pending p = new Pending(nextId++, arr);
        waiting.computeIfAbsent(receiver, k -> new ArrayList<>()).add(p);
        plugin.db().saveMail(new Database.MailRow(p.id(), receiver, null, "GenPvP", System.currentTimeMillis(),
                ItemStack.serializeItemsAsBytes(arr)));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (!waiting.containsKey(p.getUniqueId())) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) deliver(p);
        }, 40L);
    }

    /** Everything that waits for the player: into the inventory, the rest at their feet. */
    public void deliver(Player p) {
        List<Pending> list = waiting.remove(p.getUniqueId());
        if (list == null || list.isEmpty()) return;
        boolean dropped = false;
        int count = 0;
        for (Pending d : list) {
            plugin.db().deleteMail(d.id());
            dropped |= hand(p, d.items());
            for (ItemStack i : d.items()) if (i != null) count += i.getAmount();
        }
        plugin.messages().send(p, "delivery-received", "count", count);
        if (dropped) plugin.messages().send(p, "delivery-dropped");
        plugin.sounds().success(p);
    }

    /** True when something did not fit and dropped (only the player can pick it up). */
    private static boolean hand(Player p, ItemStack[] items) {
        boolean dropped = false;
        for (ItemStack i : items) {
            if (i == null || i.getType().isAir()) continue;
            for (ItemStack left : p.getInventory().addItem(i.clone()).values()) {
                Item e = p.getWorld().dropItem(p.getLocation(), left);
                e.setPickupDelay(0);
                e.setOwner(p.getUniqueId());
                dropped = true;
            }
        }
        return dropped;
    }
}
