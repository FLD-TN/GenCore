package com.dex.gencore.clan;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Without GenClans every player is a clan of one (its id is the player's id). Lets the server run and test GenCore
 * alone; {@code cube.require-clan} is ignored in this mode.
 */
public final class SoloBridge implements ClanBridge {

    @Override
    public UUID clanOf(UUID player) {
        return player;
    }

    @Override
    public boolean isAlly(UUID clanA, UUID clanB) {
        return false;
    }

    @Override
    public String name(UUID clan) {
        OfflinePlayer p = Bukkit.getOfflinePlayer(clan);
        return p.getName() == null ? "?" : "&f" + p.getName();
    }

    @Override
    public Collection<UUID> members(UUID clan) {
        return List.of(clan);
    }

    @Override
    public boolean anyOnline(UUID clan) {
        return Bukkit.getPlayer(clan) != null;
    }

    @Override
    public boolean manages(UUID player) {
        return true;
    }

    @Override
    public boolean can(UUID player, String permission) {
        return true;
    }
}
