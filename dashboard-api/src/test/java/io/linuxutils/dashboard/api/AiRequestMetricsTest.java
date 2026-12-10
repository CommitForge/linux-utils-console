package io.linuxutils.dashboard.api;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AiRequestMetricsTest {
    private static AiRequestMetrics observed(Long promptNanos, Long generationNanos) {
        return new AiRequestMetrics("request-1", "fixture-model", AiRequestMetrics.Outcome.COMPLETED,
                200L, 100L, 300L, 500.0, 20_000.0, null, null, promptNanos, generationNanos);
    }

    @Test void throughputUsesProviderEvaluationTime() {
        var value = observed(1_000_000_000L, 2_000_000_000L);
        assertEquals(50.0, value.tokensPerSecond());
        assertEquals(200.0, value.inputTokensPerSecond());
        assertEquals(20.0, value.totalSeconds());
        assertEquals(0.5, value.firstTokenSeconds());
    }

    @Test void wallTimeIsNeverUsedAsMissingEvaluationFallback() {
        assertNull(observed(null, null).tokensPerSecond());
        assertNull(observed(null, null).inputTokensPerSecond());
        assertNull(observed(0L, 0L).tokensPerSecond());
    }

    @Test void completedRequestMayLackAllTelemetry() {
        var value = new AiRequestMetrics("request-1", "fixture-model", AiRequestMetrics.Outcome.COMPLETED,
                null, null, null, null, null, null, null);
        assertNull(value.tokensPerSecond());
        assertNull(value.totalSeconds());
        assertEquals(AiRequestMetrics.Outcome.COMPLETED, value.outcome());
    }

    @Test void cancellationDoesNotFabricateMissingTimestamp() {
        var value = new AiRequestMetrics("request-1", "fixture-model", AiRequestMetrics.Outcome.CANCELLED,
                null, null, null, null, null, null, null);
        assertNull(value.cancelledAtMillis());
        assertNull(value.tokensPerSecond());
    }

    @Test void malformedTimingsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> observed(-1L, 1L));
        assertThrows(IllegalArgumentException.class, () -> new AiRequestMetrics("request-1", "fixture-model",
                AiRequestMetrics.Outcome.COMPLETED, null, null, null, 2.0, 1.0, null, null));
        for (double duration : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -1}) {
            assertThrows(IllegalArgumentException.class, () -> new AiRequestMetrics("request-1", "fixture-model",
                    AiRequestMetrics.Outcome.UNKNOWN, null, null, null, null, duration, null, null));
        }
    }

    @Test void inconsistentOrOverflowingTokenCountsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new AiRequestMetrics("request-1", "fixture-model",
                AiRequestMetrics.Outcome.UNKNOWN, 10L, 20L, 31L, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new AiRequestMetrics("request-1", "fixture-model",
                AiRequestMetrics.Outcome.UNKNOWN, Long.MAX_VALUE, 1L, Long.MIN_VALUE, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new AiRequestMetrics("request-1", "fixture-model",
                AiRequestMetrics.Outcome.UNKNOWN, null, null, -1L, null, null, null, null));
    }

    @Test void observedZeroOutputIsDistinctFromMissingOutput() {
        var value = new AiRequestMetrics("request-1", "fixture-model", AiRequestMetrics.Outcome.COMPLETED,
                null, 0L, null, null, null, null, null, null, 1_000_000_000L);
        assertEquals(0.0, value.tokensPerSecond());
    }
}
