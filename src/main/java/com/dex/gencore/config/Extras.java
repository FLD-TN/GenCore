package com.dex.gencore.config;

import org.bukkit.Material;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/** {@code turrets.yml}, {@code bombs.yml}, {@code totems.yml}, {@code tactical.yml} (0.2.0). */
public final class Extras {

    /**
     * A turret: shoots arrows (fire for {@code flame}) at the nearest {@code targets} enemies in {@code range} every
     * {@code delayTicks}. Shown as a {@code fence} with a player head on top ({@code headTexture} = base64 skin
     * value; empty = {@code material} is shown instead). Players walk through it.
     */
    public record Turret(String id, int tier, String name, Material material, double price, int health, int delayTicks,
                         int targets, double range, double damage, boolean flame, Material fence, String headTexture,
                         float headScale, double arrowSpeed, double upgradeCost, int unlockWeek, boolean forSale,
                         Model model) {
    }

    /**
     * Look of a placed turret ({@code model:} in turrets.yml). {@code style}: BLOCKS = turret built from block
     * displays (base, pillar, turning head with {@code barrels}), CLASSIC = old fence + player head, ITEM = one item
     * display with {@code itemModel} from a resource pack. {@code parts}: role -> block data string
     * (base, step, pillar, collar, body, cap, back, barrel, muzzle, light); missing roles use the defaults of the tier.
     */
    public record Model(String style, Map<String, String> parts, int barrels, String itemModel, float scale) {
    }

    public enum BombKind { TNT, NUKE, C4, RPG, GRENADE, INSTANT_BREAKER, MORTAR, DRILL, LANDMINE }

    /**
     * A raid tool. {@code damage}: hits off protection blocks (TNT, NUKE, C4, DRILL), turret health (RPG)
     * or player hearts x2 (GRENADE, LANDMINE). {@code radius}: blocks around the centre. {@code steps}: drill depth.
     */
    public record Bomb(String id, String name, Material material, BombKind kind, int damage, double radius,
                       int fuseTicks, int cooldownSeconds, int steps, List<String> lore, String itemModel,
                       java.util.Map<String, String> fx) {
        /** {@code sounds.<key>} / {@code particles.<key>} of bombs.yml, else the given default. */
        public String fx(String key, String fallback) {
            String v = fx.get(key);
            return v == null || v.isBlank() ? fallback : v;
        }
    }

    public enum TotemTarget { SELF, CLAN, ENEMIES }

    /** A potion effect by key ({@code minecraft:haste}), level 1 = amplifier 0. */
    public record Effect(String key, int level, int seconds) {
    }

    public record Totem(String id, String name, Material material, TotemTarget target, double radius,
                        List<Effect> effects, double moneyMultiplier, int moneySeconds, int cooldownSeconds,
                        List<String> lore, int durationSeconds, String texture) {
    }

    /**
     * Consumables of Pika: towers / walls / smoke / recall, and CONSUMABLE (potion effects, Christmas Cookie),
     * BLOCK_STRENGTH (+1 tier to the protection blocks of the cube), GENERATOR_UPGRADE (+1 tier to a generator),
     * ENCHANT_RUNE (+1 level to an enchantment), REPAIR_ALL (repairs every item of the inventory).
     */
    public enum TacticalKind { ESCAPE_TOWER, DEFENCE_WALL, CORNER_BUNKER, SMOKE_BOMB, RECALL_BEACON, CONSUMABLE,
        BLOCK_STRENGTH, GENERATOR_UPGRADE, ENCHANT_RUNE, REPAIR_ALL,
        /** Xe Trượt Tuyết (12/12/2026): dash size blocks ahead, trail of snow slowing enemies for seconds */
        DASH }

    public record Tactical(String id, String name, Material material, TacticalKind kind, int seconds,
                           int cooldownSeconds, Material blockMaterial, int size, List<String> lore,
                           boolean fullLore, List<Effect> effects) {
    }

    /** Vanilla item cooldowns: material -> seconds (fireworks, potions, golden apples, wind charges...). */
    public record Cooldowns(Map<Material, Integer> items) {
    }

    private final List<Turret> turrets;
    private final Map<String, Turret> turretById = new LinkedHashMap<>();
    private final Map<String, Bomb> bombs = new LinkedHashMap<>();
    private final Map<String, Totem> totems = new LinkedHashMap<>();
    private final Map<String, Tactical> tactical = new LinkedHashMap<>();
    private final Cooldowns cooldowns;

