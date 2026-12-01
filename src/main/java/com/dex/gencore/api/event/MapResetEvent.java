package com.dex.gencore.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * The base map data was wiped (cores, generators, protections...): every clan lost its cubes. Fired right after the
 * wipe, before the world is rebuilt. {@code season}: the whole season ended ({@code /genadmin season end}), else the
 * map reset of every few weeks. GenClans removes clan homes on it, GenTutorial sends players back to the cube step.
 * Main thread.
 */
public final class MapResetEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final boolean season;
    private final String world;

    public MapResetEvent(boolean season, String world) {
        this.season = season;
        this.world = world;
    }

    public boolean season() {
        return season;
    }

    /** The base world's name. */
    public String world() {
        return world;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
