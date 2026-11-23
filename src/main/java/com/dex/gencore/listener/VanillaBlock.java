package com.dex.gencore.listener;

import com.dex.gencore.GenCorePlugin;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.enchantment.PrepareItemEnchantEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;

/**
 * Vanilla crafting and enchanting off (owner 23/11/2026, config.yml {@code vanilla}): no crafting table screen, the
 * 2x2 grid of the inventory gives no result, no vanilla enchanting table screen. Enchants come from the enchant
 * menu; a table bound with {@code /ga clickblock} opens that menu before any of this runs.
 * {@code gencore.vanilla.bypass} (not given to ops by default) keeps vanilla.
 */
public final class VanillaBlock implements Listener {

    private static final String BYPASS = "gencore.vanilla.bypass";

    private final GenCorePlugin plugin;

    public VanillaBlock(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private boolean crafting(HumanEntity h) {
        return !plugin.cfg().bool("vanilla.crafting", false) && !h.hasPermission(BYPASS);
    }

    private boolean enchanting(HumanEntity h) {
        return !plugin.cfg().bool("vanilla.enchanting", false) && !h.hasPermission(BYPASS);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        HumanEntity h = event.getPlayer();
        InventoryType type = event.getInventory().getType();
        if (type == InventoryType.WORKBENCH && crafting(h)) {
            event.setCancelled(true);
            if (h instanceof Player p) plugin.messages().send(p, "vanilla-crafting-off");
        } else if (type == InventoryType.ENCHANTING && enchanting(h)) {
            event.setCancelled(true);
            if (h instanceof Player p) plugin.messages().send(p, "vanilla-enchanting-off");
        } else {
            // anvil, smithing table, grindstone (owner 23/11/2026)
            String key = switch (type) {
                case ANVIL -> "anvil";
                case SMITHING -> "smithing";
                case GRINDSTONE -> "grindstone";
                default -> null;
            };
            if (key != null && off(key, h)) {
                event.setCancelled(true);
                if (h instanceof Player p) plugin.messages().send(p, "vanilla-" + key + "-off");
            }
        }
    }

    private boolean off(String key, HumanEntity h) {
        return !plugin.cfg().bool("vanilla." + key, false) && !h.hasPermission(BYPASS);
    }

    /** Safety for a screen another plugin opens: no result. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAnvil(org.bukkit.event.inventory.PrepareAnvilEvent event) {
        if (event.getViewers().isEmpty() || off("anvil", event.getViewers().get(0))) event.setResult(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSmithing(org.bukkit.event.inventory.PrepareSmithingEvent event) {
        if (event.getViewers().isEmpty() || off("smithing", event.getViewers().get(0))) event.setResult(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onGrindstone(org.bukkit.event.inventory.PrepareGrindstoneEvent event) {
        if (event.getViewers().isEmpty() || off("grindstone", event.getViewers().get(0))) event.setResult(null);
    }

    /** The 2x2 grid of the inventory (and any crafting screen another plugin opens): no result. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepare(PrepareItemCraftEvent event) {
        if (event.getViewers().isEmpty() || crafting(event.getViewers().get(0))) event.getInventory().setResult(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (crafting(event.getWhoClicked())) event.setCancelled(true);
    }

    /** The Crafter block crafts on its own (redstone): off as well. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCrafter(org.bukkit.event.block.CrafterCraftEvent event) {
        if (!plugin.cfg().bool("vanilla.crafting", false)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPrepareEnchant(PrepareItemEnchantEvent event) {
        if (enchanting(event.getEnchanter())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEnchant(EnchantItemEvent event) {
        if (enchanting(event.getEnchanter())) event.setCancelled(true);
    }
}
