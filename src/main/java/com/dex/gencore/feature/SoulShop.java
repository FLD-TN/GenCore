package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.profile.Stats;
import com.dex.gencore.season.WeekClock;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Souls ({@code soulshop.yml}): earned by killing mobs in the event worlds (bosses give more), spent in the Soul
 * Shop. The shop shows {@code rotation.size} items of the pool, the same for everyone, changing every day at
 * midnight ({@code timezone}). Souls belong to the season (player data).
 */
public final class SoulShop implements Listener {

    public static final String SOULS = "souls";

    private final GenCorePlugin plugin;
    /** Players looking at every item instead of today's. */
    private final Set<UUID> viewAll = new HashSet<>();

    public SoulShop(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg cfg() {
        return plugin.soulCfg();
    }

    public long souls(UUID p) {
        return plugin.playerData().getLong(p, SOULS, 0);
    }

    public void add(UUID p, long amount) {
        plugin.playerData().set(p, SOULS, Math.max(0, souls(p) + amount));
        if (amount > 0) plugin.stats().add(p, Stats.SOULS_EARNED, amount);
    }

    // ------------------------------------------------------------------ earning

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(EntityDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead instanceof Player) return;
        Player killer = dead.getKiller();
        if (killer == null) return;
        List<String> worlds = cfg().list("earn.worlds");
        if (!worlds.isEmpty() && !worlds.contains(dead.getWorld().getName())) return;
        long amount = -1;
        String custom = dead.customName() == null ? "" : Text.plain(
                net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(dead.customName()));
        for (String boss : cfg().keys("earn.bosses")) {
            if (!custom.isEmpty() && custom.toLowerCase().contains(boss.toLowerCase())) {
                amount = cfg().integer("earn.bosses." + boss, 25);
                break;
            }
        }
        if (amount < 0) amount = cfg().integer("earn.mobs." + dead.getType().name(), cfg().integer("earn.mobs.default", 1));
        if (amount <= 0) return;
        add(killer.getUniqueId(), amount);
        plugin.messages().actionbar(killer, "souls-gained", "amount", amount, "souls", souls(killer.getUniqueId()));
    }

    // ------------------------------------------------------------------ rotation

    private ZoneId zone() {
        try {
            return ZoneId.of(cfg().str("timezone", "Asia/Ho_Chi_Minh"));
        } catch (Exception ex) {
            return ZoneId.systemDefault();
        }
    }

    /** Today's items (ids of the pool). */
    public List<String> today() {
        List<String> pool = new ArrayList<>(cfg().keys("items"));
        int size = Math.max(1, cfg().integer("rotation.size", 6));
        if (pool.size() <= size) return pool;
        long day = LocalDate.now(zone()).toEpochDay();
        Random r = new Random(day * 31L + cfg().integer("rotation.seed", 7));
        List<String> out = new ArrayList<>();
        while (out.size() < size && !pool.isEmpty()) out.add(pool.remove(r.nextInt(pool.size())));
        return out;
    }

    public long untilRefresh() {
        ZonedDateTime now = ZonedDateTime.now(zone());
        ZonedDateTime next = now.toLocalDate().plusDays(1).atStartOfDay(zone());
        return next.toInstant().toEpochMilli() - Instant.now().toEpochMilli();
    }

    // ------------------------------------------------------------------ the tab

    public MenuTab tab() {
        return new MenuTab() {
            @Override
            public String id() {
                return "soul-shop";
            }

            @Override
            public ItemStack icon(Player viewer) {
                return Icons.of(plugin.gui(), "soul-shop.tab", Material.NETHER_STAR,
                        "souls", Numbers.grouped(souls(viewer.getUniqueId())));
            }

            @Override
            public String title(Player viewer) {
                return plugin.gui().str("soul-shop.title", "Souls Shop");
            }

            @Override
            public int pages(Player viewer) {
                // all items on one page (28 slots): the page arrows would cover the button at 51
                return 1;
            }

            @Override
            public void render(Player viewer, int page, Pane pane) {
                UUID u = viewer.getUniqueId();
                boolean all = viewAll.contains(u);
                if (all) {
                    int i = 0;
                    for (String id : Paging.page(cfg().keys("items"), 0, 28)) {
                        pane.content(i++, item(id, false), null);
                    }
                } else {
                    List<String> ids = today();
                    // Pika: 13, 14, 15 and 31, 32, 33 (soulshop.yml rotation.slots)
                    List<String> slots = cfg().list("rotation.slots");
                    for (int i = 0; i < ids.size() && i < slots.size(); i++) {
                        String id = ids.get(i);
                        int slot;
                        try {
                            slot = Integer.parseInt(slots.get(i).trim());
                        } catch (NumberFormatException ex) {
                            continue;
                        }
                        pane.slot(slot, item(id, true), click -> {
                            if (click == ClickType.LEFT) buy(viewer, id, pane);
                        });
                    }
                }
                pane.slot(cfg().integer("menu.info-slot", 48), Icons.of(plugin.gui(), "soul-shop.info", Material.BOOK,
                        "souls", Numbers.grouped(souls(u)), "refresh", WeekClock.duration(untilRefresh()),
                        "size", cfg().integer("rotation.size", 6)), null);
                pane.slot(cfg().integer("menu.view-all-slot", 51), Icons.of(plugin.gui(),
                        all ? "soul-shop.back" : "soul-shop.view-all", Material.BEACON,
                        "count", cfg().keys("items").size()), click -> {
                    if (!viewAll.remove(u)) viewAll.add(u);
                    pane.redraw();
                });
            }
        };
    }

    private ItemStack item(String id, boolean buyable) {
        Cfg e = cfg().section("items." + id);
        ItemStack base = ItemSpec.make(e == null ? null : e.section("item"));
        if (base == null) base = new ItemStack(ItemSpec.material(e == null ? null : e.str("material", "PAPER"), Material.PAPER));
        List<String> lore = new ArrayList<>(e == null ? List.of() : e.list("description"));
        lore.addAll(Text.fill(plugin.gui().list(buyable ? "soul-shop.item-lore" : "soul-shop.item-lore-preview"),
                "price", Numbers.grouped(e == null ? 0 : e.longValue("price", 0))));
        return Icons.withLore(base, e == null ? id : e.str("name", null), lore);
    }

    private void buy(Player p, String id, MenuTab.Pane pane) {
        Cfg e = cfg().section("items." + id);
        if (e == null || !today().contains(id)) return;
        long price = Math.max(0, e.longValue("price", 0));
        UUID u = p.getUniqueId();
        if (souls(u) < price) {
            plugin.messages().send(p, "souls-not-enough", "price", Numbers.grouped(price),
                    "souls", Numbers.grouped(souls(u)));
            plugin.sounds().error(p);
            return;
        }
        ItemStack give = ItemSpec.make(e.section("item"));
        if (give != null && p.getInventory().firstEmpty() < 0) {
            plugin.messages().send(p, "inventory-full");
            plugin.sounds().error(p);
            return;
        }
        add(u, -price);
        if (give != null) p.getInventory().addItem(give);
        for (String c : e.list("commands")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Text.fill(c, "player", p.getName()));
        }
        plugin.messages().send(p, "souls-bought", "item", e.str("name", id), "price", Numbers.grouped(price));
        plugin.sounds().success(p);
        pane.redraw();
    }
}
