package io.linuxutils.dashboard.api;

import java.time.Instant;
import java.util.Objects;

/** An observation, including its scope/provenance; missing data never becomes fabricated zero. */
public record MetricSample(String id, String label, Unit unit, Double value,
                           State state, Scope scope, Instant observedAt, String source) {
    public enum State { AVAILABLE, STALE, UNAVAILABLE, ERROR }
    public enum Scope { HOST, CONTAINER, PROCESS, UNKNOWN }
    public enum Unit { PERCENT, BYTES, BYTES_PER_SECOND, CELSIUS, RPM, TOKENS,
                       TOKENS_PER_SECOND, MILLISECONDS, FRAMES_PER_SECOND, WATTS,
                       WATT_HOURS, COUNT, OPERATIONS_PER_SECOND, LOAD }
    public MetricSample {
        id = identifier(id);
        label = text(label, 80);
        source = text(source, 120);
        Objects.requireNonNull(unit); Objects.requireNonNull(state);
        Objects.requireNonNull(scope); Objects.requireNonNull(observedAt);
        if (value != null && !Double.isFinite(value)) throw new IllegalArgumentException("Non-finite metric");
        if (state == State.AVAILABLE && value == null) throw new IllegalArgumentException("Available requires a measured value");
        if ((state == State.UNAVAILABLE || state == State.ERROR) && value != null)
            throw new IllegalArgumentException("Unavailable/error must not fabricate a numeric measurement");
    }
    public MetricSample staleAt(Instant now, java.time.Duration maximumAge) {
        Objects.requireNonNull(now); Objects.requireNonNull(maximumAge);
        if (maximumAge.isNegative() || maximumAge.isZero()) throw new IllegalArgumentException("Positive maximum age required");
        if (state != State.AVAILABLE || !observedAt.isBefore(now.minus(maximumAge))) return this;
        return new MetricSample(id, label, unit, value, State.STALE, scope, observedAt, source);
    }
    /**
     * Namespaced lowercase identifier, e.g. {@code linux-utils.files.cat-by-round}.
     * Exposed so contract records in other modules share one validation rule.
     */
    public static String identifier(String value) {
        if (value == null || value.length() > 120
                || !value.matches("[a-z][a-z0-9]*(?:[.-][a-z0-9]+)+")) {
            throw new IllegalArgumentException("Namespaced lowercase identifier required");
        }
        return value;
    }

    /** Bounded, control-character-free display text. */
    public static String text(String value, int max) {
        if (value == null || value.isBlank() || value.length() > max
                || value.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid bounded display text");
        }
        return value;
    }

    /** Whether this sample carries a measured value. */
    public boolean hasValue() {
        return value != null;
    }

    /** Epoch nanoseconds of the observation, for window arithmetic. */
    public long timestamp() {
        return observedAt.getEpochSecond() * 1_000_000_000L
                + observedAt.getNano();
    }

    /** Seconds elapsed since the Unix epoch; the wire contract for windowing. */
    public double relativeSeconds() {
        return timestamp() / 1_000_000_000.0;
    }
}
