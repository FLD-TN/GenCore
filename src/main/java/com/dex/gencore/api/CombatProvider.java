package com.dex.gencore.api;

import org.bukkit.entity.Player;

/**
 * The combat plugin (GenCombat): every PvP / combat rule lives there. GenCore only asks it whether a player is in
 * combat (shop, selling, repair, enchant, vaults, recall...) and whether two players may fight (pets).
 */
public interface CombatProvider {

    boolean inCombat(Player p);

    /** Seconds left (rounded up), 0 when not in combat. */
    long secondsLeft(Player p);

    /** Whether GenCore's menus / actions are blocked for this player now (profile of where they stand). */
    default boolean blocksMenus(Player p) {
        return inCombat(p);
    }

    /** A hit that did no damage event (pet abilities): tags both. */
    void hit(Player attacker, Player victim);

    /** PvP between these two players allowed by the combat plugin's rules (spawn, peace, new players...). */
    default boolean pvpAllowed(Player attacker, Player victim) {
        return true;
    }
}
