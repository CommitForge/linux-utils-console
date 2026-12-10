package io.linuxutils.dashboard.api;

import java.util.OptionalDouble;
import java.util.OptionalLong;

/** Unit-safe calculations shared by all monitoring profiles. No collection or I/O. */
public final class TelemetryMath {
    private TelemetryMath() {}

    /** Counter samples must share source/device identity and use a monotonic clock. */
    public static OptionalDouble counterRate(long before, long after, long elapsedNanos) {
        if (before < 0 || after < before || elapsedNanos <= 0) return OptionalDouble.empty();
        return finite((after - before) / (elapsedNanos / 1_000_000_000.0));
    }

    /** Provider evaluation duration, not total HTTP/request wall time. Zero duration is unknown. */
    public static OptionalDouble tokensPerSecond(Long tokens, Long evaluationNanos) {
        if (tokens == null || tokens < 0 || evaluationNanos == null || evaluationNanos <= 0)
            return OptionalDouble.empty();
        return finite(tokens / (evaluationNanos / 1_000_000_000.0));
    }

    public static OptionalDouble nanosecondsToMilliseconds(Long nanos) {
        return nanos == null || nanos < 0 ? OptionalDouble.empty() : finite(nanos / 1_000_000.0);
    }

    /** Allocation is not occupancy; configured limit is intentionally not an occupancy fallback. */
    public record ContextWindow(Long configuredLimit, Long loadedAllocation, Long observedOccupancy) {
        public ContextWindow {
            positiveOrAbsent(configuredLimit, "configuredLimit");
            positiveOrAbsent(loadedAllocation, "loadedAllocation");
            if (observedOccupancy != null && observedOccupancy < 0)
                throw new IllegalArgumentException("Negative observed occupancy");
        }
        public OptionalLong remainingTokens() {
            return consistentOccupancy()
                    ? OptionalLong.of(loadedAllocation - observedOccupancy) : OptionalLong.empty();
        }
        public OptionalDouble usedPercent() {
            return consistentOccupancy()
                    ? finite(observedOccupancy * 100.0 / loadedAllocation) : OptionalDouble.empty();
        }
        private boolean consistentOccupancy() {
            return loadedAllocation != null && observedOccupancy != null && observedOccupancy <= loadedAllocation;
        }
    }

    private static void positiveOrAbsent(Long value, String name) {
        if (value != null && value <= 0) throw new IllegalArgumentException(name + " must be positive or unknown");
    }
    private static OptionalDouble finite(double value) {
        return Double.isFinite(value) ? OptionalDouble.of(value) : OptionalDouble.empty();
    }
}
