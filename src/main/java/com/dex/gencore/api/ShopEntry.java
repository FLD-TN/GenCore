package com.dex.gencore.api;

import org.bukkit.Material;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Something sold in the Goldshop &gt; Cosmetics tab by another plugin (tags, colours, glow...).
 *
 * @param id     unique in its category
 * @param name   item name ({@code &} codes)
 * @param icon   item material
 * @param lore   description lines (preview, rarity...); GenCore adds the price and click lines
 * @param price  Xu paid; {@code <= 0} = shown as "not for sale", cannot be bought
 * @param owned  whether the player already has it (then it cannot be bought again)
 * @param give   unlocks it for the player after payment
 * @param item   ready item used instead of {@code icon} (a dyed leather chestplate...), {@code null} = icon
 */
public record ShopEntry(String id, String name, Material icon, List<String> lore, long price,
                        Predicate<org.bukkit.entity.Player> owned, Consumer<org.bukkit.entity.Player> give,
                        org.bukkit.inventory.ItemStack item) {

    public ShopEntry(String id, String name, Material icon, List<String> lore, long price,
                     Predicate<org.bukkit.entity.Player> owned, Consumer<org.bukkit.entity.Player> give) {
        this(id, name, icon, lore, price, owned, give, null);
    }
}
