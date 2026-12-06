package com.dex.gencore.season;

import com.dex.gencore.config.Cfg;

/**
 * Phases of a week ({@code season.yml}): the first {@code peace-hours} after the weekly rollover are peace (no raids;
 * PvP only with {@code peace-pvp}), the last {@code eotw-hours} are End of the Week (raids; defenses stop protecting
 * only with {@code eotw-defenses-off}), PvP and raids in between. After {@code weeks} weeks the season has ENDED.
 * <p>
 * Owner 06/12/2026: peace from Sunday 22:00 to Saturday 22:00 (peace-hours 144) with PvP and item loss but no raids,
 * End of the Week Saturday 22:00 to Sunday 22:00 is the only raid window and shields, protection blocks and turrets
 * keep working in it.
 */
public final class Season {

    public enum Phase { PEACE, PVP, EOTW, ENDED }

    private final WeekClock clock;
    private final int weeks;
    private final long peaceMs;
    private final long eotwMs;
    /** season.yml first-peace-until (owner 01/12/2026: opened on a Tuesday, peace from the opening), 0 = none. */
    private long firstPeaceUntil;
    /** season.yml peace-pvp: players may fight (and lose items) during peace; raids stay closed. */
    private boolean peacePvp;
    /** season.yml eotw-defenses-off: End of the Week switches off cores, protection blocks, shields and turrets. */
    private boolean eotwDefensesOff;

    public Season(WeekClock clock, int weeks, double peaceHours, double eotwHours) {
        this.clock = clock;
        this.weeks = Math.max(1, weeks);
        this.peaceMs = (long) (Math.max(0, peaceHours) * 3_600_000L);
        this.eotwMs = (long) (Math.max(0, eotwHours) * 3_600_000L);
    }

    public static Season from(Cfg cfg, WeekClock clock) {
        Season s = new Season(clock, cfg.integer("weeks", 6), cfg.num("peace-hours", 144), cfg.num("eotw-hours", 24));
        s.peacePvp = cfg.bool("peace-pvp", true);
        s.eotwDefensesOff = cfg.bool("eotw-defenses-off", false);
        String until = cfg.str("first-peace-until", "").trim();
        if (!until.isEmpty()) {
            try {
                s.firstPeaceUntil = java.time.LocalDateTime.parse(until,
                        java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")).atZone(clock.zone()).toInstant().toEpochMilli();
            } catch (java.time.DateTimeException ex) {
                java.util.logging.Logger.getLogger("GenCore").warning("[season.yml] bad first-peace-until '" + until
                        + "' (format yyyy-MM-dd HH:mm): ignored");
            }
        }
        return s;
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
        if (clock.now() < firstPeaceUntil) return Phase.PEACE;
        long into = intoWeek();
        if (into < peaceMs) return Phase.PEACE;
        if (into >= WeekClock.WEEK_MS - eotwMs) return Phase.EOTW;
        return Phase.PVP;
    }

    /** Milliseconds until the phase changes. */
    public long untilNextPhase() {
        if (!clock.started()) return clock.untilNextWeek() + peaceMs;
        long now = clock.now();
        if (now < firstPeaceUntil) return firstPeaceUntil - now;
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

    /** PvP in the base world (peace too with peace-pvp). */
    public boolean pvp() {
        Phase p = phase();
        return p == Phase.PVP || p == Phase.EOTW || (p == Phase.PEACE && peacePvp);
    }

    /** Breaking cores, hitting protection blocks, stealing generators, bombs. */
    public boolean raids() {
        Phase p = phase();
        return p == Phase.PVP || p == Phase.EOTW;
    }

    /** Length of End of the Week (ms). */
    public long eotwMs() {
        return eotwMs;
    }

    /** season.yml eotw-defenses-off: End of the Week switches every shield off (old schedule). */
    public boolean eotwDefensesOff() {
        return eotwDefensesOff;
    }

    /** Cores, protection blocks, shields and turrets protect (false during End of the Week with eotw-defenses-off). */
    public boolean defenses() {
        return !eotwDefensesOff || phase() != Phase.EOTW;
    }
}
