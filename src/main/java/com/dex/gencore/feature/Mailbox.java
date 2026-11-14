package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.gui.Gui;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.storage.Database;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Mail delivery: send items to any player, even offline ("Send Gift": pick a player, put the items in a box, close
 * it). Deliveries wait in the Mail tab until collected. Saved in the database (lifetime).
 */
public final class Mailbox implements Listener {

    public record Mail(long id, UUID receiver, UUID sender, String senderName, long sentAt, ItemStack[] items) {
    }

    /** The box a sender fills; closing it sends the items. */
    public static final class GiftBox implements InventoryHolder {
        private final UUID receiver;
        private final String receiverName;
        private Inventory inventory;

        GiftBox(UUID receiver, String receiverName) {
            this.receiver = receiver;
            this.receiverName = receiverName;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final GenCorePlugin plugin;
    private final Map<UUID, List<Mail>> boxes = new HashMap<>();
    private long nextId = 1;

    public Mailbox(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    public void load(List<Database.MailRow> rows) {
        for (Database.MailRow r : rows) {
            ItemStack[] items;
            try {
                items = ItemStack.deserializeItemsFromBytes(r.items());
            } catch (Exception ex) {
                plugin.getLogger().warning("Mail " + r.id() + " could not be read: " + ex.getMessage());
                continue;
            }
            boxes.computeIfAbsent(r.receiver(), k -> new ArrayList<>())
                    .add(new Mail(r.id(), r.receiver(), r.sender(), r.senderName(), r.sentAt(), items));
            nextId = Math.max(nextId, r.id() + 1);
        }
    }

    public List<Mail> of(UUID p) {
        return boxes.getOrDefault(p, List.of());
    }

    /** Sends items (nothing when they are all empty). */
    public void send(UUID receiver, UUID sender, String senderName, List<ItemStack> items) {
        List<ItemStack> real = new ArrayList<>();
        for (ItemStack i : items) if (i != null && !i.getType().isAir()) real.add(i);
        if (real.isEmpty()) return;
        ItemStack[] arr = real.toArray(new ItemStack[0]);
        Mail m = new Mail(nextId++, receiver, sender, senderName, System.currentTimeMillis(), arr);
        boxes.computeIfAbsent(receiver, k -> new ArrayList<>()).add(m);
        plugin.db().saveMail(new Database.MailRow(m.id(), receiver, sender, senderName, m.sentAt(),
                ItemStack.serializeItemsAsBytes(arr)));
        Player online = Bukkit.getPlayer(receiver);
        if (online != null) plugin.messages().send(online, "mail-received", "player", senderName);
    }

    /** Collects a delivery; items that do not fit are dropped at the player's feet. */
    public void collect(Player p, Mail m) {
        List<Mail> list = boxes.get(p.getUniqueId());
        if (list == null || !list.remove(m)) return;
        plugin.db().deleteMail(m.id());
        for (ItemStack i : m.items()) {
            if (i == null) continue;
            p.getInventory().addItem(i).values().forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
        }
        plugin.messages().send(p, "mail-collected", "player", m.senderName());
        plugin.sounds().success(p);
    }

    /** Opens the box to fill for a receiver. */
    public void openBox(Player sender, OfflinePlayer receiver) {
        if (receiver.getUniqueId().equals(sender.getUniqueId())) {
            plugin.messages().send(sender, "mail-self");
            return;
        }
        String name = receiver.getName() == null ? "?" : receiver.getName();
        GiftBox box = new GiftBox(receiver.getUniqueId(), name);
        box.inventory = Bukkit.createInventory(box, 27, Text.color(Text.fill(
                plugin.gui().str("mail.box-title", "Send to %player%"), "player", name)));
        sender.openInventory(box.inventory);
        plugin.messages().send(sender, "mail-box-hint", "player", name);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof GiftBox box)) return;
        if (!(event.getPlayer() instanceof Player p)) return;
        List<ItemStack> items = new ArrayList<>();
        for (ItemStack i : box.inventory.getContents()) if (i != null && !i.getType().isAir()) items.add(i);
        box.inventory.clear();
        if (items.isEmpty()) return;
        items.removeIf(plugin.playerListener()::isMenu);
        if (items.isEmpty()) return;
        send(box.receiver, p.getUniqueId(), p.getName(), items);
        plugin.messages().send(p, "mail-sent", "player", box.receiverName, "count", items.size());
        plugin.sounds().success(p);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (of(p.getUniqueId()).isEmpty()) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) deliver(p);
        }, 40L);
    }

    /**
     * GenPvP: players cannot mail each other (dupe risk); only the server sends deliveries (enchanting item that
     * did not fit...). They go into the inventory on join / {@code /mail}; a delivery that does not fit waits.
     * Returns how many deliveries still wait.
     */
    public int deliver(Player p) {
        List<Mail> list = boxes.get(p.getUniqueId());
        if (list == null || list.isEmpty()) return 0;
        for (Mail m : List.copyOf(list)) {
            if (!fits(p, m.items())) continue;
            if (!list.remove(m)) continue;
            plugin.db().deleteMail(m.id());
            for (ItemStack i : m.items()) if (i != null && !i.getType().isAir()) p.getInventory().addItem(i.clone());
            plugin.messages().send(p, "mail-collected", "player", m.senderName());
            plugin.sounds().success(p);
        }
        int left = list.size();
        if (left > 0) plugin.messages().send(p, "mail-waiting", "count", left);
        return left;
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

    // ------------------------------------------------------------------ menu

    private String time(long ms) {
        return DateTimeFormatter.ofPattern(plugin.gui().str("mail.time-format", "dd/MM/yyyy HH:mm"))
                .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms));
    }

    public MenuTab tab() {
        return new MenuTab() {
            @Override
            public String id() {
                return "mail";
            }

            @Override
            public ItemStack icon(Player viewer) {
                return Icons.of(plugin.gui(), "mail.tab", Material.ENDER_CHEST, "count", of(viewer.getUniqueId()).size());
            }

            @Override
            public String title(Player viewer) {
                return plugin.gui().str("mail.title", "Your Deliveries");
            }

            @Override
            public int pages(Player viewer) {
                return Paging.pages(of(viewer.getUniqueId()).size(), Math.max(1, cells().length));
            }

            private int[] cells() {
                return com.dex.gencore.gui.Layout.tab(plugin.gui(), "mail").all('O');
            }

            @Override
            public void render(Player viewer, int page, Pane pane) {
                List<Mail> mails = new ArrayList<>(of(viewer.getUniqueId()));
                mails.sort(Comparator.comparingLong(Mail::sentAt).reversed());
                int[] cells = cells();
                if (mails.isEmpty()) {
                    pane.content(com.dex.gencore.gui.Layout.tab(plugin.gui(), "mail").middle('O'),
                            Icons.of(plugin.gui(), "mail.empty", Material.MINECART), null);
                }
                int i = 0;
                for (Mail m : Paging.page(mails, page, Math.max(1, cells.length))) {
                    if (i >= cells.length) break;
                    List<String> lore = new ArrayList<>(Text.fill(plugin.gui().list("mail.entry-lore"),
                            "player", m.senderName(), "time", time(m.sentAt()), "count", m.items().length));
                    int shown = 0;
                    for (ItemStack it : m.items()) {
                        if (it == null) continue;
                        if (shown++ >= 6) {
                            lore.add(Text.fill(plugin.gui().str("mail.more", "&7... and %more% more"), "more",
                                    m.items().length - 6));
                            break;
                        }
                        lore.add(Text.fill(plugin.gui().str("mail.item-line", "&7- &fx%amount% %item%"),
                                "amount", it.getAmount(), "item", itemName(it)));
                    }
                    lore.addAll(plugin.gui().list("mail.entry-click"));
                    pane.content(cells[i++], Icons.of(Material.CHEST_MINECART, Text.fill(plugin.gui().str("mail.entry-name",
                            "&eDelivery from %player%"), "player", m.senderName()), lore), click -> {
                        if (click == ClickType.LEFT) {
                            collect(viewer, m);
                            pane.redraw();
                        }
                    });
                }
                // players send gifts only when mail.player-send is on (off in GenPvP: dupe risk)
                if (plugin.gui().bool("mail.player-send", false)) {
                    pane.footer(1, Icons.of(plugin.gui(), "mail.send", Material.CAKE), click -> {
                        viewer.closeInventory();
                        new PlayerPicker(viewer, 0).open();
                    });
                }
            }
        };
    }

    private static String itemName(ItemStack it) {
        if (it.hasItemMeta() && it.getItemMeta().hasDisplayName()) {
            return net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacyAmpersand()
                    .serialize(it.getItemMeta().displayName());
        }
        String n = it.getType().name().toLowerCase().replace('_', ' ');
        return Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    /** Online players to send a gift to ({@code /mail send <player>} reaches offline ones). */
    private final class PlayerPicker extends Gui {
        private int page;

        PlayerPicker(Player viewer, int page) {
            super(viewer);
            this.page = page;
        }

        @Override
        protected int rows() {
            return com.dex.gencore.gui.Layout.menu(plugin.gui(), "mail.pick").rows(6);
        }

        @Override
        protected String title() {
            return plugin.gui().str("mail.pick-title", "Send Gift - Pick a player");
        }

        @Override
        protected void draw() {
            List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
            players.remove(viewer);
            players.sort(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));
            var l = com.dex.gencore.gui.Layout.menu(plugin.gui(), "mail.pick");
            int[] list = l.all('O');
            int i = 0;
            for (Player target : Paging.page(players, page, Math.max(1, list.length))) {
                if (i >= list.length) break;
                ItemStack head = Icons.of(Material.PLAYER_HEAD, Text.fill(plugin.gui().str("mail.pick-name", "&e%player%"),
                        "player", target.getName()), plugin.gui().list("mail.pick-lore"));
                if (head.getItemMeta() instanceof SkullMeta sm) {
                    com.dex.gencore.util.Heads.owner(sm, target.getUniqueId(), target.getName());
                    head.setItemMeta(sm);
                }
                set(list[i++], head, click -> openBox(viewer, target));
            }
            if (page > 0) set(l.slot('<'), Icons.of(plugin.gui(), "menu.prev", Material.ARROW), click -> {
                page--;
                refresh();
            });
            if ((page + 1) * Math.max(1, list.length) < players.size()) set(l.slot('>'), Icons.of(plugin.gui(), "menu.next", Material.ARROW), click -> {
                page++;
                refresh();
            });
            set(l.slot('I'), Icons.of(plugin.gui(), "mail.pick-info", Material.OAK_SIGN), null);
        }
    }
}
