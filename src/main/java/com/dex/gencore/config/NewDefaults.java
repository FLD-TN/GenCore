package com.dex.gencore.config;

import java.util.List;
import java.util.Map;

/**
 * Entries a jar update added to a list-like section (tactical items, shop entries). A server file that already has
 * that section would hide them ({@link Cfg#keys} takes such a section whole from the server), so these entries are
 * added in memory when the server file does not have them: a jar swap is enough, the file is never written.
 * To remove one on purpose, list its id under {@code removed-defaults} at the top of the server file.
 */
final class NewDefaults {

    private NewDefaults() {
    }

    /** file name -> full paths of the added entries. */
    static final Map<String, List<String>> ALL = Map.of(
            // 5 Pika consumables (14/11/2026)
            "tactical.yml", List.of("items.christmas-cookie", "items.block-strength-bomb",
                    "items.generator-upgrade-token", "items.instant-enchantment-rune", "items.repair-all",
                    // Xe Trượt Tuyết (12/12/2026)
                    "items.xe-truot-tuyet"),
            // GenItems set Frostbound (12/12/2026)
            "sets.yml", List.of("sets.frostbound",
                    // GenItems set Rimeguard, Cửa Hàng Noel (14/12/2026)
                    "sets.rimeguard"),
            // Random Pet Box of GenPets in the Xu shop (14/11/2026)
            "xushop.yml", List.of("categories.items.entries.pet-box",
                    // Rương Warlord keys tab (30/11/2026)
                    "categories.keys",
                    // money bought with Xu (03/12/2026)
                    "categories.money",
                    // rank CUSTOM 700 Xu (20/12/2026)
                    "categories.ranks.entries.custom"),
            // GenClans Team Permissions: home and cube core permissions (19/11/2026)
            "team-menu.yml", List.of("permissions.list.USE_HOME", "permissions.list.SET_HOME",
                    "permissions.list.PLACE_CORE", "permissions.list.BREAK_CORE", "permissions.list.OPEN_MANAGEMENT",
                    "permissions.list.MANAGE_TURRETS", "permissions.list.MANAGE_ALLIES"),
            // pets tab out of Loadout into a hidden group (/pets only) (19/11/2026)
            "menu.yml", List.of("groups.pets", "groups.noel", "group-after.noel", "tabs.xushop-keys", "tab-icons.xushop-money","commands.shopxu", "commands.rank", "commands.shopcosmetic",
                    "commands.shopclass", "commands.cosmetic", "commands.event", "commands.shopsoul",
                    "commands.gens", "commands.generators", "commands.turret", "commands.utility",
                    "commands.protections", "commands.daily", "commands.levels", "commands.duels",
                    "commands.library", "commands.enchants"),
            // GenCosmetic join message Cựu Binh (01/12/2026, vouchers only)
            "cosmetics.yml", List.of("join-messages.veteran",
                    // sự kiện Giáng Sinh 2026 (09/12/2026, chỉ trao bằng lệnh từ GenNoel)
                    "tags.dem-dong", "tags.christmas", "glow.bang", "kill-messages.noel",
                    // join message Noel = quà tìm đủ Hộp Quà Rơi (12/12/2026)
                    "join-messages.noel",
                    // đồ riêng rank CUSTOM THE DESTROYER (24/12/2026)
                    "tags.god_slayer", "kill-messages.the_destroyer", "join-messages.the_destroyer"),
            // map Main roads, the north road continued behind KOTH to the edge (17/11/2026)
            "config.yml", List.of("no-build-areas.spawn-ring", "no-build-areas.road-north", "no-build-areas.road-south",
                    "no-build-areas.road-west", "no-build-areas.road-east", "no-build-areas.road-north-far"));

    static List<String> of(String file) {
        return ALL.getOrDefault(file, List.of());
    }
}
