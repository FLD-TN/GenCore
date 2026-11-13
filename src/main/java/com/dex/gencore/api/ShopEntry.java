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
 * @param price  Xu actually paid (after the shop discount); {@code <= 0} = not for sale
 * @param owned  whether the player already has it (then it cannot be bought again)
 * @param give   unlocks it for the player after payment
 */
public record ShopEntry(String id, String name, Material icon, List<String> lore, long price,
                        Predicate<org.bukkit.entity.Player> owned, Consumer<org.bukkit.entity.Player> give) {
}
