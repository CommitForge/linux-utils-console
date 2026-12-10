package io.linuxutils.dashboard.api;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TelemetryTest {
    @Test void counterRateUsesSecondsAndRejectsResetOrInvalidTime() {
        assertEquals(2048.0, TelemetryMath.counterRate(1024, 5120, 2_000_000_000).orElseThrow());
        assertTrue(TelemetryMath.counterRate(5120, 1024, 2_000_000_000).isEmpty());
        assertTrue(TelemetryMath.counterRate(1, 2, 0).isEmpty());
        assertTrue(TelemetryMath.counterRate(-1, 2, 1).isEmpty());
        assertTrue(TelemetryMath.counterRate(1, 2, -1).isEmpty());
    }
    @Test void counterRateHandlesZeroActivityAndLargeCountersWithoutOverflow() {
        assertEquals(0.0, TelemetryMath.counterRate(42, 42, 1).orElseThrow());
        assertEquals(1.0, TelemetryMath.counterRate(Long.MAX_VALUE-1, Long.MAX_VALUE, 1_000_000_000).orElseThrow());
    }
    @Test void inferenceThroughputUsesProviderNanoseconds() {
        assertEquals(50.0, TelemetryMath.tokensPerSecond(100L, 2_000_000_000L).orElseThrow());
        assertEquals(2000.0, TelemetryMath.tokensPerSecond(2L, 1_000_000L).orElseThrow());
        assertEquals(0.0, TelemetryMath.tokensPerSecond(0L, 1L).orElseThrow());
        assertEquals(1234.5, TelemetryMath.nanosecondsToMilliseconds(1_234_500_000L).orElseThrow());
    }
    @Test void absentInvalidDurationsDoNotBecomeThroughputZero() {
        assertTrue(TelemetryMath.tokensPerSecond(100L, 0L).isEmpty());
        assertTrue(TelemetryMath.tokensPerSecond(null, 1L).isEmpty());
        assertTrue(TelemetryMath.tokensPerSecond(1L, null).isEmpty());
        assertTrue(TelemetryMath.tokensPerSecond(-1L, 1L).isEmpty());
        assertTrue(TelemetryMath.nanosecondsToMilliseconds(-1L).isEmpty());
    }
    @Test void loadedContextIsNotOccupancy() {
        var context = new TelemetryMath.ContextWindow(131072L, 65536L, null);
        assertTrue(context.remainingTokens().isEmpty()); assertTrue(context.usedPercent().isEmpty());
    }
    @Test void remainingContextUsesEffectiveAllocationOnlyWhenConsistent() {
        var context = new TelemetryMath.ContextWindow(131072L, 65536L, 32768L);
        assertEquals(50.0, context.usedPercent().orElseThrow());
        assertEquals(32768, context.remainingTokens().orElseThrow());
        assertTrue(new TelemetryMath.ContextWindow(65536L, null, 100L).usedPercent().isEmpty());
        assertTrue(new TelemetryMath.ContextWindow(65536L, 100L, 101L).remainingTokens().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new TelemetryMath.ContextWindow(0L, null, null));
    }
    MetricSample sample(Double value, MetricSample.State state) {
        return new MetricSample("system.cpu", "CPU load", MetricSample.Unit.PERCENT, value,
                state, MetricSample.Scope.HOST, Instant.parse("2026-01-01T00:00:00Z"), "synthetic fixture");
    }
    @Test void unavailableMetricsAreExplicitAndFinite() {
        assertNull(sample(null, MetricSample.State.UNAVAILABLE).value());
        assertThrows(IllegalArgumentException.class, () -> sample(0.0, MetricSample.State.UNAVAILABLE));
        assertThrows(IllegalArgumentException.class, () -> sample(null, MetricSample.State.AVAILABLE));
        assertThrows(IllegalArgumentException.class, () -> sample(Double.NaN, MetricSample.State.AVAILABLE));
        assertThrows(IllegalArgumentException.class, () -> sample(Double.POSITIVE_INFINITY, MetricSample.State.UNAVAILABLE));
    }
    @Test void freshnessPreservesTheOriginalMeasuredTimestampAndValue() {
        var sample = sample(42.0, MetricSample.State.AVAILABLE);
        var stale = sample.staleAt(sample.observedAt().plusSeconds(11), Duration.ofSeconds(10));
        assertEquals(MetricSample.State.STALE, stale.state());
        assertEquals(sample.observedAt(), stale.observedAt()); assertEquals(sample.value(), stale.value());
        assertSame(sample, sample.staleAt(sample.observedAt().plusSeconds(10), Duration.ofSeconds(10)));
    }
    @Test void pluginMajorCompatibilityIsExplicit() {
        new DashboardPlugin.Descriptor("example.status", "Status", "1.0", 1).requireCompatible();
        assertThrows(IllegalArgumentException.class, () -> new DashboardPlugin.Descriptor("example.status", "Status", "2.0", 2).requireCompatible());
        assertThrows(IllegalArgumentException.class, () -> new DashboardPlugin.Descriptor("path/escape", "Status", "1.0", 1));
    }
}
