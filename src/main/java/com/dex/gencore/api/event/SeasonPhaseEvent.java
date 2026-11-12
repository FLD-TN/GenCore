package com.dex.gencore.api.event;

import com.dex.gencore.season.Season;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * The week or the phase changed (peace, PvP, End of the Week, ended). {@code weekChanged} is true on the weekly
 * rollover (GenEvents closes its payout periods on it). Main thread.
 */
public final class SeasonPhaseEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final int oldWeek;
    private final int week;
    private final Season.Phase oldPhase;
    private final Season.Phase phase;

    public SeasonPhaseEvent(int oldWeek, int week, Season.Phase oldPhase, Season.Phase phase) {
        this.oldWeek = oldWeek;
        this.week = week;
        this.oldPhase = oldPhase;
        this.phase = phase;
    }

    public int oldWeek() {
        return oldWeek;
    }

    public int week() {
        return week;
    }

    public Season.Phase oldPhase() {
        return oldPhase;
    }

    public Season.Phase phase() {
        return phase;
    }

    public boolean weekChanged() {
        return week != oldWeek;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
