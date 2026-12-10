package io.linuxutils.dashboard.api;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Adjacent observations from one counter identity, using the same monotonic clock. */
public final class CounterSeries {
    private CounterSeries() {}

    /** Missing readings break coverage. Counter reset/wrap never becomes negative traffic. */
    public record Point(long timestampNanos, Long value) {
        public Point {
            if (value != null && value < 0) throw new IllegalArgumentException("Negative counter");
        }
    }

    public record RateResult(Double rate, boolean resetDetected, boolean gapDetected, int samples) {}
    public record TotalResult(Double bytes, boolean incomplete, int usedSamples, int totalSamples) {}

    /** One result per adjacent interval; no sorting, interpolation or bridging missing samples. */
    public static List<RateResult> rates(List<Point> points) {
        Objects.requireNonNull(points);
        List<RateResult> result = new ArrayList<>();
        for (int i = 1; i < points.size(); i++) {
            Segment segment = segment(points.get(i - 1), points.get(i));
            Double rate = segment.valid()
                    ? TelemetryMath.counterRate(points.get(i - 1).value(), points.get(i).value(),
                            segment.elapsed()).orElseThrow() : null;
            result.add(new RateResult(rate, segment.reset(), !segment.valid(), segment.valid() ? 1 : 0));
        }
        return List.copyOf(result);
    }

    /** Complete total only: add counter deltas once, never add rates or multiply by window duration. */
    public static TotalResult total(List<Point> points) {
        Objects.requireNonNull(points);
        BigInteger sum = BigInteger.ZERO;
        int used = 0;
        boolean incomplete = points.size() < 2;
        for (int i = 1; i < points.size(); i++) {
            Segment segment = segment(points.get(i - 1), points.get(i));
            if (segment.valid()) {
                sum = sum.add(BigInteger.valueOf(segment.delta()));
                used++;
            } else {
                incomplete = true;
            }
        }
        return new TotalResult(incomplete ? null : sum.doubleValue(), incomplete, used, points.size());
    }

    private static Segment segment(Point before, Point after) {
        Objects.requireNonNull(before);
        Objects.requireNonNull(after);
        boolean reset = before.value() != null && after.value() != null && after.value() < before.value();
        long elapsed;
        try {
            elapsed = Math.subtractExact(after.timestampNanos(), before.timestampNanos());
        } catch (ArithmeticException overflow) {
            return new Segment(false, reset, 0, 0);
        }
        if (before.value() == null || after.value() == null || reset || elapsed <= 0)
            return new Segment(false, reset, 0, 0);
        return new Segment(true, false, after.value() - before.value(), elapsed);
    }

    private record Segment(boolean valid, boolean reset, long delta, long elapsed) {}
}
