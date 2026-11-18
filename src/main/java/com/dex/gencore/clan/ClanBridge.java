package com.dex.gencore.clan;

import java.util.Collection;
import java.util.UUID;

/** What GenCore needs from the clan plugin. Main thread. */
public interface ClanBridge {

    /** The player's clan id, {@code null} without a clan. */
    UUID clanOf(UUID player);

    boolean isAlly(UUID clanA, UUID clanB);

    /** Coloured name ({@code &} codes) of a clan, "?" when unknown. */
    String name(UUID clan);

    /** Every member, leader included (empty when unknown). */
    Collection<UUID> members(UUID clan);

    /** Whether at least one member is online. */
    boolean anyOnline(UUID clan);

    /** Minh Chủ or Phó Bang of their clan. */
    boolean manages(UUID player);

    /** A clan permission of GenClans (roles.yml + Team Permissions), e.g. PLACE_CORE. The leader has every one. */
    default boolean can(UUID player, String permission) {
        return manages(player);
    }

    /** Members / slots / allies for the Clan tab, {@code null} without a clan. */
    default ClanInfo info(UUID clan) {
        return null;
    }

    record ClanInfo(String name, String key, UUID leader, int members, int slots, Collection<UUID> allies,
                    long points) {
    }

    /** Same clan or allied clans. */
    default boolean friendly(UUID clanA, UUID clanB) {
        if (clanA == null || clanB == null) return false;
        return clanA.equals(clanB) || isAlly(clanA, clanB);
    }
}
