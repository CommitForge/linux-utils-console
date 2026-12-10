package io.linuxutils.dashboard.api;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CounterSeriesTest {
    private static CounterSeries.Point point(long second, Long value) {
        return new CounterSeries.Point(second * 1_000_000_000L, value);
    }

    @Test void unequalIntervalsSumBytesRatherThanRates() {
        var points = List.of(point(0, 100L), point(1, 300L), point(3, 500L));
        assertEquals(400.0, CounterSeries.total(points).bytes());
        assertFalse(CounterSeries.total(points).incomplete());
        var rates = CounterSeries.rates(points);
        assertEquals(200.0, rates.get(0).rate());
        assertEquals(100.0, rates.get(1).rate());
        assertTrue(rates.stream().noneMatch(r -> r.resetDetected() || r.gapDetected()));
    }

    @Test void resetSkipsOnlyAffectedRateAndMakesTotalUnknown() {
        var points = List.of(point(0, 100L), point(1, 200L), point(2, 20L), point(3, 50L));
        var rates = CounterSeries.rates(points);
        assertTrue(rates.get(1).resetDetected());
        assertNull(rates.get(1).rate());
        assertEquals(30.0, rates.get(2).rate());
        assertFalse(rates.get(2).resetDetected());
        assertNull(CounterSeries.total(points).bytes());
        assertEquals(2, CounterSeries.total(points).usedSamples());
    }

    @Test void missingReadingIsNeverBridged() {
        var points = List.of(point(0, 100L), point(1, null), point(2, 300L), point(3, 400L));
        var rates = CounterSeries.rates(points);
        assertNull(rates.get(0).rate());
        assertNull(rates.get(1).rate());
        assertEquals(100.0, rates.get(2).rate());
        assertNull(CounterSeries.total(points).bytes());
        assertTrue(CounterSeries.total(points).incomplete());
    }

    @Test void duplicateAndBackwardTimesDoNotInventRates() {
        for (long second : new long[]{0, -1}) {
            var points = List.of(point(0, 100L), point(second, 200L));
            assertNull(CounterSeries.rates(points).get(0).rate());
            assertNull(CounterSeries.total(points).bytes());
        }
    }

    @Test void emptyOrSingleObservationCannotProveZeroTraffic() {
        assertNull(CounterSeries.total(List.of()).bytes());
        assertNull(CounterSeries.total(List.of(point(0, 0L))).bytes());
        assertTrue(CounterSeries.rates(List.of(point(0, 0L))).isEmpty());
        assertEquals(0.0, CounterSeries.total(List.of(point(0, 100L), point(1, 100L))).bytes());
    }

    @Test void nanoTimeOriginMayBeNegative() {
        assertEquals(200.0, CounterSeries.total(List.of(point(-3, 100L), point(-1, 300L))).bytes());
    }

    @Test void elapsedTimeOverflowIsUnknown() {
        var points = List.of(new CounterSeries.Point(Long.MIN_VALUE, 0L),
                new CounterSeries.Point(Long.MAX_VALUE, 100L));
        assertNull(CounterSeries.total(points).bytes());
        assertNull(CounterSeries.rates(points).get(0).rate());
    }

    @Test void negativeCountersAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> point(0, -1L));
    }
}
