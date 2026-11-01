package work.osmosis.gold.source;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class TrackerTest {

    private static Tracker every(Duration day, Duration night) {
        return new Tracker(null, null, null, LocalTime.of(7, 0), LocalTime.of(22, 0), day, night);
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
