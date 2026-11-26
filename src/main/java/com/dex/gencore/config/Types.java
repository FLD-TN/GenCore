package com.dex.gencore.config;

import org.bukkit.Material;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/** {@code generators.yml}, {@code pickaxes.yml}, {@code protection-blocks.yml}: ordered, by id and by block. */
public final class Types {

    /**
     * A generator. {@code tier} is its place in the file (1 = first), used against pickaxes; {@code income} is
     * money per second; one drop is worth {@code income * interval / amount}.
     */
    /** {@code dropName}: name of its drop item (generators.yml drop-name, else the name without "Generator"). */
    public record Generator(String id, int tier, String name, Material block, Material drop, double price,
                            double income, int durability, int unlockWeek, String dropName) {
    }

    /**
     * A drop item that no generator makes (generators.yml special-drops, owner 26/11/2026: the Treasure Room's Treasure
     * Gem): sold with a right click like generator drops, for {@code value}.
     */
    public record SpecialDrop(String id, String name, Material material, double value,
                              java.util.NavigableMap<Integer, Double> byWeek) {

        /** Value in a season week: the value-by-week entry of the latest week reached, else {@code value}. */
        public double value(int week) {
            var e = byWeek == null ? null : byWeek.floorEntry(week);
            return e == null ? value : e.getValue();
        }
    }

    /** A pickaxe that breaks generators up to {@code maxTier} ({@code Integer.MAX_VALUE} = all). */
    public record Pickaxe(String id, int tier, String name, Material material, double price, int durability,
                          int maxTier, String maxLabel) {
    }

    /** A protection block: outsiders need {@code hits} breaks to remove it. */
    /**
     * {@code accessible}: a door / gate / trapdoor / button / pressure plate only the team can use;
     * {@code showHits}: the shop shows its durability (Pika hides it for buttons and pressure plates).
     */
    public record Protection(String id, int tier, String name, Material material, int hits, double price,
                             boolean accessible, boolean showHits) {
    }

    static boolean accessible(Material m) {
        String n = m.name();
        return n.endsWith("_DOOR") || n.endsWith("_TRAPDOOR") || n.endsWith("_FENCE_GATE") || n.endsWith("_BUTTON")
                || n.endsWith("_PRESSURE_PLATE");
    }

    private final List<Generator> generators;
    private final Map<String, Generator> generatorById;
    private final Map<Material, Generator> generatorByBlock;
    private final List<Pickaxe> pickaxes;
    private final Map<String, Pickaxe> pickaxeById;
    private final List<Protection> protections;
    private final Map<String, Protection> protectionById;

    private Types(List<Generator> generators, List<Pickaxe> pickaxes, List<Protection> protections) {
        this.generators = Collections.unmodifiableList(generators);
        this.pickaxes = Collections.unmodifiableList(pickaxes);
        this.protections = Collections.unmodifiableList(protections);
        Map<String, Generator> g = new LinkedHashMap<>();
        Map<Material, Generator> gb = new HashMap<>();
        for (Generator x : generators) {
            g.put(x.id(), x);
            gb.putIfAbsent(x.block(), x);
        }
        generatorById = g;
        generatorByBlock = gb;
        Map<String, Pickaxe> p = new LinkedHashMap<>();
        for (Pickaxe x : pickaxes) p.put(x.id(), x);
        pickaxeById = p;
        Map<String, Protection> pr = new LinkedHashMap<>();
        for (Protection x : protections) pr.put(x.id(), x);
        protectionById = pr;
    }

    static Material material(String name, Material fallback, Logger log, String where) {
        Material m = name == null ? null : Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
        if (m == null) {
            if (log != null) log.warning("[" + where + "] unknown material '" + name + "', using " + fallback);
            return fallback;
        }
        return m;
    }

