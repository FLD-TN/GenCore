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
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Items the server owes a player, two ways, both kept in the old {@code mail} table (lifetime, one id counter):
 * <ul>
 *     <li>deliveries (owner 22/11/2026): online players get them at once, offline ones on their next join; into the
 *     inventory, what does not fit drops at their feet;</li>
 *     <li>the mailbox (owner 01/12/2026, {@code /mail} back for now): packages that wait until the player takes them
 *     in {@code /mail} (Cứ Điểm apples while the clan vault is closed, generators left on the map at a map reset).
 *     A package is only taken when it all fits: nothing drops on the ground. Rows have {@link #MAILBOX} as sender.</li>
 * </ul>
 * No command lets players send each other anything.
 */
public final class Deliveries implements Listener {

    private record Pending(long id, ItemStack[] items) {
    }

    /** A package in the mailbox: {@code from} = where it comes from (legacy colours). */
    public record Mail(long id, UUID receiver, String from, long sentAt, ItemStack[] items) {
    }

    /** Sender of the mailbox rows (deliveries have none). */
    public static final UUID MAILBOX = new UUID(0L, 1L);

    private final GenCorePlugin plugin;
    private final Map<UUID, List<Pending>> waiting = new HashMap<>();
    private final Map<UUID, List<Mail>> boxes = new HashMap<>();
    private long nextId = 1;

    public Deliveries(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    public void load(List<Database.MailRow> rows) {
        for (Database.MailRow r : rows) {
            nextId = Math.max(nextId, r.id() + 1);
            ItemStack[] items;
            try {
                items = ItemStack.deserializeItemsFromBytes(r.items());
            } catch (Exception ex) {
                plugin.getLogger().warning("Delivery " + r.id() + " could not be read: " + ex.getMessage());
                continue;
            }
            if (MAILBOX.equals(r.sender())) {
                boxes.computeIfAbsent(r.receiver(), k -> new ArrayList<>())
                        .add(new Mail(r.id(), r.receiver(), r.senderName(), r.sentAt(), items));
            } else {
                waiting.computeIfAbsent(r.receiver(), k -> new ArrayList<>()).add(new Pending(r.id(), items));
            }
        }
    }

    private static List<ItemStack> real(List<ItemStack> items) {
        List<ItemStack> real = new ArrayList<>();
        for (ItemStack i : items) if (i != null && !i.getType().isAir()) real.add(i.clone());
        return real;
    }

    /** Gives items to a player: now when online, else on the next join. */
    public void give(UUID receiver, List<ItemStack> items) {
        List<ItemStack> real = real(items);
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

    // ------------------------------------------------------------------ mailbox

    /** Puts a package in the player's mailbox ({@code /mail}); online players are told. */
    public void mail(UUID receiver, String from, List<ItemStack> items) {
        List<ItemStack> real = real(items);
        if (real.isEmpty()) return;
        ItemStack[] arr = real.toArray(new ItemStack[0]);
        String source = from == null || from.isBlank() ? "GenPvP" : from;
        Mail m = new Mail(nextId++, receiver, source, System.currentTimeMillis(), arr);
        boxes.computeIfAbsent(receiver, k -> new ArrayList<>()).add(m);
        plugin.db().saveMail(new Database.MailRow(m.id(), receiver, MAILBOX, source, m.sentAt(),
                ItemStack.serializeItemsAsBytes(arr)));
        Player online = Bukkit.getPlayer(receiver);
        if (online != null) plugin.messages().send(online, "mail-received", "from", source);
    }

    /** Packages of a player, newest first. */
    public List<Mail> mails(UUID p) {
        List<Mail> list = new ArrayList<>(boxes.getOrDefault(p, List.of()));
        list.sort(Comparator.comparingLong(Mail::sentAt).reversed());
        return list;
    }

    /** Takes a package: only when everything fits (nothing drops). False = not taken (message sent). */
    public boolean take(Player p, Mail m) {
        List<Mail> list = boxes.get(p.getUniqueId());
        if (list == null || !list.contains(m)) return false;
        if (!fits(p, m.items())) {
            plugin.messages().send(p, "mail-full");
            plugin.sounds().error(p);
            return false;
        }
        list.remove(m);
        if (list.isEmpty()) boxes.remove(p.getUniqueId());
        plugin.db().deleteMail(m.id());
        for (ItemStack i : m.items()) if (i != null && !i.getType().isAir()) p.getInventory().addItem(i.clone());
        plugin.messages().send(p, "mail-taken", "from", m.from());
        plugin.sounds().success(p);
        return true;
    }

    /** Takes every package that fits, oldest first. Returns how many were taken. */
    public int takeAll(Player p) {
        List<Mail> list = mails(p.getUniqueId());
        java.util.Collections.reverse(list);
        int taken = 0;
        boolean full = false;
        for (Mail m : list) {
            if (!fits(p, m.items())) {
                full = true;
                continue;
            }
            List<Mail> own = boxes.get(p.getUniqueId());
            if (own == null || !own.remove(m)) continue;
            if (own.isEmpty()) boxes.remove(p.getUniqueId());
            plugin.db().deleteMail(m.id());
            for (ItemStack i : m.items()) if (i != null && !i.getType().isAir()) p.getInventory().addItem(i.clone());
            taken++;
        }
        if (taken > 0) {
            plugin.messages().send(p, "mail-taken-all", "count", taken);
            plugin.sounds().success(p);
        }
        if (full) {
            plugin.messages().send(p, "mail-full");
            if (taken == 0) plugin.sounds().error(p);
        }
        return taken;
    }

    private static boolean fits(Player p, ItemStack[] items) {
        org.bukkit.inventory.Inventory copy = Bukkit.createInventory(null, 36);
        ItemStack[] own = p.getInventory().getStorageContents();
        ItemStack[] clone = new ItemStack[36];
        for (int i = 0; i < Math.min(36, own.length); i++) clone[i] = own[i] == null ? null : own[i].clone();
        copy.setContents(clone);
        for (ItemStack i : items) {
            if (i == null || i.getType().isAir()) continue;
            if (!copy.addItem(i.clone()).isEmpty()) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ join

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        boolean owed = waiting.containsKey(p.getUniqueId());
        boolean mail = boxes.containsKey(p.getUniqueId());
        if (!owed && !mail) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            if (owed) deliver(p);
            int n = boxes.getOrDefault(p.getUniqueId(), List.of()).size();
            if (n > 0) plugin.messages().send(p, "mail-waiting", "count", n);
        }, 60L);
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
