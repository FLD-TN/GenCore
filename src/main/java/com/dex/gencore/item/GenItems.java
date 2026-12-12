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

    public enum Kind { GENERATOR, DROP, PICKAXE, CORE, BEACON_PERSONAL, /** removed 18/11 (clan home in GenClans) */ BEACON_CLAN, PROTECTION, MENU, TURRET, BOMB,
        TOTEM, TACTICAL, OFFLINE_TOKEN, SELL_WAND, OFFLINE_UPGRADE, ENCHANT_BOOK }

    private final NamespacedKey kindKey;
    private final NamespacedKey idKey;
    private final NamespacedKey durabilityKey;
    private final NamespacedKey totemMinutesKey;
    private volatile Cfg cfg;
    private volatile Types types;
    private volatile Settings settings;
    private volatile com.dex.gencore.config.Extras extras;

    public GenItems(Plugin plugin) {
        this.kindKey = new NamespacedKey(plugin, "kind");
        this.idKey = new NamespacedKey(plugin, "id");
        this.durabilityKey = new NamespacedKey(plugin, "durability");
        this.totemMinutesKey = new NamespacedKey(plugin, "totem-minutes");
    }

    public void configure(Cfg itemsYml, Types types, Settings settings, com.dex.gencore.config.Extras extras) {
        this.cfg = itemsYml;
        this.types = types;
        this.settings = settings;
        this.extras = extras;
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
    /**
     * The generator pickaxe a tool counts as: a shop pickaxe by its id, else (owner 30/11/2026) any other pickaxe -
     * kits, vouchers, crates, vanilla - by its material in pickaxes.yml (stone pickaxe = stone). Another GenCore item
     * (a generator, a bomb...) is never a pickaxe. {@code null} = breaks no generator.
     */
    public Types.Pickaxe generatorPickaxe(ItemStack tool) {
        if (tool == null || tool.getType().isAir()) return null;
        Kind k = kind(tool);
        if (k == Kind.PICKAXE) {
            Types.Pickaxe p = types.pickaxe(id(tool));
            if (p != null) return p;
        } else if (k != null) {
            return null;
        }
        for (Types.Pickaxe p : types.pickaxes()) if (p.material() == tool.getType()) return p;
        return null;
    }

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
        // blank name / no lore = the vanilla look (Pika: bought pickaxes look like vanilla ones)
        if (name != null && !name.isBlank()) meta.displayName(Text.color(name));
        if (!lore.isEmpty()) meta.lore(Text.color(lore));
        if (kind != Kind.PICKAXE) meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(kindKey, PersistentDataType.STRING, kind.name());
        if (id != null) pdc.set(idKey, PersistentDataType.STRING, id);
        item.setItemMeta(meta);
        return item;
    }

    private List<String> lore(String path, Object... ph) {
        return Text.fill(cfg.list(path), ph);
    }

    /** A lore of items.yml with its block lines ({@code {stats}}, {@code {access}}, {@code {info}}) put in. */
    private List<String> lore(String path, java.util.Map<String, List<String>> blocks, Object... ph) {
        List<String> out = new ArrayList<>();
        for (String line : cfg.list(path)) {
            List<String> block = blocks.get(line.trim());
            if (block != null) out.addAll(block);
            else out.add(Text.fill(line, ph));
        }
        // an empty block ({access} of a plain block) must not leave two blank lines in a row
        for (int i = out.size() - 1; i > 0; i--) {
            if (out.get(i).isBlank() && out.get(i - 1).isBlank()) out.remove(i);
        }
        return out;
    }

    /** Colour of the bullets of an item: the {@code &#RRGGBB} its name starts with, else grey. */
    public static String accent(String name) {
        return name != null && name.matches("(?i)^&#[0-9a-f]{6}.*") ? name.substring(0, 8) : "&7";
    }

    // ------------------------------------------------------------------ stat lines (shared with the shop)

    /** The stat lines of a generator (GenShop shows the same lines, with full durability). */
    public List<String> generatorStats(Types.Generator g, int durability) {
        return Text.fill(cfg.list("generator.stats"), "color", accent(g.name()), "income", Numbers.money(g.income()),
                "durability", durability, "max_durability", g.durability(), "drop_value", Numbers.money(dropValue(g)));
    }

    /** The stat lines of a protection block (none for buttons / pressure plates). */
    public List<String> protectionStats(Types.Protection p) {
        return protectionStats(p, p.hits());
    }

    /** The stat lines with {@code left} hits of a worn block ("30/50" instead of "50/50"). */
    public List<String> protectionStats(Types.Protection p, int left) {
        List<String> raw = cfg.list(p.showHits() ? "protection.stats" : "protection.stats-no-durability");
        if (left < p.hits()) {
            List<String> worn = new ArrayList<>();
            for (String l : raw) worn.add(l.replace("%hits%/%hits%", left + "/%hits%"));
            raw = worn;
        }
        return Text.fill(raw, "hits", p.hits());
    }

    /** "Only you and your team can open it" of a door / gate / trapdoor / button / pressure plate. */
    public List<String> protectionAccess(Types.Protection p) {
        return p.accessible() ? cfg.list("protection.access") : List.of();
    }

    /** The stat lines of a turret; {@code health} below the max shows as 300/500. */
    public List<String> turretStats(com.dex.gencore.config.Extras.Turret t, int health) {
        String hp = health >= t.health() ? Numbers.grouped(t.health())
                : Numbers.grouped(health) + "/" + Numbers.grouped(t.health());
        return Text.fill(cfg.list("turret.stats"), "color", accent(t.name()), "health", hp,
                "max_health", Numbers.grouped(t.health()), "delay", Numbers.format(t.delayTicks() / 20.0),
                "damage", Numbers.format(t.damage()), "targets", t.targets(),
                "enemies", cfg.str(t.targets() == 1 ? "turret.enemy" : "turret.enemies", "kẻ địch"),
                "range", Numbers.format(t.range()));
    }

    /** The description lines of the cube core (shop and item). */
    public List<String> coreInfo() {
        return cfg.list("core.info");
    }

    /** The description lines of the personal respawn beacon (shop and item). */
    public List<String> personalBeaconInfo() {
        return cfg.list("beacon-personal.info");
    }

    public ItemStack generator(Types.Generator g, int durability) {
        return generator(g, durability, false);
    }

    /** {@code offline}: the generator carries its Offline Generator Upgrade (picked up / stolen / placed again). */
    public ItemStack generator(Types.Generator g, int durability, boolean offline) {
        int d = Math.max(1, Math.min(durability, g.durability()));
        String color = accent(g.name());
        // {week}: only generators unlocked from week 2 on
        List<String> week = g.unlockWeek() > 1
                ? List.of(Text.fill(cfg.str("generator.week-line", "%color%&l◦%color% &fMở từ: &#FF6EC7Tuần %week%"),
                        "color", color, "week", g.unlockWeek()))
                : List.of();
        List<String> lore = new ArrayList<>(lore("generator.lore",
                java.util.Map.of("{stats}", generatorStats(g, d), "{week}", week),
                "income", Numbers.money(g.income()), "color", color, "price", Numbers.money(g.price()),
                "durability", d, "max_durability", g.durability(), "week", g.unlockWeek(),
                "drop_value", Numbers.money(dropValue(g))));
        if (offline) lore.addAll(lore("generator.offline-lore"));
        ItemStack item = build(g.block(), 1, Kind.GENERATOR, g.id(),
                Text.fill(cfg.str("generator.name", "%name%"), "name", g.name()), lore);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(durabilityKey, PersistentDataType.INTEGER, d);
        if (offline) meta.getPersistentDataContainer().set(OFFLINE_KEY, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private static final org.bukkit.NamespacedKey OFFLINE_KEY = new org.bukkit.NamespacedKey("gencore", "offline-gen");

    /** A generator item carrying the Offline Generator Upgrade. */
    public boolean offlineGenerator(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(OFFLINE_KEY, PersistentDataType.BYTE);
    }

    /** Pika "Offline Generator Upgrade": right click a generator of your team to give it offline generation. */
    public ItemStack offlineUpgrade(int amount) {
        Material m = Material.matchMaterial(cfg.str("offline-upgrade.material", "CLOCK"));
        ItemStack item = build(m == null ? Material.CLOCK : m, amount, Kind.OFFLINE_UPGRADE, "offline-upgrade",
                cfg.str("offline-upgrade.name", "&#55FFFF&lOffline Generator &fUpgrade"), lore("offline-upgrade.lore"));
        ItemMeta meta = item.getItemMeta();
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
        return item;
    }

    /** Money one drop of this generator is worth. */
    public double dropValue(Types.Generator g) {
        return g.income() * settings.dropInterval() / Math.max(1, settings.dropAmount());
    }

    public ItemStack drop(Types.Generator g, int amount) {
        return build(g.drop(), amount, Kind.DROP, g.id(),
                Text.fill(cfg.str("drop.name", "%name%"), "name", g.dropName()),
                lore("drop.lore", "value", Numbers.money(dropValue(g)), "color", accent(g.dropName())));
    }

    /**
     * Enchant +1 Level book (Pika, owner 26/11/2026): +1 level of this one enchantment on an item of the player's
     * choice, up to the enchanter's highest. id = the enchantment key (vanilla key or "strength").
     */
    public ItemStack enchantBook(String key, int amount) {
        var rules = com.dex.gencore.api.GenMenuApi.enchantRules();
        String name = rules == null ? key : rules.displayName(key);
        int max = rules == null ? 0 : rules.highestLevel(key);
        ItemStack item = build(Material.ENCHANTED_BOOK, amount, Kind.ENCHANT_BOOK, key,
                Text.fill(cfg.str("enchant-book.name", "%name% &#C77DFF+1 Level"), "name", name),
                lore("enchant-book.lore", "name", name, "max", roman(max)));
        return item;
    }

    /** I, II ... X (enchantment levels). */
    public static String roman(int n) {
        String[] r = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return n >= 0 && n < r.length ? r[n] : String.valueOf(n);
    }

    /** A special drop (Treasure Gem): sold with a right click for its value, like generator drops. */
    public ItemStack specialDrop(Types.SpecialDrop d, int amount) {
        return build(d.material(), amount, Kind.DROP, d.id(),
                Text.fill(cfg.str("special-drop.name", "%name%"), "name", d.name()),
                lore("special-drop.lore", "value", Numbers.money(d.value(com.dex.gencore.api.GenMenuApi.week())),
                        "color", accent(d.name())));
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
        return cfg.str("core.name", "&#E02A2ALõi Cube");
    }

    public String personalBeaconName() {
        return cfg.str("beacon-personal.name", "&#6F8BFFĐiểm hồi sinh &f[Cá nhân]");
    }

    public ItemStack core() {
        return build(settings.coreMaterial(), 1, Kind.CORE, null, cfg.str("core.name", "&#E02A2ALõi Cube"),
                lore("core.lore", java.util.Map.of("{info}", coreInfo())));
    }

    public ItemStack personalBeacon() {
        return build(settings.personalBeaconMaterial(), 1, Kind.BEACON_PERSONAL, null,
                cfg.str("beacon-personal.name", "&#6F8BFFĐiểm hồi sinh &f[Cá nhân]"),
                lore("beacon-personal.lore", java.util.Map.of("{info}", personalBeaconInfo())));
    }

    public ItemStack protection(Types.Protection p, int amount) {
        return protection(p, amount, p.hits());
    }

    /**
     * A protection block item; {@code hits} below the max (owner 30/11/2026: a worn block lifted by its owner goes
     * back to the bag) is kept on the item and shown as 30/50, so lifting and placing again never repairs it.
     */
    public ItemStack protection(Types.Protection p, int amount, int hits) {
        int left = Math.max(1, Math.min(hits, p.hits()));
        ItemStack item = build(p.material(), amount, Kind.PROTECTION, p.id(),
                Text.fill(cfg.str("protection.name", "%name%"), "name", p.name()),
                lore("protection.lore", java.util.Map.of("{stats}", protectionStats(p, left), "{access}", protectionAccess(p)),
                        "hits", p.hits()));
        if (left < p.hits()) {
            ItemMeta meta = item.getItemMeta();
            meta.getPersistentDataContainer().set(durabilityKey, PersistentDataType.INTEGER, left);
            item.setItemMeta(meta);
        }
        return item;
    }

    /** Hits left of a protection block item: what a worn one carries, else the full hits of its type. */
    public int protectionHits(ItemStack item, Types.Protection p) {
        if (item == null || !item.hasItemMeta()) return p.hits();
        Integer v = item.getItemMeta().getPersistentDataContainer().get(durabilityKey, PersistentDataType.INTEGER);
        return v == null ? p.hits() : Math.max(1, Math.min(v, p.hits()));
    }

    public ItemStack menuItem() {
        Material m = Material.matchMaterial(cfg.str("menu.material", "COMPASS"));
        return build(m == null ? Material.COMPASS : m, 1, Kind.MENU, null,
                cfg.str("menu.name", "&#FFD166Menu GenPvP"), lore("menu.lore"));
    }

    public ItemStack turret(com.dex.gencore.config.Extras.Turret t) {
        return turret(t, t.health());
    }

    /** A turret item that remembers its health (picked up after damage). */
    public ItemStack turret(com.dex.gencore.config.Extras.Turret t, int health) {
        int hp = Math.max(1, Math.min(health, t.health()));
        ItemStack head = com.dex.gencore.util.Heads.head(t.headTexture(), t.material());
        ItemStack item = build(head.getType(), 1, Kind.TURRET, t.id(),
                Text.fill(cfg.str("turret.name", "%name%"), "name", t.name()),
                lore("turret.lore", java.util.Map.of("{stats}", turretStats(t, hp)),
                        "health", Numbers.grouped(hp), "max_health", Numbers.grouped(t.health()),
                        "delay", Numbers.format(t.delayTicks() / 20.0), "targets", t.targets(),
                        "range", Numbers.format(t.range()), "damage", Numbers.format(t.damage())));
        com.dex.gencore.util.Heads.copyTexture(head, item);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(durabilityKey, PersistentDataType.INTEGER, hp);
        item.setItemMeta(meta);
        return item;
    }

    /** Health stored on a turret item ({@code fallback} when missing). */
    public int turretHealth(ItemStack item, int fallback) {
        if (item == null || !item.hasItemMeta()) return fallback;
        Integer v = item.getItemMeta().getPersistentDataContainer().get(durabilityKey, PersistentDataType.INTEGER);
        return v == null ? fallback : v;
    }

    public ItemStack bomb(com.dex.gencore.config.Extras.Bomb b, int amount) {
        List<String> lore = new ArrayList<>(Text.fill(cfg.list("bomb.lore-top"), "damage", b.damage(),
                "radius", Numbers.format(b.radius()), "cooldown", b.cooldownSeconds()));
        lore.addAll(b.lore());
        ItemStack item = build(b.material(), amount, Kind.BOMB, b.id(), b.name(), lore);
        // model.item-model of bombs.yml: a resource pack model instead of the vanilla item
        org.bukkit.NamespacedKey model = b.itemModel().isEmpty() ? null
                : org.bukkit.NamespacedKey.fromString(b.itemModel().toLowerCase(java.util.Locale.ROOT));
        if (model != null) {
            ItemMeta meta = item.getItemMeta();
            meta.setItemModel(model);
            item.setItemMeta(meta);
        }
        // Pika: the Instant Block Breaker is a consumable (enchant glint)
        if (b.kind() == com.dex.gencore.config.Extras.BombKind.INSTANT_BREAKER) glint(item);
        return item;
    }

    /** Pika: every consumable item has the enchant glint. */
    private static void glint(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
    }

    public ItemStack totem(com.dex.gencore.config.Extras.Totem t, int amount) {
        return totem(t, amount, 0);
    }

    /**
     * A Buff lasting {@code minutes} instead of its totems.yml duration-minutes (owner 30/11/2026: Buff 10 minutes,
     * the crate ones 30 minutes); 0 = the default. The minutes are kept on the item, %minutes% in the lore.
     */
    public ItemStack totem(com.dex.gencore.config.Extras.Totem t, int amount, int minutes) {
        int shown = minutes > 0 ? minutes : Math.max(1, Math.round(t.durationSeconds() / 60f));
        List<String> lore = new ArrayList<>(Text.fill(t.lore(), "minutes", shown));
        lore.addAll(Text.fill(cfg.list("totem.lore-bottom"), "cooldown", t.cooldownSeconds()));
        // Pika: a player head (texture in totems.yml), else the material
        ItemStack head = com.dex.gencore.util.Heads.head(t.texture(), t.material());
        ItemStack item = build(head.getType(), amount, Kind.TOTEM, t.id(), t.name(), lore);
        com.dex.gencore.util.Heads.copyTexture(head, item);
        if (minutes > 0) {
            ItemMeta meta = item.getItemMeta();
            meta.getPersistentDataContainer().set(totemMinutesKey, PersistentDataType.INTEGER, minutes);
            item.setItemMeta(meta);
        }
        return item;
    }

    /** Seconds a Buff item lasts once placed: its own minutes, else the totems.yml duration. */
    public int totemSeconds(ItemStack item, com.dex.gencore.config.Extras.Totem t) {
        if (item != null && item.hasItemMeta()) {
            Integer m = item.getItemMeta().getPersistentDataContainer().get(totemMinutesKey, PersistentDataType.INTEGER);
            if (m != null && m > 0) return m * 60;
        }
        return t.durationSeconds();
    }

    public ItemStack tactical(com.dex.gencore.config.Extras.Tactical t, int amount) {
        // full-lore (Pika lore): the item lore already says how long / cooldown / how to use
        List<String> lore = new ArrayList<>(Text.fill(t.lore(), "seconds", t.seconds(), "cooldown", t.cooldownSeconds(),
                "size", t.size()));
        if (!t.fullLore()) {
            lore.addAll(Text.fill(cfg.list("tactical.lore-bottom"), "seconds", t.seconds(), "cooldown",
                    t.cooldownSeconds()));
        }
        ItemStack item = build(t.material(), amount, Kind.TACTICAL, t.id(), t.name(), lore);
        glint(item);
        return item;
    }

    /** Raises the player's free share of offline income ({@code offline.token-step} in config.yml). */
    public ItemStack offlineToken(int amount) {
        Material m = Material.matchMaterial(cfg.str("offline-token.material", "CLOCK"));
        ItemStack item = build(m == null ? Material.CLOCK : m, amount, Kind.OFFLINE_TOKEN, "offline",
                cfg.str("offline-token.name", "&#FFD166Nâng cấp offline"), lore("offline-token.lore"));
        glint(item);
        return item;
    }


    public com.dex.gencore.config.Extras extras() {
        return extras;
    }

    /** Hotbar slot of the menu item (0-8), from items.yml. */
    public int menuSlot() {
        return Math.max(0, Math.min(8, cfg.integer("menu.slot", 8)));
    }

    public Types types() {
        return types;
    }
}