    public static Types load(Cfg gens, Cfg picks, Cfg prots, Logger log) {
        List<Generator> g = new ArrayList<>();
        int tier = 0;
        for (String id : gens.keys("generators")) {
            Cfg s = gens.section("generators." + id);
            if (s == null) continue;
            tier++;
            Material block = material(s.str("block", "STONE"), Material.STONE, log, "generators.yml " + id);
            String name = s.str("name", id);
            g.add(new Generator(id, tier, name, block,
                    material(s.str("drop", block.name()), block, log, "generators.yml " + id),
                    Math.max(0, s.num("price", 0)), Math.max(0, s.num("income", 0)),
                    Math.max(1, s.integer("durability", 3)), Math.max(1, s.integer("unlock-week", 1)),
                    s.str("drop-name", name.replaceAll("(?i)\\s*Generator\\s*$", ""))));
        }
        List<Pickaxe> p = new ArrayList<>();
        tier = 0;
        for (String id : picks.keys("pickaxes")) {
            Cfg s = picks.section("pickaxes." + id);
            if (s == null) continue;
            tier++;
            String max = s.str("breaks-up-to", "all");
            int maxTier;
            String label;
            if (max.equalsIgnoreCase("all")) {
                maxTier = Integer.MAX_VALUE;
                label = "";
            } else {
                Generator target = null;
                for (Generator x : g) if (x.id().equalsIgnoreCase(max)) target = x;
                if (target == null) {
                    if (log != null) log.warning("[pickaxes.yml] " + id + ": unknown generator '" + max + "'");
                    maxTier = 0;
                    label = max;
                } else {
                    maxTier = target.tier();
                    label = target.name();
                }
            }
            p.add(new Pickaxe(id, tier, s.str("name", id),
                    material(s.str("material", "WOODEN_PICKAXE"), Material.WOODEN_PICKAXE, log, "pickaxes.yml " + id),
                    Math.max(0, s.num("price", 0)), Math.max(1, s.integer("durability", 50)), maxTier, label));
        }
        List<Protection> pr = new ArrayList<>();
        tier = 0;
        for (String id : prots.keys("blocks")) {
            Cfg s = prots.section("blocks." + id);
            if (s == null) continue;
            tier++;
            Material pm = material(s.str("material", "STONE"), Material.STONE, log, "protection-blocks.yml " + id);
            pr.add(new Protection(id, tier, s.str("name", id), pm,
                    Math.max(1, s.integer("hits", 1)), Math.max(0, s.num("price", 0)),
                    s.bool("accessible", accessible(pm)), s.bool("show-durability", true)));
        }
        Types out = new Types(g, p, pr);
        Map<String, SpecialDrop> special = new java.util.LinkedHashMap<>();
        for (String id : gens.keys("special-drops")) {
            Cfg s = gens.section("special-drops." + id);
            if (s == null || out.generatorById.containsKey(id)) continue;
            java.util.TreeMap<Integer, Double> byWeek = new java.util.TreeMap<>();
            for (String w : s.keys("value-by-week")) {
                try {
                    byWeek.put(Integer.parseInt(w.trim()), Math.max(0, s.num("value-by-week." + w, 0)));
                } catch (NumberFormatException ex) {
                    if (log != null) log.warning("[generators.yml] special-drops " + id + ": value-by-week " + w + " is not a week");
                }
            }
            special.put(id, new SpecialDrop(id, s.str("name", id),
                    material(s.str("material", "HEART_OF_THE_SEA"), Material.HEART_OF_THE_SEA, log, "generators.yml special-drops " + id),
                    Math.max(0, s.num("value", 0)), byWeek));
        }
        out.special = Map.copyOf(special);
        return out;
    }

    /** generators.yml special-drops (Treasure Gem...). */
    private Map<String, SpecialDrop> special = Map.of();

    public SpecialDrop specialDrop(String id) {
        return id == null ? null : special.get(id);
    }

    public java.util.Collection<SpecialDrop> specialDrops() {
        return special.values();
    }

    public List<Generator> generators() {
        return generators;
    }

    public Generator generator(String id) {
        return id == null ? null : generatorById.get(id);
    }

    /** The next tier, {@code null} for the last one. */
    public Generator next(Generator g) {
        int i = generators.indexOf(g);
        return i < 0 || i + 1 >= generators.size() ? null : generators.get(i + 1);
    }

    public List<Pickaxe> pickaxes() {
        return pickaxes;
    }

    public Pickaxe pickaxe(String id) {
        return id == null ? null : pickaxeById.get(id);
    }

    public List<Protection> protections() {
        return protections;
    }

    public Protection protection(String id) {
        return id == null ? null : protectionById.get(id);
    }

    /** Whether a block material is used by some generator (guards dragon eggs, beacons...). */
    public boolean isGeneratorBlock(Material m) {
        return generatorByBlock.containsKey(m);
    }
}
