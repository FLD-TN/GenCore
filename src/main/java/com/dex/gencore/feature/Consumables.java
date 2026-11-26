package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.config.Extras;
import com.dex.gencore.config.Types;
import com.dex.gencore.gui.Gui;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.item.CustomEnchants;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;
import com.dex.gencore.util.Text;
import com.dex.gencore.world.Generators;
import com.dex.gencore.world.Protections;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Pika consumables that change things: Block Strength Bomb (+1 tier to every protection block of the cube),
 * Generator Upgrade Token (+1 tier to a generator), Instant Enchantment Rune (+1 level to one enchantment of an
 * item), Repair All (repairs every item of the inventory).
 */
public final class Consumables {

    private final GenCorePlugin plugin;

    public Consumables(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ Block Strength Bomb

    /**
     * Every solid protection block of the clan in the cube the player stands in goes one tier up (the next solid
     * protection type by tier); its hits grow by the difference (Pika 09/2026: durability rises with the level).
     */
    public boolean blockStrength(Player p) {
        BlockPos at = BlockPos.of(p.getLocation());
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        UUID owner = plugin.cubes().owner(at);
        if (clan == null || !clan.equals(owner)) {
            plugin.messages().send(p, "block-strength-own-cube");
            plugin.sounds().error(p);
            return false;
        }
        List<Types.Protection> solid = new ArrayList<>();
        for (Types.Protection t : plugin.types().protections()) {
            if (!t.accessible() && t.material().isSolid() && t.material().isOccluding()) solid.add(t);
        }
        solid.sort(Comparator.comparingInt(Types.Protection::tier));
        CubePos cube = at.cube();
        int upgraded = 0;
        for (Protections.Block b : List.copyOf(plugin.protections().all())) {
            if (!cube.contains(b.pos()) || !clan.equals(b.clan())) continue;
            Types.Protection from = plugin.types().protection(b.type());
            if (from == null || !solid.contains(from)) continue;
            Types.Protection to = null;
            for (Types.Protection t : solid) {
                if (t.tier() > from.tier()) {
                    to = t;
                    break;
                }
            }
            if (to == null) continue;
            Block block = b.pos().block();
            if (block == null) continue;
            int hits = Math.min(to.hits(), b.hits() + Math.max(0, to.hits() - from.hits()));
            block.setType(to.material(), false);
            plugin.protections().add(b.pos(), to.id(), hits, b.clan());
            upgraded++;
        }
        if (upgraded == 0) {
            plugin.messages().send(p, "block-strength-none");
            plugin.sounds().error(p);
            return false;
        }
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 1f, 1.2f);
        plugin.messages().send(p, "block-strength-used", "count", upgraded);
        return true;
    }

    // ------------------------------------------------------------------ Generator Upgrade Token

    /** Right click a generator of the team: one tier up, free (the week lock of the next tier still applies). */
    public void upgradeGenerator(Player p, Generators.Placed g, ItemStack hand) {
        Types.Generator from = plugin.types().generator(g.type());
        Types.Generator to = from == null ? null : plugin.types().next(from);
        if (to == null) {
            plugin.messages().send(p, "gen-max-tier");
            plugin.sounds().error(p);
            return;
        }
        if (to.unlockWeek() > plugin.week().week()) {
            plugin.messages().send(p, "shop-locked", "week", to.unlockWeek());
            plugin.sounds().error(p);
            return;
        }
        hand.setAmount(hand.getAmount() - 1);
        plugin.gens().change(g, to.id(), Math.max(1, Math.min(g.durability(), to.durability())));
        Block block = g.pos().block();
        if (block != null) block.setType(to.block(), false);
        plugin.messages().send(p, "gen-token-used", "name", to.name());
        plugin.sounds().success(p);
    }

    // ------------------------------------------------------------------ Repair All

