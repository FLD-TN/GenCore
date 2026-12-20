package com.dex.gencore.config;

import java.util.List;
import java.util.Map;

/**
 * Defaults that changed in a jar update. A server file still holding the exact old default for one of these paths is
 * read as if the line was missing, so the new default of the jar applies (no file to edit). A value the owner changed
 * by hand is never touched.
 */
final class OldDefaults {

    private OldDefaults() {
    }

    /** Several old defaults of one path (the default changed more than once). */
    record Any(List<Object> values) {
        static Any of(Object... v) {
            return new Any(List.of(v));
        }
    }

    /** file name -> path -> old default (a list, a map of a section's values, or a single value). */
    static final Map<String, Map<String, Object>> ALL = Map.of(
            // turret damage set by the owner (19/11/2026); the jar before had Pika's numbers for a short while;
            // owner 06/12/2026: turrets too weak, damage x2 (1.75 / 2.25 / 2.75 / 3.25 / 4 / 5 / 1 were the old ones)
            "turrets.yml", Map.of(
                    "turrets.wooden.damage", Any.of(2, 2.25, 1.75),
                    "turrets.stone.damage", Any.of(3, 2.5, 2.25),
                    "turrets.iron.damage", Any.of(3, 2.85, 2.75),
                    "turrets.golden.damage", Any.of(4, 3.5, 3.25),
                    "turrets.diamond.damage", 4,
                    "turrets.netherite.damage", Any.of(3, 4, 5),
                    "turrets.flamethrower.damage", Any.of(5, 1)),
            // Pika item looks (14/11/2026)
            "tactical.yml", Map.of(
                    "items.block-strength-bomb.material", "AMETHYST_SHARD",
                    "items.instant-enchantment-rune.material", "ECHO_SHARD",
                    "items.smoke-bomb.material", "GUNPOWDER",
                    "items.recall-beacon.material", "RECOVERY_COMPASS"),
            "items.yml", Map.of("offline-upgrade.material", "ECHO_SHARD"),
            // Pika Drill / Landmine (14/11/2026)
            "bombs.yml", Map.ofEntries(
                    Map.entry("bombs.instant-breaker.material", "ECHO_SHARD"),
                    // each bomb its own vanilla item (owner 20/11/2026), they were all TNT
                    Map.entry("bombs.c4.material", "TNT"), Map.entry("bombs.rpg.material", "TNT"),
                    Map.entry("bombs.grenade.material", "TNT"), Map.entry("bombs.nuke.material", "TNT"),
                    Map.entry("bombs.mortar.material", Any.of("DECORATED_POT", "TNT")),
                    Map.entry("bombs.drill.name", "&#FFD166Drill"),
                    Map.entry("bombs.drill.material", Any.of("HOPPER_MINECART", "TNT")),
                    Map.entry("bombs.drill.damage", 100),
                    Map.entry("bombs.drill.steps", 4),
                    Map.entry("bombs.drill.cooldown", 30),
                    Map.entry("bombs.drill.lore", List.of("&8[&#7CFC9AChuột phải vào block để khoan xuống&8]")),
                    Map.entry("bombs.landmine.name", "&#FF6B6BLandmine"),
                    Map.entry("bombs.landmine.material", Any.of("STONE_PRESSURE_PLATE", "TNT")),
                    Map.entry("bombs.landmine.damage", 1000),
                    Map.entry("bombs.landmine.cooldown", 5),
                    Map.entry("bombs.landmine.lore", Any.of(List.of("&8[&#7CFC9AĐặt xuống, địch giẫm là nổ&8]"),
                            List.of("&7Chất nổ", "", "&c⬩ &fLoại: Đặt xuống", "&c⬩ &fSát thương: &atới 6",
                                    "&c⬩ &fKích nổ: bán kính 2 block", "&c⬩ &fTồn tại: 30 giây",
                                    "&c⬩ &fHồi chiêu: 20 giây", "", "&e▸ Đặt xuống rồi tránh xa")))),
            "config.yml", Map.ofEntries(
                    // Item Library: own menu group instead of the Shop group (14/11/2026)
                    Map.entry("library.group", "shop"),
                    // unpicked generator drops are lost with the map (16/11/2026)
                    Map.entry("weekly-reset.sell-piles", true),
                    // HOPPER / CHEST removed (B79)
                    // chest / hopper anywhere again (owner, 19/11/2026)
                    Map.entry("cube.place-anywhere", Any.of(List.of("LADDER", "SCAFFOLDING", "CHEST", "HOPPER", "OAK_SIGN"),
                            List.of("LADDER", "SCAFFOLDING", "OAK_SIGN"))),
                    // enchant levels of Pika (14/11/2026)
                    Map.entry("enchant.items.sword", Map.of("sharpness", 6, "fire_aspect", 2, "knockback", 2, "unbreaking", 6,
                            "vanishing_curse", 1)),
                    Map.entry("enchant.items.axe", Map.of("sharpness", 6, "efficiency", 5, "unbreaking", 6, "vanishing_curse", 1)),
                    Map.entry("enchant.items.pickaxe", Map.of("efficiency", 6, "unbreaking", 6, "fortune", 3, "vanishing_curse", 1)),
                    Map.entry("enchant.items.spear", Map.of("sharpness", 6, "unbreaking", 6, "knockback", 2, "vanishing_curse", 1)),
                    Map.entry("enchant.items.bow", Map.of("power", 6, "punch", 2, "flame", 1, "infinity", 1, "unbreaking", 6,
                            "vanishing_curse", 1)),
                    Map.entry("enchant.items.crossbow", Map.of("quick_charge", 3, "multishot", 1, "piercing", 4, "unbreaking", 6,
                            "vanishing_curse", 1)),
                    // map Main: base world, spawn of 3 x 3 cubes (17/11/2026)
                    Map.entry("world.base", "genpvp_base"),
                    Map.entry("spawn.world", "genpvp_base"),
                    // spawn 3 x 3 cubes, the ring around it is no-build-areas.spawn-ring (owner, 17/11/2026)
                    Map.entry("spawn.min.x", Any.of(-48, -39, -23)),
                    Map.entry("spawn.min.z", Any.of(-48, -31, -15)),
                    Map.entry("spawn.max.x", Any.of(48, 40, 24)),
                    Map.entry("spawn.max.z", Any.of(48, 32)),
                    Map.entry("spawn.buffer", 32),
                    // border flush with the last cubes like the map's own border (17/11/2026)
                    Map.entry("world.border.padding", 4),
                    // Pika: cubes nobody owns keep their walls (17/11/2026)
                    Map.entry("raid.bombs-break-wild-blocks", true),
                    // edge cubes and the 18 sunken cubes of map Main claimable (17/11/2026)
                    Map.entry("world.border-margin-cubes", 1),
                    Map.entry("world.area.min-y", Any.of(84, 68)),
                    // map Main moved x -9, y -4, z -1: cubes on chunks (17/11/2026)
                    Map.entry("world.grid-offset.x", 9),
                    Map.entry("world.grid-offset.y", 4),
                    Map.entry("world.grid-offset.z", 1),
                    Map.entry("world.area.min.x", -263),
                    Map.entry("world.area.min.z", -255),
                    Map.entry("world.area.max.x", 264),
                    Map.entry("world.area.max.z", 272),
                    Map.entry("world.area.max-y", 211),
                    Map.entry("no-build-areas.spawn-ring.min.x", -39),
                    Map.entry("no-build-areas.spawn-ring.min.z", -31),
                    Map.entry("no-build-areas.spawn-ring.max.x", 40),
                    Map.entry("no-build-areas.spawn-ring.max.z", 48),
                    Map.entry("no-build-areas.koth.min.x", -23),
                    Map.entry("no-build-areas.koth.min.z", -111),
                    Map.entry("no-build-areas.koth.max.x", 24),
                    Map.entry("no-build-areas.koth.max.z", -64),
                    Map.entry("no-build-areas.road-north.min.x", -7),
                    Map.entry("no-build-areas.road-north.min.z", -63),
                    Map.entry("no-build-areas.road-north.max.x", 8),
                    Map.entry("no-build-areas.road-north.max.z", -32),
                    Map.entry("no-build-areas.road-north.max.y", 99),
                    Map.entry("no-build-areas.road-north-far.min.x", -7),
                    Map.entry("no-build-areas.road-north-far.min.z", -255),
                    Map.entry("no-build-areas.road-north-far.max.x", 8),
                    Map.entry("no-build-areas.road-north-far.max.z", -112),
                    Map.entry("no-build-areas.road-north-far.max.y", 99),
                    Map.entry("no-build-areas.road-south.min.x", -7),
                    Map.entry("no-build-areas.road-south.min.z", 49),
                    Map.entry("no-build-areas.road-south.max.x", 8),
                    Map.entry("no-build-areas.road-south.max.z", 272),
                    Map.entry("no-build-areas.road-south.max.y", 99),
                    Map.entry("no-build-areas.road-west.min.x", -263),
                    Map.entry("no-build-areas.road-west.min.z", 1),
                    Map.entry("no-build-areas.road-west.max.x", -40),
                    Map.entry("no-build-areas.road-west.max.z", 16),
                    Map.entry("no-build-areas.road-west.max.y", 99),
                    Map.entry("no-build-areas.road-east.min.x", 41),
                    Map.entry("no-build-areas.road-east.min.z", 1),
                    Map.entry("no-build-areas.road-east.max.x", 264),
                    Map.entry("no-build-areas.road-east.max.z", 16),
                    Map.entry("no-build-areas.road-east.max.y", 99),
                    Map.entry("no-build-areas.koth.name", "KOTH"),
                    // map Main: KOTH is just its 3 x 3 cubes, the cubes around it are claimable (owner, 17/11/2026)
                    Map.entry("no-build-areas.koth.buffer", 16),
                    // 2 turrets per cube (owner, 19/11/2026)
                    Map.entry("turrets.per-cube", 4),
                    // at most 4 turrets per cube, whoever places them (owner, 10/12/2026)
                    Map.entry("turrets.max-per-cube", 6),
                    // personal respawn beacon is a BEACON block (owner, 18/11/2026)
                    Map.entry("beacons.personal.material", "LODESTONE")),
            // weekly reset removes placed generators (Pika, 16/11/2026)
            "messages.yml", Map.of(
                    // only swords hit turrets (22/11/2026)
                    "turret-need-weapon", "&#FF6B6B✘ Hãy cầm kiếm hoặc rìu để đánh turret",
                    "reset-warning",
                    "&#FFD166(!) Map base sẽ làm mới sau &f%minutes% phút&#FFD166, máy đang đặt sẽ về Kho máy",
                    // no-build areas, play area with heights (17/11/2026)
                    "no-prefix", Any.of(
                            List.of("cube-info-claimed", "cube-info-free", "cube-info-spawn", "cube-info-border"),
                            List.of("cube-info-claimed", "cube-info-free", "cube-info-spawn", "cube-info-border",
                                    "cube-info-area")),
                    "cube-outside-map", Any.of("&#FF6B6B✘ Không chiếm cube sát viền map được",
                            "&#FF6B6B✘ Cube này nằm ngoài vùng chiếm được (sát viền map, quá cao hoặc quá thấp)"),
                    "cube-info-border", "&#BFC7D5Cube &f%x% %y% %z% &#BFC7D5sát viền map, không chiếm được",
                    // area names carry their own word now ("khu KOTH", "đường chính")
                    "area-protected", "&#FF6B6B✘ Không xây / phá được ở khu &f%name%",
                    "cube-near-area", "&#FF6B6B✘ Cube này sát khu &f%name%&#FF6B6B, không chiếm được",
                    "cube-info-area", "&#BFC7D5Cube &f%x% %y% %z% &#BFC7D5sát khu &f%name%&#BFC7D5, không chiếm được"),
            "gui.yml", Map.of(
                    "tabs.gen-storage.lore", List.of("&#BFC7D5Máy được trả về khi reset map", "", "&#FFD166Thông tin:",
                            "&7⬩ Trong kho: &f%count%", "", "&8[&#7CFC9AChuột trái để mở&8]"),
                    // remove button: whole enchantment removed now (Pika), not one level
                    "enchant-menu.remove.lore", List.of("&7Item Modification", "", "&fRemove unwanted enchantments from",
                            "&fyour item. Only enchantments above", "&fLevel I can be lowered.", "",
                            "&fRefunds %refund%% of the level cost.", "", "&#FFD24C▸ &eClick to select")),
            // hidden "My Generators" group and the commands of hidden tabs removed (16/11/2026)
            "menu.yml", Map.of(
                    // Playtime Rewards moved from Loadout to Progression (owner, 19/11/2026)
                    "groups.progression.tabs", List.of(),
                    // Flamethrower out of the shop, Netherite in the middle of its row (owner, 19/11/2026)
                    "shop-layouts.shop-utility-turrets.pages.1", Map.ofEntries(Map.entry("12", "wooden"),
                            Map.entry("13", "stone"), Map.entry("14", "iron"), Map.entry("15", "golden"),
                            Map.entry("16", "diamond"), Map.entry("22", "netherite"), Map.entry("24", "flamethrower"),
                            Map.entry("30", "chest"), Map.entry("31", "hopper"), Map.entry("32", "scaffolding"),
                            Map.entry("33", "ladder"), Map.entry("34", "sign"), Map.entry("40", "core"),
                            Map.entry("41", "beacon-personal")),
                    "groups.generators", Map.of("name", "My Generators", "hidden", true,
                            "tabs", List.of("my-gens", "gen-storage")),
                    "commands.genstorage", "gen-storage",
                    "commands.repair", "repair",
                    // /shopxu opens the item shop, /shopitem removed (owner, 20/11/2026)
                    "commands.shopxu", "group:goldshop"),
            "xushop.yml", Map.of(
                    // overlord one slot left, CUSTOM rank at 33 (20/12/2026)
                    "categories.ranks.entries.overlord.slot", 32,
                    // /sell all moved from master to hero (14/11/2026)
                    "categories.ranks.entries.hero.lore", List.of(
                            "&fYou will get every perk from",
                            "&fthe &x&9&B&F&2&6&B&lʜ&x&7&7&D&B&6&1&lᴇ&x&5&3&C&5&5&8&lʀ&x&2&F&A&E&4&E&lᴏ &frank and below",
                            "",
                            "&#2FAE4E⬩ &#2FAE4EChat Prefix &x&9&B&F&2&6&B&lʜ&x&7&7&D&B&6&1&lᴇ&x&5&3&C&5&5&8&lʀ&x&2&F&A&E&4&E&lᴏ",
                            "&#2FAE4E⬩ &#2FAE4EAccess to &x&9&B&F&2&6&B&lʜ&x&7&7&D&B&6&1&lᴇ&x&5&3&C&5&5&8&lʀ&x&2&F&A&E&4&E&lᴏ&#2FAE4E Kit",
                            "&#2FAE4E⬩ &#2FAE4E10 Generator Limit",
                            "&#2FAE4E⬩ &#2FAE4E1 Player Vault",
                            "&#2FAE4E⬩ &#2FAE4EJoin When Server is Full",
                            "&#2FAE4E⬩ &#2FAE4EAFK Without Being Kicked",
                            "&#2FAE4E⬩ &#2FAE4E/ptime",
                            "&7And many more..",
                            "",
                            "&eRight Click this item to",
                            "&eview more rank perks!",
                            "",
                            "%price-lines%"),
                    "categories.ranks.entries.master.lore", List.of(
                            "&fYou will get every perk from",
                            "&fthe &x&4&1&a&b&f&f&lᴍ&x&3&7&a&2&f&6&lᴀ&x&2&e&9&9&e&e&ls&x&2&4&9&0&e&5&lᴛ&x&1&b&8&7&d&d&lᴇ&x&1&1&7&e&d&4&lʀ &frank and below",
                            "",
                            "&#117ED4⬩ &#117ED4Chat Prefix &x&4&1&a&b&f&f&lᴍ&x&3&7&a&2&f&6&lᴀ&x&2&e&9&9&e&e&ls&x&2&4&9&0&e&5&lᴛ&x&1&b&8&7&d&d&lᴇ&x&1&1&7&e&d&4&lʀ",
                            "&#117ED4⬩ &#117ED4Access to &x&4&1&a&b&f&f&lᴍ&x&3&7&a&2&f&6&lᴀ&x&2&e&9&9&e&e&ls&x&2&4&9&0&e&5&lᴛ&x&1&b&8&7&d&d&lᴇ&x&1&1&7&e&d&4&lʀ&#117ED4 Kit",
                            "&#117ED4⬩ &#117ED412 Generator Limit",
                            "&#117ED4⬩ &#117ED42 Player Vaults",
                            "&#117ED4⬩ &#117ED4/pweather, /tptoggle, /msgtoggle",
                            "&#117ED4⬩ &#117ED4/sell all",
                            "&7And many more..",
                            "",
                            "&eRight Click this item to",
                            "&eview more rank perks!",
                            "",
                            "%price-lines%")));

    static Map<String, Object> of(String file) {
        return ALL.getOrDefault(file, Map.of());
    }
}
