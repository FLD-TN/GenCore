package com.dex.gencore.defense;

import com.dex.gencore.config.Extras;
import com.dex.gencore.util.Heads;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Builds the look of a turret from display entities, no resource pack needed:
 * <pre>
 *        [light]
 *   [back][ body ]=====[muzzle]   turning head (pivot = centre of the body, follows the target)
 *          [collar]
 *          [pillar]
 *         [  step  ]
 *       [    base    ]            standing part
 * </pre>
 * Block displays draw from their corner, so every part is a block scaled down and moved by its transformation.
 * The head parts all stand on the pivot and turn together: a display applies its transformation in its own turned
 * space, so a barrel moved forward (+z) always points where the head looks. Main thread.
 */
public final class TurretModel {

    /** Height of the head pivot over the block the turret stands in; shots leave from here. */
    public static final double PIVOT_Y = 1.25;

    /** Spawned entities of one turret. */
    public record Spawned(List<UUID> fixed, List<UUID> turning, List<UUID> barrels) {
    }

    private record Part(String role, float x, float y, float z, float sx, float sy, float sz) {
        Transformation transformation(float scale, float shiftZ) {
            return new Transformation(new Vector3f(x * scale, y * scale, (z + shiftZ) * scale), new AxisAngle4f(),
                    new Vector3f(sx * scale, sy * scale, sz * scale), new AxisAngle4f());
        }
    }

    /** Standing parts, from the corner of the block (0..1). */
    private static final List<Part> FIXED = List.of(
            new Part("base", 0.06f, 0f, 0.06f, 0.88f, 0.16f, 0.88f),
            new Part("step", 0.17f, 0.16f, 0.17f, 0.66f, 0.10f, 0.66f),
            new Part("pillar", 0.36f, 0.26f, 0.36f, 0.28f, 0.66f, 0.28f),
            new Part("collar", 0.27f, 0.92f, 0.27f, 0.46f, 0.08f, 0.46f));

    /** Turning parts, from the pivot (barrels come extra). */
    private static final List<Part> HEAD = List.of(
            new Part("body", -0.30f, -0.22f, -0.32f, 0.60f, 0.44f, 0.60f),
            new Part("cap", -0.22f, 0.22f, -0.26f, 0.44f, 0.07f, 0.44f),
            new Part("back", -0.20f, -0.15f, -0.48f, 0.40f, 0.30f, 0.16f),
            new Part("light", -0.07f, 0.29f, -0.10f, 0.14f, 0.08f, 0.14f));

    /** How far barrels move back on a shot. */
    public static final float RECOIL = 0.12f;

    /** Default blocks per tier id; other ids use {@link #GENERIC} with the item material as body. */
    private static final Map<String, Map<String, String>> PALETTES = new HashMap<>();
    private static final Map<String, Integer> BARRELS = Map.of("golden", 2, "diamond", 3, "netherite", 4);
    private static final Map<String, String> GENERIC = palette("polished_andesite", "smooth_stone", "stone_bricks",
            "polished_andesite", "dispenser[facing=south]", "smooth_stone", "polished_deepslate", "gray_concrete",
            "polished_blackstone", "redstone_lamp[lit=true]");

    static {
        PALETTES.put("wooden", palette("spruce_planks", "stripped_spruce_wood", "oak_log", "stripped_oak_wood",
                "barrel[facing=south]", "spruce_slab", "oak_planks", "spruce_log[axis=z]", "dark_oak_planks",
                "shroomlight"));
        PALETTES.put("stone", palette("cobblestone", "polished_andesite", "stone_bricks", "polished_andesite",
                "dispenser[facing=south]", "smooth_stone", "cobblestone", "smooth_stone", "polished_blackstone",
                "redstone_lamp[lit=true]"));
        PALETTES.put("iron", palette("polished_deepslate", "smooth_stone", "iron_block", "chiseled_stone_bricks",
                "iron_block", "smooth_stone", "polished_deepslate", "gray_concrete", "iron_block", "sea_lantern"));
        PALETTES.put("golden", palette("polished_blackstone_bricks", "polished_blackstone", "gilded_blackstone",
                "gold_block", "gold_block", "polished_blackstone", "polished_blackstone_bricks", "polished_blackstone",
                "gold_block", "glowstone"));
        PALETTES.put("diamond", palette("polished_deepslate", "smooth_quartz", "chiseled_quartz_block", "diamond_block",
                "diamond_block", "smooth_quartz", "polished_deepslate", "light_gray_concrete", "diamond_block",
                "sea_lantern"));
        PALETTES.put("netherite", palette("polished_blackstone", "blackstone", "ancient_debris",
                "polished_blackstone_bricks", "netherite_block", "polished_blackstone", "ancient_debris",
                "black_concrete", "netherite_block", "crying_obsidian"));
        PALETTES.put("flamethrower", palette("nether_bricks", "red_nether_bricks", "polished_basalt[axis=y]",
                "red_nether_bricks", "blast_furnace[facing=south,lit=true]", "nether_bricks", "copper_block",
                "polished_blackstone", "magma_block", "shroomlight"));
    }

