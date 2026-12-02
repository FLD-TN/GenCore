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
    /** Vaults being read from the database right now (a second click waits for the first). */
    private final java.util.Set<String> loading = new java.util.HashSet<>();

    public PlayerVaults(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg cfg() {
        return plugin.loadoutCfg();
    }

    /** Owner 02/12/2026: /pv moved to AxVaults for now (loadout.yml player-vaults.enabled). /pvadmin still works. */
    public boolean enabled() {
        return cfg().bool("player-vaults.enabled", false);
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
        // no vault in combat (Pika: no shop / storage while fighting); staff may still look
        if (!viewer.hasPermission("gencore.admin") && plugin.denyInCombat(viewer)) return;
        String key = owner + ":" + n;
        Holder h = open.get(key);
        if (h != null) {
            viewer.openInventory(h.inventory);
            plugin.sounds().click(viewer);
            return;
        }
        if (!loading.add(key)) return;
        // read on the database thread: the main thread does not wait behind queued writes
        plugin.db().async(() -> plugin.db().queryVault(owner, n), data -> {
            loading.remove(key);
            Holder again = open.get(key);
            if (again == null) {
                again = new Holder(owner, n);
                int rows = Math.max(1, Math.min(6, cfg().integer("player-vaults.rows", 6)));
                again.inventory = Bukkit.createInventory(again, rows * 9, Text.color(Text.fill(
                        plugin.gui().str("vaults.vault-title", "Túi #%n%"), "n", n)));
                try {
                    if (data != null) {
                        ItemStack[] items = ItemStack.deserializeItemsFromBytes(data);
                        for (int i = 0; i < items.length && i < again.inventory.getSize(); i++) {
                            again.inventory.setItem(i, items[i]);
                        }
                    }
                } catch (Exception ex) {
                    plugin.getLogger().severe("Could not read vault " + n + " of " + owner + ": " + ex.getMessage());
                    if (viewer.isOnline()) plugin.messages().send(viewer, "vault-error");
                    return;
                }
                open.put(key, again);
            }
            if (!viewer.isOnline()) return;
            viewer.openInventory(again.inventory);
            plugin.sounds().click(viewer);
        }, error -> {
            loading.remove(key);
            plugin.getLogger().severe("Could not read vault " + n + " of " + owner + ": " + error.getMessage());
            if (viewer.isOnline()) plugin.messages().send(viewer, "vault-error");
        }, plugin);
    }

    private void save(Holder h) {
        plugin.db().saveVault(h.owner, h.n, ItemStack.serializeItemsAsBytes(h.inventory.getContents()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof Holder h)) return;
        save(h);
        // the player's own file at once too: a crash right after can never keep the items in both places
        if (event.getPlayer() instanceof Player p && p.isOnline()) p.saveData();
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

    // ------------------------------------------------------------------ /pvadmin <player> [n]

    /**
     * {@code /pvadmin <player> [n]} (owner 23/11/2026): staff open (and may edit) a vault of any player, online or
     * not. The same inventory as the owner's when both have it open, so nothing is lost or copied.
     */
    public TabExecutor adminCommand() {
        return new TabExecutor() {
            @Override
            public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
                if (!sender.hasPermission("gencore.admin")) {
                    plugin.messages().send(sender, "no-permission");
                    return true;
                }
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Players only");
                    return true;
                }
                if (args.length == 0) {
                    p.sendMessage(Text.color("&#FFD166/" + label + " <tên> [số túi 1-" + max() + "]"));
                    return true;
                }
                var target = Bukkit.getOfflinePlayerIfCached(args[0]);
                if (target == null) {
                    plugin.messages().send(p, "player-not-found", "player", args[0]);
                    return true;
                }
                int n = 1;
                if (args.length > 1) {
                    try {
                        n = Integer.parseInt(args[1]);
                    } catch (NumberFormatException ex) {
                        p.sendMessage(Text.color("&#FF6B6B✘ Số túi phải là số từ 1 đến " + max()));
                        return true;
                    }
                }
                if (n < 1 || n > max()) {
                    p.sendMessage(Text.color("&#FF6B6B✘ Số túi phải từ 1 đến " + max()));
                    return true;
                }
                p.sendMessage(Text.color("&#7CFC9A✔ Mở túi #" + n + " của &f" + target.getName()));
                open(p, target.getUniqueId(), n);
                return true;
            }

            @Override
            public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
                List<String> out = new ArrayList<>();
                if (!sender.hasPermission("gencore.admin")) return out;
                if (args.length == 1) {
                    for (Player o : Bukkit.getOnlinePlayers()) {
                        if (o.getName().toLowerCase().startsWith(args[0].toLowerCase())) out.add(o.getName());
                    }
                } else if (args.length == 2) {
                    for (int i = 1; i <= max(); i++) out.add(String.valueOf(i));
                }
                return out;
            }
        };
    }

    // ------------------------------------------------------------------ name / icon (Pika: right click icon, shift right rename)

    /** viewer -> vault waiting for a new icon (next click on an item of the inventory). */
    private final Map<UUID, Integer> pickingIcon = new HashMap<>();
    /** viewer -> vault being renamed in chat. */
    private final Map<UUID, Integer> renaming = new java.util.concurrent.ConcurrentHashMap<>();

    public String name(UUID owner, int n) {
        String v = com.dex.gencore.api.GenMenuApi.profile(owner, "pv.name." + n);
        return v == null || v.isBlank() ? Text.fill(plugin.gui().str("vaults.default-name", "Túi #%n%"), "n", n) : v;
    }

    private Material vaultIcon(UUID owner, int n) {
        String v = com.dex.gencore.api.GenMenuApi.profile(owner, "pv.icon." + n);
        Material m = v == null ? null : Material.matchMaterial(v);
        return m == null || m.isAir() || !m.isItem() ? Icons.material(plugin.gui().str("vaults.owned.material", "CHEST"),
                Material.CHEST) : m;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(io.papermc.paper.event.player.AsyncChatEvent event) {
        Player p = event.getPlayer();
        Integer n = renaming.remove(p.getUniqueId());
        if (n == null) return;
        event.setCancelled(true);
        String raw = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(event.message()).trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline()) return;
            if (!raw.equalsIgnoreCase("cancel") && !raw.isEmpty()) {
                // colour codes allowed, formats (bold, magic...) not; at most 24 visible characters
                String clean = raw.replaceAll("(?i)&[k-o]", "").replace("\u00a7", "");
                if (Text.plain(clean).length() > 24) {
                    plugin.messages().send(p, "vault-name-long");
                } else {
                    com.dex.gencore.api.GenMenuApi.profile(p.getUniqueId(), "pv.name." + n, clean);
                    plugin.messages().send(p, "vault-renamed", "n", n, "name", clean);
                }
            }
            plugin.menus().openTab(p, "vaults");
        });
    }

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        renaming.remove(event.getPlayer().getUniqueId());
        pickingIcon.remove(event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ menu

    /** vaults.layout: V = one cell per vault (Pika: 15 on 3 rows), chests owned, red glass locked, grey the rest. */
    private int[] cells() {
        return com.dex.gencore.gui.Layout.tab(plugin.gui(), "vaults").all('V');
    }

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
                return plugin.gui().str("vaults.title", "Túi đồ cá nhân");
            }

            @Override
            public void left(Player viewer) {
                pickingIcon.remove(viewer.getUniqueId());
            }

            @Override
            public void render(Player viewer, int page, Pane pane) {
                UUID me = viewer.getUniqueId();
                int owned = owned(viewer);
                Integer picking = pickingIcon.get(me);
                int[] cells = cells();
                for (int i = 0; i < cells.length; i++) {
                    final int vault = i + 1;
                    if (vault > max()) {
                        pane.content(cells[i], Icons.filler(Material.GRAY_STAINED_GLASS_PANE), null);
                    } else if (vault <= owned) {
                        boolean pick = picking != null && picking == vault;
                        List<String> lore = Text.fill(plugin.gui().list(pick ? "vaults.owned.picking-lore"
                                : "vaults.owned.lore"), "n", vault);
                        ItemStack item = Icons.of(vaultIcon(me, vault), Text.fill(plugin.gui().str("vaults.owned.name",
                                "&#FFA800&l%name%"), "name", name(me, vault), "n", vault), lore);
                        pane.content(cells[i], item, click -> {
                            if (click == org.bukkit.event.inventory.ClickType.SHIFT_RIGHT) {
                                pickingIcon.remove(me);
                                renaming.put(me, vault);
                                viewer.closeInventory();
                                plugin.messages().send(viewer, "vault-rename-prompt", "n", vault);
                            } else if (click == org.bukkit.event.inventory.ClickType.RIGHT) {
                                if (pick) pickingIcon.remove(me);
                                else pickingIcon.put(me, vault);
                                pane.redraw();
                            } else if (click == org.bukkit.event.inventory.ClickType.LEFT) {
                                pickingIcon.remove(me);
                                open(viewer, me, vault);
                            }
                        });
                    } else {
                        String rank = plugin.gui().str("vaults.unlock-ranks." + vault, "");
                        List<String> lore = Text.fill(plugin.gui().list(rank.isBlank() ? "vaults.locked.lore-no-rank"
                                : "vaults.locked.lore"), "n", vault, "rank", rank);
                        pane.content(cells[i], Icons.of(Material.RED_STAINED_GLASS_PANE, Text.fill(plugin.gui().str(
                                "vaults.locked.name", "&#FF5555Túi #%n%"), "n", vault), lore), click ->
                                pane.openTab(plugin.gui().str("vaults.ranks.tab", "xushop:ranks")));
                    }
                }
                pane.slot(50, Icons.of(plugin.gui(), "vaults.info", Material.BOOK), null);
            }

            @Override
            public void clickInventory(Player viewer, int slot, ItemStack item, org.bukkit.event.inventory.ClickType click,
                                       Pane pane) {
                Integer vault = pickingIcon.remove(viewer.getUniqueId());
                if (vault == null || item == null || item.getType().isAir()) return;
                com.dex.gencore.api.GenMenuApi.profile(viewer.getUniqueId(), "pv.icon." + vault, item.getType().name());
                plugin.messages().send(viewer, "vault-icon-set", "n", vault);
                plugin.sounds().success(viewer);
                pane.redraw();
            }
        };
    }
}
