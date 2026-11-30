package com.dex.gencore.season;

import com.dex.gencore.config.Cfg;

/**
 * Phases of a week ({@code season.yml}): the first {@code peace-hours} after the weekly rollover are peace (no PvP
 * in the base world, no raids), the last {@code eotw-hours} are End of the Week (cores, protection blocks, shields
 * and turrets stop protecting), PvP and raids in between. After {@code weeks} weeks the season has ENDED.
 */
public final class Season {

    public enum Phase { PEACE, PVP, EOTW, ENDED }

    private final WeekClock clock;
    private final int weeks;
    private final long peaceMs;
    private final long eotwMs;

    public Season(WeekClock clock, int weeks, double peaceHours, double eotwHours) {
        this.clock = clock;
        this.weeks = Math.max(1, weeks);
        this.peaceMs = (long) (Math.max(0, peaceHours) * 3_600_000L);
        this.eotwMs = (long) (Math.max(0, eotwHours) * 3_600_000L);
    }

    public static Season from(Cfg cfg, WeekClock clock) {
        return new Season(clock, cfg.integer("weeks", 6), cfg.num("peace-hours", 24), cfg.num("eotw-hours", 24));
    }

    public WeekClock clock() {
        return clock;
    }

    public int weeks() {
        return weeks;
    }

    /** Milliseconds since the current week started. */
    private long intoWeek() {
        return WeekClock.WEEK_MS - clock.untilNextWeek();
    }

    /** Admin override (/genadmin phase), {@code null} = by the clock. Kept across reloads. */
    private static volatile Phase forced;

    public static void force(Phase p) {
        forced = p;
    }

    public static Phase forced() {
        return forced;
    }

    public Phase phase() {
        Phase f = forced;
        if (f != null) return f;
        if (clock.week() > weeks) return Phase.ENDED;
        if (!clock.started()) return Phase.PEACE;
        long into = intoWeek();
        if (into < peaceMs) return Phase.PEACE;
        if (into >= WeekClock.WEEK_MS - eotwMs) return Phase.EOTW;
        return Phase.PVP;
    }

    /** Milliseconds until the phase changes. */
    public long untilNextPhase() {
        if (!clock.started()) return clock.untilNextWeek() + peaceMs;
        long into = intoWeek();
        if (into < peaceMs) return peaceMs - into;
        long eotwStart = WeekClock.WEEK_MS - eotwMs;
        if (into < eotwStart) return eotwStart - into;
        return WeekClock.WEEK_MS - into;
    }

    /** Milliseconds until this week's End of the Week begins, -1 when there is none ahead this week. */
    public long untilEotw() {
        if (eotwMs <= 0 || !clock.started() || phase() == Phase.ENDED) return -1;
        long into = intoWeek();
        long eotwStart = WeekClock.WEEK_MS - eotwMs;
        return into < eotwStart ? eotwStart - into : -1;
    }

    /** PvP in the base world. */
    public boolean pvp() {
        Phase p = phase();
        return p == Phase.PVP || p == Phase.EOTW;
    }

    /** Breaking cores, hitting protection blocks, stealing generators, bombs. */
    public boolean raids() {
        return pvp();
    }

    /** Cores, protection blocks, shields and turrets protect (false during End of the Week). */
    public boolean defenses() {
        return phase() != Phase.EOTW;
    }
}
