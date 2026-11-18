package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.util.Text;
import com.dex.gencore.util.Tiers;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Pika look of enchanted gear: bought items are plain vanilla; once enchanted in the menu the item gets its tier
 * coloured name and an "Enchants" lore ({@code gui.yml enchanted-item}). Generator pickaxes also show their
 * durability, kept up to date while they are used.
 */
public final class ItemStyle implements Listener {

    private final GenCorePlugin plugin;
    private final NamespacedKey styledKey;
    /** player -> last durability redraw (at most once a second, not on every block mined). */
    private final java.util.Map<java.util.UUID, Long> lastDraw = new java.util.HashMap<>();

    public ItemStyle(GenCorePlugin plugin) {
        this.plugin = plugin;
        this.styledKey = new NamespacedKey(plugin, "styled");
    }

    private Cfg gui() {
        return plugin.gui();
    }

    public void restyle(ItemStack item) {
        restyle(item, -1);
    }

    /** {@code damage} = the damage to show ({@code -1} = the item's own). */
    public void restyle(ItemStack item, int damage) {
        if (item == null || item.getType().isAir()) return;
        // GenItems draws gear when it is installed (one look for every source of gear)
        var styler = com.dex.gencore.api.GenMenuApi.gearStyler();
        if (styler != null) {
            styler.restyle(item);
            return;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        Map<Enchantment, Integer> enchants = meta.getEnchants();
        int strength = com.dex.gencore.item.CustomEnchants.strength(item);
        if (enchants.isEmpty() && strength <= 0) {
            // every enchantment removed: back to the plain look
            if (meta.getPersistentDataContainer().has(styledKey)) {
                meta.displayName(null);
                meta.lore(null);
                meta.getPersistentDataContainer().remove(styledKey);
                item.setItemMeta(meta);
            }
            return;
        }
        boolean pickaxe = plugin.items().is(item, GenItems.Kind.PICKAXE);
        String color = Tiers.color(gui(), item.getType());
        meta.displayName(Text.color(Text.fill(gui().str("enchanted-item.name", "%color%%name%"),
                "color", color, "name", Tiers.pretty(item.getType()))));
        List<String> lore = new ArrayList<>(gui().list("enchanted-item.lore-top"));
        for (Map.Entry<Enchantment, Integer> e : enchants.entrySet()) {
            String key = e.getKey().getKey().getKey();
            lore.add(Text.fill(gui().str("enchanted-item.line", "&7| %ecolor%%enchant% %level%"),
                    "ecolor", gui().str("enchant-menu.enchants." + key + ".color", "&b"),
                    "enchant", gui().str("enchant-menu.enchants." + key + ".name", key), "level", e.getValue()));
        }
        if (strength > 0) {
            String key = com.dex.gencore.item.CustomEnchants.STRENGTH;
            lore.add(Text.fill(gui().str("enchanted-item.line", "&7| %ecolor%%enchant% %level%"),
                    "ecolor", gui().str("enchant-menu.enchants." + key + ".color", "&c"),
                    "enchant", gui().str("enchant-menu.enchants." + key + ".name", "Strength"), "level", strength));
        }
        if (pickaxe && meta instanceof Damageable d) {
            int max = d.hasMaxDamage() ? d.getMaxDamage() : item.getType().getMaxDurability();
            int dmg = damage >= 0 ? damage : d.getDamage();
            lore.addAll(Text.fill(gui().list("enchanted-item.lore-pickaxe"), "durability", Math.max(0, max - dmg),
                    "max", max));
        } else {
            lore.addAll(gui().list("enchanted-item.lore-bottom"));
        }
        meta.lore(Text.color(lore));
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES);
        meta.getPersistentDataContainer().set(styledKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
    }

    /** The durability line of a styled pickaxe follows its use. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(PlayerItemDamageEvent event) {
        if (com.dex.gencore.api.GenMenuApi.gearStyler() != null) return; // GenItems keeps the durability line
        ItemStack item = event.getItem();
        if (!item.hasItemMeta() || !item.getItemMeta().getPersistentDataContainer().has(styledKey)) return;
        if (!plugin.items().is(item, GenItems.Kind.PICKAXE)) return;
        long now = System.currentTimeMillis();
        Long last = lastDraw.get(event.getPlayer().getUniqueId());
        if (last != null && now - last < 1000) return;
        lastDraw.put(event.getPlayer().getUniqueId(), now);
        if (item.getItemMeta() instanceof Damageable d) restyle(item, d.getDamage() + event.getDamage());
    }

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        lastDraw.remove(event.getPlayer().getUniqueId());
    }
}
