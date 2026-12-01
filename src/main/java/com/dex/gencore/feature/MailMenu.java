package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.gui.Gui;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.gui.Layout;
import com.dex.gencore.util.Text;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code /mail} (owner 01/12/2026, back for now): the packages the server keeps for the player ({@link Deliveries#mail}).
 * Left click takes one, the A button takes all that fit. Players cannot send anything.
 */
public final class MailMenu extends Gui {

    private final GenCorePlugin plugin;
    private int page;

    public MailMenu(GenCorePlugin plugin, Player viewer, int page) {
        super(viewer);
        this.plugin = plugin;
        this.page = page;
    }

    public static TabExecutor command(GenCorePlugin plugin) {
        return new TabExecutor() {
            @Override
            public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Players only");
                    return true;
                }
                new MailMenu(plugin, p, 0).open();
                return true;
            }

            @Override
            public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
                return List.of();
            }
        };
    }

    private Layout layout() {
        return Layout.menu(plugin.gui(), "mail");
    }

    @Override
    protected int rows() {
        return layout().rows(4);
    }

    @Override
    protected String title() {
        return plugin.gui().str("mail.title", "Hộp thư");
    }

    private String time(long ms) {
        try {
            return DateTimeFormatter.ofPattern(plugin.gui().str("mail.time-format", "dd/MM HH:mm"))
                    .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms));
        } catch (IllegalArgumentException ex) {
            return DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms));
        }
    }

    @Override
    protected void draw() {
        Layout l = layout();
        int[] cells = l.all('O');
        int per = Math.max(1, cells.length);
        List<Deliveries.Mail> mails = plugin.deliveries().mails(viewer.getUniqueId());
        int pages = Math.max(1, (mails.size() + per - 1) / per);
        if (page >= pages) page = pages - 1;
        if (mails.isEmpty()) {
            set(l.middle('O'), Icons.of(plugin.gui(), "mail.empty", Material.MINECART), null);
        }
        int from = page * per;
        for (int i = 0; i < cells.length && from + i < mails.size(); i++) {
            Deliveries.Mail m = mails.get(from + i);
            List<String> lore = new ArrayList<>(Text.fill(plugin.gui().list("mail.entry-lore"),
                    "from", m.from(), "time", time(m.sentAt())));
            int shown = 0;
            int total = 0;
            for (ItemStack it : m.items()) if (it != null) total++;
            for (ItemStack it : m.items()) {
                if (it == null) continue;
                if (shown++ >= 8) {
                    lore.add(Text.fill(plugin.gui().str("mail.more", "&7... và %more% món khác"), "more", total - 8));
                    break;
                }
                lore.add(Text.fill(plugin.gui().str("mail.item-line", " &7▪ &fx%amount% %item%"),
                        "amount", it.getAmount(), "item", itemName(it)));
            }
            lore.addAll(plugin.gui().list("mail.entry-click"));
            ItemStack icon = Icons.of(Icons.material(plugin.gui().str("mail.entry-material", "CHEST_MINECART"),
                    Material.CHEST_MINECART), Text.fill(plugin.gui().str("mail.entry-name", "&#FF9F43%from%"),
                    "from", m.from()), lore);
            set(cells[i], icon, click -> {
                if (click != ClickType.LEFT && click != ClickType.SHIFT_LEFT) return;
                if (plugin.deliveries().take(viewer, m)) refresh();
            });
        }
        if (page > 0) set(l.slot('<'), Icons.of(plugin.gui(), "menu.prev", Material.ARROW), click -> {
            page--;
            refresh();
        });
        if (page + 1 < pages) set(l.slot('>'), Icons.of(plugin.gui(), "menu.next", Material.ARROW), click -> {
            page++;
            refresh();
        });
        // owner 01/12/2026: an empty mailbox shows only its empty icon (no info sign)
        if (!mails.isEmpty()) {
            set(l.slot('I'), Icons.of(plugin.gui(), "mail.info", Material.OAK_SIGN, "count", mails.size()), null);
            set(l.slot('A'), Icons.of(plugin.gui(), "mail.take-all", Material.HOPPER, "count", mails.size()), click -> {
                if (click != ClickType.LEFT && click != ClickType.SHIFT_LEFT) return;
                if (plugin.deliveries().takeAll(viewer) > 0) refresh();
            });
        }
    }

    /** The item's own name (colours kept), else its material in words. */
    static String itemName(ItemStack it) {
        if (it.hasItemMeta() && it.getItemMeta().hasDisplayName()) {
            return net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacyAmpersand()
                    .serialize(it.getItemMeta().displayName());
        }
        if (it.getType() == Material.ENCHANTED_GOLDEN_APPLE) return "&dEnchanted Golden Apple";
        if (it.getType() == Material.GOLDEN_APPLE) return "&eGolden Apple";
        String n = it.getType().name().toLowerCase().replace('_', ' ');
        StringBuilder b = new StringBuilder();
        for (String w : n.split(" ")) {
            if (w.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return "&f" + b;
    }
}
