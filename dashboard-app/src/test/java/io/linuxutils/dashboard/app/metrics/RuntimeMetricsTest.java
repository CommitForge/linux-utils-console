package io.linuxutils.dashboard.app.metrics;
import static org.junit.jupiter.api.Assertions.*;
import io.linuxutils.dashboard.api.MetricSample;
import java.time.Instant;
import org.junit.jupiter.api.Test;
class RuntimeMetricsTest {
    private final Instant at=Instant.parse("2026-01-01T00:00:00Z");
    @Test void measuredZeroIsValid(){var s=RuntimeMetrics.observation(0,at);assertEquals(0d,s.value());assertEquals(MetricSample.State.AVAILABLE,s.state());}
    @Test void negativeObservationRemainsUnavailable(){var s=RuntimeMetrics.observation(-1,at);assertNull(s.value());assertEquals(MetricSample.State.UNAVAILABLE,s.state());}
    @Test void processScopeAndBytesArePreserved(){var s=RuntimeMetrics.observation(512,at);assertEquals(512d,s.value());assertEquals(MetricSample.Scope.PROCESS,s.scope());assertEquals(MetricSample.Unit.BYTES,s.unit());assertEquals(at,s.observedAt());}
}
