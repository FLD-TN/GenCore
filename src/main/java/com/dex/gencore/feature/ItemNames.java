package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Item names of at most {@code items.max-name-length} visible characters (Pika: swords with huge names lagged other
 * players). Renaming in an anvil to a longer name gives no result.
 */
public final class ItemNames implements Listener {

    private final GenCorePlugin plugin;

    public ItemNames(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private int max() {
        return Math.max(1, plugin.cfg().integer("items.max-name-length", 32));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAnvil(PrepareAnvilEvent event) {
        ItemStack result = event.getResult();
        if (result == null || !result.hasItemMeta() || !result.getItemMeta().hasDisplayName()) return;
        String plain = PlainTextComponentSerializer.plainText().serialize(result.getItemMeta().displayName());
        if (plain.length() > max()) event.setResult(null);
    }
}
