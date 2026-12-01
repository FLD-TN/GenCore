package com.dex.gencore.season;

import com.dex.gencore.config.Cfg;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Owner 01/12/2026: the GenPvP schedule of the bundled season.yml (Sunday 22:00, opened Tuesday 01/12 18:00). */
class ScheduleTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private static long at(String t) {
        return LocalDateTime.parse(t).atZone(VN).toInstant().toEpochMilli();
    }

    @Test
    void bundledSchedule() throws Exception {
        Cfg cfg;
        try (InputStream in = ScheduleTest.class.getResourceAsStream("/season/season.yml")) {
            cfg = Cfg.of(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
        AtomicLong now = new AtomicLong();
        WeekClock clock = WeekClock.from(cfg, now::get, null);
        Season s = Season.from(cfg, clock);
        Object[][] cases = {
                {"2026-12-01T18:00", 1, Season.Phase.PEACE},
                {"2026-12-02T17:59", 1, Season.Phase.PEACE},
                {"2026-12-02T18:00", 1, Season.Phase.PVP},
                {"2026-12-05T21:59", 1, Season.Phase.PVP},
                {"2026-12-05T22:00", 1, Season.Phase.EOTW},
                {"2026-12-06T21:59", 1, Season.Phase.EOTW},
                {"2026-12-06T22:00", 2, Season.Phase.PEACE},
                {"2026-12-07T22:00", 2, Season.Phase.PVP},
                {"2026-12-12T22:00", 2, Season.Phase.EOTW},
                {"2026-12-13T22:00", 3, Season.Phase.PEACE},
                {"2026-12-27T22:00", 5, Season.Phase.PEACE},
                {"2027-01-10T21:59", 6, Season.Phase.EOTW},
                {"2027-01-10T22:00", 7, Season.Phase.ENDED},
        };
        for (Object[] c : cases) {
            now.set(at((String) c[0]));
            assertEquals(c[1], clock.week(), (String) c[0]);
            assertEquals(c[2], s.phase(), (String) c[0]);
        }
    }
}
