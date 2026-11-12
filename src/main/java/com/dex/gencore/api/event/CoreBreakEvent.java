package com.dex.gencore.api.event;

import com.dex.gencore.util.CubePos;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/** A cube core was broken by a raider (hand or bomb); the cube is free now. Main thread, not cancellable. */
public final class CoreBreakEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final CubePos cube;
    private final UUID clan;
    private final UUID breaker;

    public CoreBreakEvent(CubePos cube, UUID clan, UUID breaker) {
        this.cube = cube;
        this.clan = clan;
        this.breaker = breaker;
    }

    public CubePos cube() {
        return cube;
    }

    /** The clan that lost the cube. */
    public UUID clan() {
        return clan;
    }

    /** The raider, {@code null} when unknown. */
    public UUID breaker() {
        return breaker;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