    private Extras(List<Turret> turrets, List<Bomb> bombs, List<Totem> totems, List<Tactical> tactical,
                   Cooldowns cooldowns) {
        this.turrets = Collections.unmodifiableList(turrets);
        for (Turret t : turrets) turretById.put(t.id(), t);
        for (Bomb b : bombs) this.bombs.put(b.id(), b);
        for (Totem t : totems) this.totems.put(t.id(), t);
        for (Tactical t : tactical) this.tactical.put(t.id(), t);
        this.cooldowns = cooldowns;
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String value, E fallback, Logger log, String where) {
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException ex) {
            if (log != null) log.warning("[" + where + "] unknown value '" + value + "', using " + fallback);
            return fallback;
        }
    }

    private static <E extends Enum<E>> boolean known(Class<E> type, String value) {
        try {
            Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
            return true;
        } catch (IllegalArgumentException | NullPointerException ex) {
            return false;
        }
    }

    /** sounds.* and particles.* of a bomb, as "sound.<key>" / "particle.<key>". */
    private static java.util.Map<String, String> bombFx(Cfg s) {
        java.util.Map<String, String> out = new java.util.HashMap<>();
        for (String k : s.keys("sounds")) out.put("sound." + k, s.str("sounds." + k, ""));
        for (String k : s.keys("particles")) out.put("particle." + k, s.str("particles." + k, ""));
        return java.util.Map.copyOf(out);
    }

    public static Extras load(Cfg turretsYml, Cfg bombsYml, Cfg totemsYml, Cfg tacticalYml, Cfg config, Logger log) {
        List<Turret> turrets = new ArrayList<>();
        int tier = 0;
        for (String id : turretsYml.keys("turrets")) {
            Cfg s = turretsYml.section("turrets." + id);
            if (s == null) continue;
            tier++;
            turrets.add(new Turret(id, tier, s.str("name", id),
                    Types.material(s.str("material", "DISPENSER"), Material.DISPENSER, log, "turrets.yml " + id),
                    Math.max(0, s.num("price", 0)), Math.max(1, s.integer("health", 100)),
                    Math.max(1, (int) Math.round(s.num("shoot-delay", 2.5) * 20)), Math.max(1, s.integer("targets", 1)),
                    Math.max(1, s.num("range", 12)), Math.max(0, s.num("damage", 2)), s.bool("flame", false),
                    Types.material(s.str("fence", "OAK_FENCE"), Material.OAK_FENCE, log, "turrets.yml " + id),
                    s.str("head-texture", ""), (float) Math.max(0.1, s.num("head-scale", 1.0)),
                    Math.max(0.5, s.num("arrow-speed", 2.5)), s.num("upgrade-cost", -1),
                    Math.max(1, s.integer("unlock-week", 1)), s.bool("for-sale", true), model(s)));
        }
        List<Bomb> bombs = new ArrayList<>();
        for (String id : bombsYml.keys("bombs")) {
            Cfg s = bombsYml.section("bombs." + id);
            if (s == null) continue;
            if (!known(BombKind.class, s.str("type", "TNT"))) {
                if (log != null) log.warning("[bombs.yml " + id + "] unknown type '" + s.str("type", "") + "', left out");
                continue;
            }
            bombs.add(new Bomb(id, s.str("name", id),
                    Types.material(s.str("material", "TNT"), Material.TNT, log, "bombs.yml " + id),
                    parse(BombKind.class, s.str("type", "TNT"), BombKind.TNT, log, "bombs.yml " + id),
                    Math.max(0, s.integer("damage", 10)), Math.max(0, s.num("radius", 2)),
                    Math.max(0, (int) Math.round(s.num("fuse-seconds", 3) * 20)), Math.max(0, s.integer("cooldown", 15)),
                    Math.max(1, s.integer("steps", 1)), s.list("lore"), s.str("model.item-model", "").trim(),
                    bombFx(s)));
        }
        List<Totem> totems = new ArrayList<>();
        // (effects of totems / consumables: "key level seconds")
        for (String id : totemsYml.keys("totems")) {
            Cfg s = totemsYml.section("totems." + id);
            if (s == null) continue;
            List<Effect> effects = new ArrayList<>();
            for (String line : s.list("effects")) {
                String[] p = line.trim().split("\\s+");
                if (p.length == 0 || p[0].isEmpty()) continue;
                int level = p.length > 1 ? parseInt(p[1], 1) : 1;
                int seconds = p.length > 2 ? parseInt(p[2], 10) : 10;
                effects.add(new Effect(p[0], level, seconds));
            }
            totems.add(new Totem(id, s.str("name", id),
                    Types.material(s.str("material", "TOTEM_OF_UNDYING"), Material.TOTEM_OF_UNDYING, log, "totems.yml " + id),
                    parse(TotemTarget.class, s.str("target", "SELF"), TotemTarget.SELF, log, "totems.yml " + id),
                    Math.max(0, s.num("radius", 16)), effects, Math.max(0, s.num("money-multiplier", 0)),
                    Math.max(0, s.integer("money-seconds", 0)), Math.max(0, s.integer("cooldown", 60)), s.list("lore"),
                    Math.max(10, (int) Math.round(s.num("duration-minutes", 30) * 60)), s.str("texture", "")));
        }
        List<Tactical> tactical = new ArrayList<>();
        for (String id : tacticalYml.keys("items")) {
            Cfg s = tacticalYml.section("items." + id);
            if (s == null) continue;
            tactical.add(new Tactical(id, s.str("name", id),
                    Types.material(s.str("material", "STICK"), Material.STICK, log, "tactical.yml " + id),
                    parse(TacticalKind.class, s.str("type", "DEFENCE_WALL"), TacticalKind.DEFENCE_WALL, log,
                            "tactical.yml " + id),
                    Math.max(1, s.integer("seconds", 15)), Math.max(0, s.integer("cooldown", 30)),
                    Types.material(s.str("block", "COBBLESTONE"), Material.COBBLESTONE, log, "tactical.yml " + id),
                    Math.max(1, s.integer("size", 3)), s.list("lore"), s.bool("full-lore", false), effects(s)));
        }
        Map<Material, Integer> cd = new LinkedHashMap<>();
        Cfg c = config.section("item-cooldowns");
        if (c != null) {
            for (String k : c.keys()) {
                Material m = Material.matchMaterial(k.toUpperCase(Locale.ROOT));
                if (m != null) cd.put(m, Math.max(0, c.integer(k, 0)));
                else if (log != null) log.warning("[config.yml] item-cooldowns: unknown item " + k);
            }
        }
        return new Extras(turrets, bombs, totems, tactical, new Cooldowns(Collections.unmodifiableMap(cd)));
    }

    private static Model model(Cfg s) {
        Map<String, String> parts = new LinkedHashMap<>();
        for (String role : s.keys("model.parts")) {
            String v = s.str("model.parts." + role, "");
            if (!v.isBlank()) parts.put(role.toLowerCase(Locale.ROOT), v.trim());
        }
        return new Model(s.str("model.style", "BLOCKS").trim().toUpperCase(Locale.ROOT), Collections.unmodifiableMap(parts),
                Math.max(0, Math.min(4, s.integer("model.barrels", 0))), s.str("model.item-model", "").trim(),
                (float) Math.max(0.2, Math.min(3, s.num("model.scale", 1.0))));
    }

    private static int parseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    public List<Turret> turrets() {
        return turrets;
    }

    /** The next tier for sale, {@code null} for the last one (a turret not for sale is no upgrade either). */
    public Turret nextTurret(Turret t) {
        int i = turrets.indexOf(t);
        if (i < 0) return null;
        for (int j = i + 1; j < turrets.size(); j++) {
            if (turrets.get(j).forSale()) return turrets.get(j);
        }
        return null;
    }

    /** Cost to upgrade {@code t} to the next tier: its upgrade-cost, else the next tier's price. */
    public double upgradeCost(Turret t) {
        Turret next = nextTurret(t);
        if (next == null) return -1;
        return t.upgradeCost() >= 0 ? t.upgradeCost() : next.price();
    }

    public Turret turret(String id) {
        return id == null ? null : turretById.get(id);
    }

    public java.util.Collection<Bomb> bombs() {
        return bombs.values();
    }

    public Bomb bomb(String id) {
        return id == null ? null : bombs.get(id);
    }

    public java.util.Collection<Totem> totems() {
        return totems.values();
    }

    public Totem totem(String id) {
        return id == null ? null : totems.get(id);
    }

    private static List<Effect> effects(Cfg s) {
        List<Effect> out = new ArrayList<>();
        for (String line : s.list("effects")) {
            String[] p = line.trim().split("\\s+");
            if (p.length == 0 || p[0].isEmpty()) continue;
            out.add(new Effect(p[0], p.length > 1 ? parseInt(p[1], 1) : 1, p.length > 2 ? parseInt(p[2], 10) : 10));
        }
        return out;
    }

    public java.util.Collection<Tactical> tacticals() {
        return tactical.values();
    }

    public Tactical tactical(String id) {
        return id == null ? null : tactical.get(id);
    }

    public Cooldowns cooldowns() {
        return cooldowns;
    }
}
