package work.osmosis.gold.source;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class TrackerTest {

    private static Tracker every(Duration day, Duration night) {
        return new Tracker(null, null, null, LocalTime.of(7, 0), LocalTime.of(22, 0), day, night, "", Duration.ofMinutes(5),
                Duration.ofMinutes(75), Duration.ofMinutes(5));
    }

    private static final Duration TWO_HOURS = Duration.ofHours(2), FIVE_MINUTES = Duration.ofMinutes(5);

    private static Tracker watching() {
        return new Tracker(null, null, null, LocalTime.of(7, 0), LocalTime.of(23, 0), TWO_HOURS, TWO_HOURS, "10:00, 17:00",
                FIVE_MINUTES, Duration.ofMinutes(75), FIVE_MINUTES);
    }

    private static Instant amman(String dateTime) {
        return LocalDateTime.parse(dateTime).atZone(Tracker.AMMAN).toInstant();
    }

    /** Around a usual posting time Gold asks every 5 minutes, until a post made in that stretch is in. */
    @Test
    void asksOftenAroundThePostingTimesUntilThePostIsIn() {
        Tracker t = watching();
        Instant yesterdayEvening = amman("2026-11-17T17:00:49");
        assertEquals(FIVE_MINUTES, t.interval(amman("2026-11-18T09:56:00"), yesterdayEvening, false));
        assertEquals(FIVE_MINUTES, t.interval(amman("2026-11-18T11:10:00"), yesterdayEvening, false));
        // The morning post is in: back to every 2 hours until the evening.
        assertEquals(TWO_HOURS, t.interval(amman("2026-11-18T10:07:00"), amman("2026-11-18T10:02:10"), false));
        assertEquals(FIVE_MINUTES, t.interval(amman("2026-11-18T16:58:00"), amman("2026-11-18T10:02:10"), false));
        // Outside the stretches, and at night, every 2 hours as before.
        assertEquals(TWO_HOURS, t.interval(amman("2026-11-18T09:50:00"), yesterdayEvening, false));
        assertEquals(TWO_HOURS, t.interval(amman("2026-11-18T11:20:00"), yesterdayEvening, false));
        assertEquals(TWO_HOURS, t.interval(amman("2026-11-18T03:00:00"), yesterdayEvening, false));
    }

    /** A failed check (Facebook's login page, say) keeps the 2-hour pace, so a blocked page is not asked again and again. */
    @Test
    void neverHurriesAfterAFailedCheck() {
        assertEquals(TWO_HOURS, watching().interval(amman("2026-11-18T10:05:00"), amman("2026-11-17T17:00:49"), true));
    }

    /** Without posting times it is the day or night pace alone, as before. */
    @Test
    void keepsThePaceWithoutPostingTimes() {
        assertEquals(TWO_HOURS, every(TWO_HOURS, TWO_HOURS).interval(amman("2026-11-18T10:05:00"), Instant.EPOCH, false));
    }

    /** With a check every 2 hours, the time between two good checks must never read as out of date. */
    @Test
    void waitsForTwoMissedChecksBeforeWarning() {
        assertEquals(Duration.ofHours(5), every(Duration.ofHours(2), Duration.ofHours(2)).staleAfter());
    }

    /** Day and night can differ; the longer of the two decides. */
    @Test
    void followsTheLongerInterval() {
        assertEquals(Duration.ofHours(5), every(Duration.ofMinutes(30), Duration.ofHours(2)).staleAfter());
        assertEquals(Duration.ofMinutes(120), every(Duration.ofMinutes(30), Duration.ofMinutes(30)).staleAfter());
    }
}
