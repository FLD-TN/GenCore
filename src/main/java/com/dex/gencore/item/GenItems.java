package com.dex.gencore.item;

import com.dex.gencore.config.Cfg;
import com.dex.gencore.config.Settings;
import com.dex.gencore.config.Types;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;

/**
 * The plugin's items, tagged in their data container ({@code gencore:kind}, {@code gencore:id},
 * {@code gencore:durability}). Names and lore come from {@code items.yml}.
 */
public final class GenItems {

    public enum Kind { GENERATOR, DROP, PICKAXE, CORE, BEACON_PERSONAL, BEACON_CLAN, PROTECTION, MENU }

    private final NamespacedKey kindKey;
    private final NamespacedKey idKey;
    private final NamespacedKey durabilityKey;
    private volatile Cfg cfg;
    private volatile Types types;
    private volatile Settings settings;

    public GenItems(Plugin plugin) {
        this.kindKey = new NamespacedKey(plugin, "kind");
        this.idKey = new NamespacedKey(plugin, "id");
        this.durabilityKey = new NamespacedKey(plugin, "durability");
    }

    public void configure(Cfg itemsYml, Types types, Settings settings) {
        this.cfg = itemsYml;
        this.types = types;
        this.settings = settings;
    }

    // ------------------------------------------------------------------ reading

    public Kind kind(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        String k = item.getItemMeta().getPersistentDataContainer().get(kindKey, PersistentDataType.STRING);
        if (k == null) return null;
        try {
            return Kind.valueOf(k);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public boolean is(ItemStack item, Kind kind) {
        return kind(item) == kind;
    }

    public String id(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
    }

    /** Durability stored on a generator item (its full durability when missing). */
    public int durability(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return 0;
        Integer d = item.getItemMeta().getPersistentDataContainer().get(durabilityKey, PersistentDataType.INTEGER);
        if (d != null) return d;
        Types.Generator g = types.generator(id(item));
        return g == null ? 0 : g.durability();
    }

    // ------------------------------------------------------------------ building

    private ItemStack build(Material material, int amount, Kind kind, String id, String name, List<String> lore) {
        ItemStack item = new ItemStack(material, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Text.color(name));
        meta.lore(Text.color(lore));
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(kindKey, PersistentDataType.STRING, kind.name());
        if (id != null) pdc.set(idKey, PersistentDataType.STRING, id);
        item.setItemMeta(meta);
        return item;
    }

    private List<String> lore(String path, Object... ph) {
        return Text.fill(cfg.list(path), ph);
    }

    public ItemStack generator(Types.Generator g, int durability) {
        int d = Math.max(1, Math.min(durability, g.durability()));
        List<String> lore = new ArrayList<>(lore("generator.lore", "income", Numbers.money(g.income()),
                "durability", d, "max_durability", g.durability(), "week", g.unlockWeek(),
                "drop_value", Numbers.money(dropValue(g))));
        ItemStack item = build(g.block(), 1, Kind.GENERATOR, g.id(),
                Text.fill(cfg.str("generator.name", "%name%"), "name", g.name()), lore);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(durabilityKey, PersistentDataType.INTEGER, d);
        item.setItemMeta(meta);
        return item;
    }

    /** Money one drop of this generator is worth. */
    public double dropValue(Types.Generator g) {
        return g.income() * settings.dropInterval() / Math.max(1, settings.dropAmount());
    }

    public ItemStack drop(Types.Generator g, int amount) {
        return build(g.drop(), amount, Kind.DROP, g.id(),
                Text.fill(cfg.str("drop.name", "%name% &7(đồ máy)"), "name", g.name()),
                lore("drop.lore", "value", Numbers.money(dropValue(g))));
    }

    public ItemStack pickaxe(Types.Pickaxe p) {
        ItemStack item = build(p.material(), 1, Kind.PICKAXE, p.id(),
                Text.fill(cfg.str("pickaxe.name", "%name%"), "name", p.name()),
                lore(p.maxTier() == Integer.MAX_VALUE ? "pickaxe.lore-all" : "pickaxe.lore",
                        "durability", p.durability(), "max", p.maxLabel()));
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof Damageable dmg) dmg.setMaxDamage(p.durability());
        item.setItemMeta(meta);
        return item;
    }

    public String coreName() {
        return cfg.str("core.name", "&#7FDBFFLõi Cube");
    }

    public String personalBeaconName() {
        return cfg.str("beacon-personal.name", "&#C3A6FFRespawn Beacon cá nhân");
    }

    public String clanBeaconName() {
        return cfg.str("beacon-clan.name", "&#7CFC9ARespawn Beacon clan");
    }

    public ItemStack core() {
        return build(settings.coreMaterial(), 1, Kind.CORE, null, cfg.str("core.name", "&#7FDBFFLõi Cube"),
                lore("core.lore"));
    }

    public ItemStack personalBeacon() {
        return build(settings.personalBeaconMaterial(), 1, Kind.BEACON_PERSONAL, null,
                cfg.str("beacon-personal.name", "&#C3A6FFRespawn Beacon cá nhân"), lore("beacon-personal.lore"));
    }

    public ItemStack clanBeacon() {
        return build(settings.clanBeaconMaterial(), 1, Kind.BEACON_CLAN, null,
                cfg.str("beacon-clan.name", "&#7CFC9ARespawn Beacon clan"), lore("beacon-clan.lore"));
    }

    public ItemStack protection(Types.Protection p, int amount) {
        return build(p.material(), amount, Kind.PROTECTION, p.id(),
                Text.fill(cfg.str("protection.name", "%name%"), "name", p.name()),
                lore("protection.lore", "hits", Numbers.grouped(p.hits())));
    }

    public ItemStack menuItem() {
        Material m = Material.matchMaterial(cfg.str("menu.material", "COMPASS"));
        return build(m == null ? Material.COMPASS : m, 1, Kind.MENU, null,
                cfg.str("menu.name", "&#FFD166Menu GenPvP"), lore("menu.lore"));
    }

    /** Hotbar slot of the menu item (0-8), from items.yml. */
    public int menuSlot() {
        return Math.max(0, Math.min(8, cfg.integer("menu.slot", 8)));
    }

    public Types types() {
        return types;
    }
}