    private static Map<String, String> palette(String base, String step, String pillar, String collar, String body,
                                               String cap, String back, String barrel, String muzzle, String light) {
        Map<String, String> m = new HashMap<>();
        m.put("base", base);
        m.put("step", step);
        m.put("pillar", pillar);
        m.put("collar", collar);
        m.put("body", body);
        m.put("cap", cap);
        m.put("back", back);
        m.put("barrel", barrel);
        m.put("muzzle", muzzle);
        m.put("light", light);
        return m;
    }

    private final Logger log;
    private final Map<String, BlockData> parsed = new HashMap<>();
    private final Set<String> warned = new HashSet<>();

    public TurretModel(Logger log) {
        this.log = log;
    }

    /** Block of one role: turrets.yml model.parts, then the tier default, then the generic default. */
    private BlockData block(Extras.Turret type, String role) {
        String v = type.model().parts().get(role);
        BlockData d = v == null ? null : parse(v, type.id());
        if (d != null) return d;
        Map<String, String> pal = PALETTES.get(type.id().toLowerCase(Locale.ROOT));
        if (pal != null) d = parse(pal.get(role), type.id());
        if (d != null) return d;
        if (role.equals("body") && type.material().isBlock()) return type.material().createBlockData();
        d = parse(GENERIC.get(role), type.id());
        return d != null ? d : Material.STONE.createBlockData();
    }

    private BlockData parse(String value, String turret) {
        if (value == null) return null;
        String key = value.toLowerCase(Locale.ROOT);
        if (parsed.containsKey(key)) return parsed.get(key);
        BlockData d;
        try {
            d = Bukkit.createBlockData(key.contains(":") ? key : "minecraft:" + key);
        } catch (IllegalArgumentException ex) {
            d = null;
            if (warned.add(key)) log.warning("[turrets.yml " + turret + "] unknown block '" + value + "' in model.parts");
        }
        parsed.put(key, d);
        return d;
    }

    private static int barrels(Extras.Turret type) {
        if (type.model().barrels() > 0) return type.model().barrels();
        return BARRELS.getOrDefault(type.id().toLowerCase(Locale.ROOT), 1);
    }

    /** Barrel centres (x, y) and thickness for 1-4 barrels. */
    private static float[][] barrelLayout(int n) {
        return switch (n) {
            case 2 -> new float[][]{{-0.12f, 0f}, {0.12f, 0f}};
            case 3 -> new float[][]{{-0.16f, 0f}, {0f, 0f}, {0.16f, 0f}};
            case 4 -> new float[][]{{-0.09f, -0.09f}, {0.09f, -0.09f}, {-0.09f, 0.09f}, {0.09f, 0.09f}};
            default -> new float[][]{{0f, 0f}};
        };
    }

    private static float barrelSize(int n) {
        return switch (n) {
            case 2 -> 0.13f;
            case 3 -> 0.11f;
            case 4 -> 0.12f;
            default -> 0.17f;
        };
    }

    private static List<Part> barrelParts(int n) {
        List<Part> out = new ArrayList<>();
        float d = barrelSize(n);
        float m = d + 0.06f;
        for (float[] c : barrelLayout(n)) {
            out.add(new Part("barrel", c[0] - d / 2, c[1] - d / 2, 0.26f, d, d, 0.56f));
            out.add(new Part("muzzle", c[0] - m / 2, c[1] - m / 2, 0.76f, m, m, 0.08f));
        }
        return out;
    }

