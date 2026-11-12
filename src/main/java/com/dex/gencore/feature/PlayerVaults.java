package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Player vaults: private chests kept forever (lifetime). How many: {@code genpvp.vaults.<n>} (highest), at least
 * {@code player-vaults.default}. {@code /pv [n]} or the Player Vaults tab. Saved when closed and at shutdown.
 */
public final class PlayerVaults implements Listener, TabExecutor {

    public static final class Holder implements InventoryHolder {
        private final UUID owner;
        private final int n;
        private Inventory inventory;

        Holder(UUID owner, int n) {
            this.owner = owner;
            this.n = n;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final GenCorePlugin plugin;
    private final Map<String, Holder> open = new HashMap<>();

    public PlayerVaults(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg cfg() {
        return plugin.loadoutCfg();
    }

    public int max() {
        return Math.max(1, Math.min(54, cfg().integer("player-vaults.max", 9)));
    }

    public int owned(Player p) {
        int n = cfg().integer("player-vaults.default", 1);
        for (PermissionAttachmentInfo info : p.getEffectivePermissions()) {
            if (!info.getValue() || !info.getPermission().startsWith("genpvp.vaults.")) continue;
            try {
                n = Math.max(n, Integer.parseInt(info.getPermission().substring("genpvp.vaults.".length())));
            } catch (NumberFormatException ignored) {
                // not a number
            }
        }
        return Math.max(0, Math.min(max(), n));
    }

    /** Opens vault {@code n} (1-based) of {@code owner} for {@code viewer} (staff may open others). */
    public void open(Player viewer, UUID owner, int n) {
        String key = owner + ":" + n;
        Holder h = open.get(key);
        if (h == null) {
            h = new Holder(owner, n);
            int rows = Math.max(1, Math.min(6, cfg().integer("player-vaults.rows", 6)));
            h.inventory = Bukkit.createInventory(h, rows * 9, Text.color(Text.fill(
                    plugin.gui().str("vaults.vault-title", "Vault #%n%"), "n", n)));
            try {
                byte[] data = plugin.db().loadVault(owner, n);
                if (data != null) {
                    ItemStack[] items = ItemStack.deserializeItemsFromBytes(data);
                    for (int i = 0; i < items.length && i < h.inventory.getSize(); i++) h.inventory.setItem(i, items[i]);
                }
            } catch (Exception ex) {
                plugin.getLogger().severe("Could not read vault " + n + " of " + owner + ": " + ex.getMessage());
                plugin.messages().send(viewer, "vault-error");
                return;
            }
            open.put(key, h);
        }
        viewer.openInventory(h.inventory);
        plugin.sounds().click(viewer);
    }

    private void save(Holder h) {
        plugin.db().saveVault(h.owner, h.n, ItemStack.serializeItemsAsBytes(h.inventory.getContents()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof Holder h)) return;
        save(h);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (h.inventory.getViewers().isEmpty()) open.remove(h.owner + ":" + h.n);
        });
    }

    public void saveAll() {
        for (Holder h : open.values()) save(h);
    }

    // ------------------------------------------------------------------ /pv [n] [player]

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Players only");
            return true;
        }
        if (args.length == 0) {
            if (!plugin.menus().openTab(p, "vaults")) open(p, p.getUniqueId(), 1);
            return true;
        }
        int n;
        try {
            n = Integer.parseInt(args[0]);
        } catch (NumberFormatException ex) {
            plugin.messages().send(p, "vault-usage");
            return true;
        }
        if (args.length > 1 && p.hasPermission("gencore.admin")) {
            var target = Bukkit.getOfflinePlayerIfCached(args[1]);
            if (target == null) {
                plugin.messages().send(p, "player-not-found", "player", args[1]);
                return true;
            }
            open(p, target.getUniqueId(), Math.max(1, Math.min(max(), n)));
            return true;
        }
        if (n < 1 || n > owned(p)) {
            plugin.messages().send(p, "vault-locked", "n", n, "owned", owned(p));
            plugin.sounds().error(p);
            return true;
        }
        open(p, p.getUniqueId(), n);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1 && sender instanceof Player p) for (int i = 1; i <= owned(p); i++) out.add(String.valueOf(i));
        return out;
    }

    // ------------------------------------------------------------------ menu

    public MenuTab tab() {
        return new MenuTab() {
            @Override
            public String id() {
                return "vaults";
            }

            @Override
            public ItemStack icon(Player viewer) {
                return Icons.of(plugin.gui(), "vaults.tab", Material.CHEST, "owned", owned(viewer), "max", max());
            }

            @Override
            public String title(Player viewer) {
                return plugin.gui().str("vaults.title", "Player Vaults");
            }

            @Override
            public void render(Player viewer, int page, Pane pane) {
                int owned = owned(viewer);
                for (int n = 1; n <= max() && n <= CONTENT; n++) {
                    final int vault = n;
                    if (n <= owned) {
                        pane.content(n - 1, Icons.of(plugin.gui(), "vaults.owned", Material.CHEST, "n", n),
                                click -> open(viewer, viewer.getUniqueId(), vault));
                    } else {
                        pane.content(n - 1, Icons.of(plugin.gui(), "vaults.locked", Material.RED_STAINED_GLASS_PANE,
                                "n", n), null);
                    }
                }
                pane.footer(1, Icons.of(plugin.gui(), "vaults.ranks", Material.GOLD_INGOT), click ->
                        pane.openTab(plugin.gui().str("vaults.ranks.tab", "xushop:ranks")));
            }
        };
    }
}
