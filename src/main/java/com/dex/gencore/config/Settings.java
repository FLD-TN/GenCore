package com.dex.gencore.config;

import org.bukkit.Material;

import java.util.List;
import java.util.logging.Logger;

/** {@code config.yml}. Every value has a default in code. */
public record Settings(
        String baseWorld, int mapCenterX, int mapCenterZ, int mapSizeChunks, int borderMarginCubes,
        String spawnWorld, int spawnMinX, int spawnMinY, int spawnMinZ, int spawnMaxX, int spawnMaxY, int spawnMaxZ,
        int spawnBuffer, boolean spawnNoPvp,
        boolean requireClan, boolean outsiderBreakNormal, boolean outsiderPlace,
        Material coreMaterial, double corePrice, double coreMultiplier, String coreHologram, double coreHologramHeight,
        int gensPerCube, int defaultGenLimit, boolean blockGensNextToCore, int finalBreakSeconds, double repairPercent,
        int dropInterval, int dropAmount, long pileCap, boolean dropOnlyWhenOnline, String pileName,
        boolean sellAllOnSneak, String combatPlaceholder, String combatValue,
        boolean returnDamagedProtection, String protectionActionbar,
        Material personalBeaconMaterial, double personalBeaconPrice,
        Material clanBeaconMaterial, double clanBeaconPrice,
        double shortNumbersFrom) {

    public static Settings from(Cfg c, Logger log) {
        return new Settings(
                c.str("world.base", "genpvp_base"),
                c.integer("world.center-x", 0), c.integer("world.center-z", 0),
                Math.max(1, c.integer("world.size-chunks", 45)), Math.max(0, c.integer("world.border-margin-cubes", 1)),
                c.str("spawn.world", c.str("world.base", "genpvp_base")),
                c.integer("spawn.min.x", -48), c.integer("spawn.min.y", -64), c.integer("spawn.min.z", -48),
                c.integer("spawn.max.x", 48), c.integer("spawn.max.y", 320), c.integer("spawn.max.z", 48),
                Math.max(0, c.integer("spawn.buffer", 32)), c.bool("spawn.no-pvp", true),
                c.bool("cube.require-clan", true), c.bool("cube.outsider-break-normal-blocks", true),
                c.bool("cube.outsider-place", false),
                Types.material(c.str("core.material", "SEA_LANTERN"), Material.SEA_LANTERN, log, "config.yml core"),
                Math.max(0, c.num("core.price", 100)), Math.max(1, c.num("core.price-multiplier", 2)),
                c.str("core.hologram", "&fLõi Cube &8- %clan%"), c.num("core.hologram-height", 1.4),
                Math.max(1, c.integer("generators.per-cube", 8)), Math.max(0, c.integer("generators.default-limit", 10)),
                c.bool("generators.block-next-to-core", true), Math.max(1, c.integer("generators.final-break-seconds", 5)),
                Math.max(0, c.num("generators.repair-percent", 55)) / 100.0,
                Math.max(1, c.integer("drops.interval-seconds", 5)), Math.max(1, c.integer("drops.amount", 4)),
                Math.max(1, c.longValue("drops.pile-cap", 10_000)), c.bool("drops.only-when-clan-online", true),
                c.str("drops.pile-name", "%name% &7x&e%amount%"),
                c.bool("sell.sneak-sells-all", false), c.str("sell.combat-placeholder", ""),
                c.str("sell.combat-value", "true"),
                c.bool("protection.return-damaged", false),
                c.str("protection.actionbar", "&f%name% &7- &e%hits%&7/&e%max%"),
                Types.material(c.str("beacons.personal.material", "LODESTONE"), Material.LODESTONE, log, "config.yml beacons"),
                Math.max(0, c.num("beacons.personal.price", 1000)),
                Types.material(c.str("beacons.clan.material", "RESPAWN_ANCHOR"), Material.RESPAWN_ANCHOR, log, "config.yml beacons"),
                Math.max(0, c.num("beacons.clan.price", 10000)),
                c.num("number-format.short-from", 1_000_000));
    }

    /** Half the map width in blocks. */
    public int mapRadius() {
        return mapSizeChunks * 8;
    }

    /** Price of the next core of a clan that has {@code owned} cores. */
    public double corePrice(int owned) {
        return corePrice * Math.pow(coreMultiplier, Math.max(0, owned));
    }

    public List<Integer> spawnBox() {
        return List.of(spawnMinX, spawnMinY, spawnMinZ, spawnMaxX, spawnMaxY, spawnMaxZ);
    }
}