    /** Spawns the model at the block {@code corner}, head looking along yaw / pitch. */
    public Spawned spawn(Extras.Turret type, Location corner, float yaw, float pitch) {
        World w = corner.getWorld();
        List<UUID> fixed = new ArrayList<>();
        List<UUID> turning = new ArrayList<>();
        List<UUID> barrels = new ArrayList<>();
        String style = type.model().style();
        float s = type.model().scale();
        Location pivot = corner.clone().add(0.5, PIVOT_Y, 0.5);
        pivot.setYaw(yaw);
        pivot.setPitch(pitch);

        if (style.equals("CLASSIC")) {
            fixed.add(w.spawn(corner, BlockDisplay.class, d -> {
                d.setPersistent(false);
                d.setBlock(type.fence().createBlockData());
            }).getUniqueId());
            float hs = type.headScale();
            turning.add(w.spawn(pivot, ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setItemStack(Heads.head(type.headTexture(), type.material()));
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.HEAD);
                d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(hs, hs, hs),
                        new AxisAngle4f()));
                d.setTeleportDuration(4);
            }).getUniqueId());
            return new Spawned(fixed, turning, barrels);
        }

        if (style.equals("ITEM") && !type.model().itemModel().isEmpty()) {
            ItemStack item = new ItemStack(type.material().isItem() ? type.material() : Material.DISPENSER);
            NamespacedKey key = NamespacedKey.fromString(type.model().itemModel().toLowerCase(Locale.ROOT));
            ItemMeta meta = item.getItemMeta();
            if (meta != null && key != null) {
                meta.setItemModel(key);
                item.setItemMeta(meta);
            }
            // the item model is drawn around its own centre: the pivot sits 0.75 over the ground of the turret
            Location at = corner.clone().add(0.5, 0.75 * s, 0.5);
            at.setYaw(yaw);
            turning.add(w.spawn(at, ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setItemStack(item);
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(s, s, s),
                        new AxisAngle4f()));
                d.setTeleportDuration(4);
            }).getUniqueId());
            return new Spawned(fixed, turning, barrels);
        }

        // BLOCKS (default)
        Location base = corner.clone().add(0.5 - 0.5 * s, 0, 0.5 - 0.5 * s);
        for (Part p : FIXED) {
            fixed.add(blockPart(w, base, block(type, p.role()), p.transformation(s, 0), false, false).getUniqueId());
        }
        Location head = corner.clone().add(0.5, PIVOT_Y * s, 0.5);
        head.setYaw(yaw);
        head.setPitch(pitch);
        for (Part p : HEAD) {
            boolean glow = p.role().equals("light");
            turning.add(blockPart(w, head, block(type, p.role()), p.transformation(s, 0), glow, true).getUniqueId());
        }
        for (Part p : barrelParts(barrels(type))) {
            UUID id = blockPart(w, head, block(type, p.role()), p.transformation(s, 0), false, true).getUniqueId();
            turning.add(id);
            barrels.add(id);
        }
        return new Spawned(fixed, turning, barrels);
    }

    private static BlockDisplay blockPart(World w, Location at, BlockData data, Transformation tr, boolean glow,
                                          boolean turns) {
        return w.spawn(at, BlockDisplay.class, d -> {
            d.setPersistent(false);
            d.setBlock(data);
            d.setTransformation(tr);
            d.setShadowRadius(0);
            if (glow) d.setBrightness(new Display.Brightness(15, 15));
            if (turns) d.setTeleportDuration(4);
        });
    }

    /**
     * Moves a barrel along its length: {@code -RECOIL * scale} kicks it back on a shot, {@code +RECOIL * scale}
     * slides it forward again. The caller makes sure every kick is followed by exactly one slide.
     */
    public static void slide(Entity e, float dz, int ticks) {
        if (!(e instanceof BlockDisplay d) || !d.isValid()) return;
        Transformation now = d.getTransformation();
        Vector3f t = new Vector3f(now.getTranslation());
        t.z += dz;
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(new Transformation(t, now.getLeftRotation(), now.getScale(), now.getRightRotation()));
    }
}
