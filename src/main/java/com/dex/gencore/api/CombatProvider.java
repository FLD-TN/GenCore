package com.dex.gencore.api;

import org.bukkit.entity.Player;

/**
 * A combat plugin (GenCombat) taking over GenCore's own combat tag: once one is set with
 * {@link GenMenuApi#setCombatProvider}, GenCore's tag stops listening and every "in combat" question of GenCore
 * (shop, selling, repair, enchant, vaults, recall...) is asked here.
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

    /** PvP protection (new players): they cannot hit or be hit by players. */
    default boolean pvpProtected(Player p) {
        return false;
    }
}
