package com.dex.gencore.season;

import com.dex.gencore.config.Cfg;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

/**
 * The week of the season ({@code season.yml}): week 1 starts at {@code season-start}, each week lasts 7 days, so
 * with a Sunday 22:00 start every week rolls over on Sunday 22:00. {@code /genadmin week set} overrides it.
 */
public final class WeekClock {

    public static final long WEEK_MS = 7L * 24 * 3600 * 1000;
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final long startMs;
    private final LongSupplier clock;
    private volatile int override;
    /** season.yml timezone (the reset day notice starts at 00:00 of this zone). */
    private ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");

    public WeekClock(long startMs, LongSupplier clock) {
        this.startMs = startMs;
        this.clock = clock;
    }

    public static WeekClock from(Cfg cfg, LongSupplier clock, Logger log) {
        String zone = cfg.str("timezone", "Asia/Ho_Chi_Minh");
        String start = cfg.str("season-start", "2026-12-06 22:00");
        long ms;
        try {
            ZoneId id = ZoneId.of(zone);
            ms = LocalDateTime.parse(start, FORMAT).atZone(id).toInstant().toEpochMilli();
        } catch (java.time.DateTimeException ex) {
            if (log != null) log.warning("[season.yml] bad season-start '" + start + "' or timezone '" + zone
                    + "' (format yyyy-MM-dd HH:mm): week 1 starts now");
            ms = clock.getAsLong();
        }
        WeekClock w = new WeekClock(ms, clock);
        try {
            w.zone = ZoneId.of(zone);
        } catch (java.time.DateTimeException ignored) {
            // default zone
        }
        return w;
    }

    /** 1 before and during the first week; never below 1. */
    public int week() {
        if (override > 0) return override;
        long now = clock.getAsLong();
        if (now < startMs) return 1;
        return (int) ((now - startMs) / WEEK_MS) + 1;
    }

    /** Milliseconds until the next week starts (until the season starts before it). */
    public long untilNextWeek() {
        long now = clock.getAsLong();
        if (now < startMs) return startMs - now;
        long into = (now - startMs) % WEEK_MS;
        return WEEK_MS - into;
    }

    public boolean started() {
        return clock.getAsLong() >= startMs;
    }

    public void override(int week) {
        this.override = Math.max(0, week);
    }

    public int override() {
        return override;
    }

    public ZoneId zone() {
        return zone;
    }

    public long now() {
        return clock.getAsLong();
    }

    public long startMs() {
        return startMs;
    }

    /** "2 ngày 3 giờ", "5 phút" (at most two units). */
    public static String duration(long ms) {
        long s = Math.max(0, ms / 1000);
        long d = s / 86400;
        long h = (s % 86400) / 3600;
        long m = (s % 3600) / 60;
        long sec = s % 60;
        if (d > 0) return d + " ngày" + (h > 0 ? " " + h + " giờ" : "");
        if (h > 0) return h + " giờ" + (m > 0 ? " " + m + " phút" : "");
        if (m > 0) return m + " phút" + (sec > 0 ? " " + sec + " giây" : "");
        return sec + " giây";
    }

    public static String format(ZonedDateTime t) {
        return t.format(FORMAT);
    }
}