    /** Repairs every damaged item (inventory and armor); false when nothing needed it. */
    public boolean repairAll(Player p) {
        int n = 0;
        for (ItemStack it : p.getInventory().getContents()) {
            if (it == null || !(it.getItemMeta() instanceof Damageable d) || d.getDamage() <= 0) continue;
            d.setDamage(0);
            it.setItemMeta(d);
            plugin.itemStyle().restyle(it);
            n++;
        }
        if (n == 0) {
            plugin.messages().send(p, "repair-all-nothing");
            return false;
        }
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 1f, 1f);
        plugin.messages().send(p, "repair-all-used", "count", n);
        return true;
    }

    // ------------------------------------------------------------------ Instant Enchantment Rune

    public void openRune(Player p, Extras.Tactical rune) {
        new RunePick(p, rune).open();
    }

    private Cfg cfg() {
        return plugin.cfg();
    }

    /** Highest level of an enchantment on this item (GenEnchant's rules), 0 when not offered / no GenEnchant. */
    private int max(ItemStack item, String key) {
        var rules = com.dex.gencore.api.GenMenuApi.enchantRules();
        return rules == null ? 0 : rules.maxLevel(item, key);
    }

    private static Enchantment vanilla(String key) {
        try {
            return Registry.ENCHANTMENT.get(NamespacedKey.minecraft(key.toLowerCase(Locale.ROOT)));
        } catch (Throwable t) {
            return null;
        }
    }

    /** Enchantments of the item that can still go one level up. */
    private List<String> upgradable(ItemStack item) {
        List<String> out = new ArrayList<>();
        for (var e : item.getEnchantments().entrySet()) {
            String key = e.getKey().getKey().getKey();
            if (e.getValue() < max(item, key)) out.add(key);
        }
        int s = CustomEnchants.strength(item);
        if (s > 0 && s < max(item, CustomEnchants.STRENGTH)) out.add(CustomEnchants.STRENGTH);
        return out;
    }

    private int level(ItemStack item, String key) {
        if (CustomEnchants.isCustom(key)) return CustomEnchants.level(item, key);
        Enchantment e = vanilla(key);
        return e == null ? 0 : item.getEnchantmentLevel(e);
    }

    /** Coloured name of an enchantment (GenEnchant), the key without it. */
    private String display(String key) {
        var rules = com.dex.gencore.api.GenMenuApi.enchantRules();
        return rules == null ? key : rules.displayName(key);
    }

    /** Step 1: click an enchanted item of the inventory. */
    private final class RunePick extends Gui {
        private final Extras.Tactical rune;

        RunePick(Player viewer, Extras.Tactical rune) {
            super(viewer);
            this.rune = rune;
        }

        @Override
        protected int rows() {
            return com.dex.gencore.gui.Layout.menu(plugin.gui(), "rune.pick").rows(3);
        }

        @Override
        protected String title() {
            return plugin.gui().str("rune.title-pick", "Chọn vật phẩm...");
        }

        @Override
        protected void draw() {
            set(com.dex.gencore.gui.Layout.menu(plugin.gui(), "rune.pick").slot('I'),
                    Icons.of(plugin.gui(), "rune.info", Material.ENCHANTED_BOOK), null);
        }

        @Override
        protected void clickBottom(int slot, ItemStack item, ClickType click) {
            if (item == null || item.getType().isAir()) return;
            if (upgradable(item).isEmpty()) {
                plugin.messages().send(viewer, "rune-nothing");
                plugin.sounds().error(viewer);
                return;
            }
            new RuneChoose(viewer, rune, slot).open();
        }
    }

    /** Step 2: one book per enchantment that can go up; a click spends the rune. */
    private final class RuneChoose extends Gui {
        private final Extras.Tactical rune;
        private final int slot;

        RuneChoose(Player viewer, Extras.Tactical rune, int slot) {
            super(viewer);
            this.rune = rune;
            this.slot = slot;
        }

        @Override
        protected int rows() {
            return com.dex.gencore.gui.Layout.menu(plugin.gui(), "rune.choose").rows(3);
        }

        @Override
        protected String title() {
            return plugin.gui().str("rune.title-choose", "Chọn phù phép...");
        }

        @Override
        protected void draw() {
            ItemStack item = viewer.getInventory().getItem(slot);
            if (item == null) return;
            var l = com.dex.gencore.gui.Layout.menu(plugin.gui(), "rune.choose");
            set(l.slot('I'), item.clone(), null);
            int[] slots = l.all('O');
            int i = 0;
            for (String key : upgradable(item)) {
                if (i >= slots.length) break;
                int now = level(item, key);
                set(slots[i++], Icons.of(plugin.gui(), "rune.entry", Material.ENCHANTED_BOOK, "name", display(key),
                        "color", "", "from", now, "to", now + 1), click -> apply(key));
            }
        }

        private void apply(String key) {
            ItemStack item = viewer.getInventory().getItem(slot);
            if (item == null || !upgradable(item).contains(key)) return;
            if (!takeRune()) {
                viewer.closeInventory();
                return;
            }
            int to = level(item, key) + 1;
            if (CustomEnchants.isCustom(key)) {
                CustomEnchants.set(item, key, to);
            } else {
                Enchantment e = vanilla(key);
                if (e == null) return;
                item.removeEnchantment(e);
                item.addUnsafeEnchantment(e, to);
            }
            plugin.itemStyle().restyle(item);
            viewer.closeInventory();
            plugin.messages().send(viewer, "rune-used", "enchant", display(key), "level", to);
            plugin.sounds().success(viewer);
        }

        /** One rune out of the inventory (the one used may have been moved). */
        private boolean takeRune() {
            for (ItemStack it : viewer.getInventory().getContents()) {
                if (plugin.items().is(it, GenItems.Kind.TACTICAL) && rune.id().equals(plugin.items().id(it))) {
                    it.setAmount(it.getAmount() - 1);
                    return true;
                }
            }
            return false;
        }
    }

    // ------------------------------------------------------------------ Enchant +1 Level books

    public void openBook(Player p, String key) {
        if (key == null || com.dex.gencore.api.GenMenuApi.enchantRules() == null) return;
        new BookPick(p, key).open();
    }

    /** Click an item of the inventory: +1 level of the book's enchantment (0 -> I too), the book is spent. */
    private final class BookPick extends Gui {
        private final String key;

        BookPick(Player viewer, String key) {
            super(viewer);
            this.key = key;
        }

        @Override
        protected int rows() {
            return com.dex.gencore.gui.Layout.menu(plugin.gui(), "enchant-book.pick").rows(3);
        }

        @Override
        protected String title() {
            return plugin.gui().str("enchant-book.title", "Chọn vật phẩm...");
        }

        @Override
        protected void draw() {
            set(com.dex.gencore.gui.Layout.menu(plugin.gui(), "enchant-book.pick").slot('I'),
                    Icons.of(plugin.gui(), "enchant-book.info", Material.ENCHANTED_BOOK, "name", display(key)), null);
        }

        @Override
        protected void clickBottom(int slot, ItemStack item, ClickType click) {
            if (item == null || item.getType().isAir() || plugin.items().kind(item) != null) return;
            int max = max(item, key);
            if (max <= 0) {
                plugin.messages().send(viewer, "book-wrong-item", "enchant", display(key));
                plugin.sounds().error(viewer);
                return;
            }
            int now = level(item, key);
            if (now >= max) {
                plugin.messages().send(viewer, "book-max", "enchant", display(key), "level", GenItems.roman(max));
                plugin.sounds().error(viewer);
                return;
            }
            if (!takeBook()) {
                viewer.closeInventory();
                return;
            }
            int to = now + 1;
            if (CustomEnchants.isCustom(key)) {
                CustomEnchants.set(item, key, to);
            } else {
                Enchantment e = vanilla(key);
                if (e == null) return;
                item.removeEnchantment(e);
                item.addUnsafeEnchantment(e, to);
            }
            plugin.itemStyle().restyle(item);
            viewer.closeInventory();
            plugin.messages().send(viewer, "book-used", "enchant", display(key), "level", GenItems.roman(to));
            plugin.sounds().success(viewer);
        }

        /** One book of this enchantment out of the inventory (the one used may have been moved). */
        private boolean takeBook() {
            for (ItemStack it : viewer.getInventory().getContents()) {
                if (plugin.items().is(it, GenItems.Kind.ENCHANT_BOOK) && key.equals(plugin.items().id(it))) {
                    it.setAmount(it.getAmount() - 1);
                    return true;
                }
            }
            return false;
        }
    }

    @SuppressWarnings("unused")
    private static String plain(String s) {
        return Text.plain(s);
    }
}
