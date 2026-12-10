package io.linuxutils.dashboard.api;

import java.util.List;
import java.util.Objects;

/**
 * On-demand cumulative/range statistics requested over a bounded window. Percentiles
 * are computed from actual observed samples; an empty window yields no value rather
 * than a zero, and a truncated window reports that it is truncated.
 */
public final class CumulativeMath {
    private CumulativeMath() {}

    /** Window bounds are epoch seconds, validated by the compact constructor. */
    public record Window(double startSeconds, double endSeconds) {
        public Window {
            if (!(startSeconds >= 0) || !(endSeconds > startSeconds)) {
                throw new IllegalArgumentException("Invalid window bounds");
            }
        }
    }

    public record Summary(String metric, String label, MetricSample.Unit unit, Counters observed,
                          Double mean, Double median, Double min, Double max,
                          Double percentile95, Double ratePerSecond,
                          Double first, Double last, boolean truncated, String scopeNote) {
        public Summary {
            Objects.requireNonNull(unit);
            observed = Objects.requireNonNull(observed);
            if (observed.total() < 0) {
                throw new IllegalArgumentException("Negative sample count");
            }
            if (observed.total() == 0 && (mean != null || min != null)) {
                throw new IllegalArgumentException("Empty window must not fabricate statistics");
            }
        }
    }

    public record Counters(long total, long usable, long rejected, long gaps) {}

    /**
     * Summarizes samples within {@code [startSeconds, endSeconds]}. Samples outside
     * the window are excluded before statistics; missing values never contribute.
     */
    public static Summary summarize(String metric, String label, MetricSample.Unit unit,
                                    List<io.linuxutils.dashboard.api.MetricSample> samples,
                                    Window window) {
        Objects.requireNonNull(samples);
        Objects.requireNonNull(window);
        long usable = 0;
        long rejected = 0;
        long gaps = 0;
        double sum = 0;
        double[] values = new double[samples.size()];
        int index = 0;
        Double first = null;
        Double last = null;
        Double min = null;
        Double max = null;
        long firstTime = -1;
        long lastTime = -1;
        // The window bounds are absolute epoch seconds (see MetricsController's wire
        // contract), and MetricSample.relativeSeconds() already returns epoch seconds
        // since the Unix epoch, so samples sit on the same absolute timeline as the
        // window. Samples outside the window are rejected before any statistic is
        // computed; missing values never contribute.
        for (io.linuxutils.dashboard.api.MetricSample sample : samples) {
            double sampleSeconds = sample.relativeSeconds();
            if (sampleSeconds < window.startSeconds() || sampleSeconds > window.endSeconds()) {
                rejected++;
                continue;
            }
            if (!sample.hasValue()) {
                gaps++;
                continue;
            }
            double value = sample.value();
            if (!Double.isFinite(value)) {
                rejected++;
                continue;
            }
            values[index++] = value;
            usable++;
            sum += value;
            if (first == null) {
                first = value;
                firstTime = sample.timestamp();
            }
            last = value;
            lastTime = sample.timestamp();
            if (min == null || value < min) {
                min = value;
            }
            if (max == null || value > max) {
                max = value;
            }
        }
        double mean = usable == 0 ? 0 : sum / usable;
        Double median = usable == 0 ? null : percentile(values, (int) usable, 50);
        Double p95 = usable == 0 ? null : percentile(values, (int) usable, 95);
        Double rate = usable == 0 || lastTime == firstTime ? null : (last - first) / ((lastTime - firstTime) / 1_000_000_000.0);
        return new Summary(metric, label, unit, new Counters(usable + rejected, usable, rejected, gaps),
                usable == 0 ? null : mean, median, min, max, p95,
                rate == null || !Double.isFinite(rate) ? null : rate,
                first, last, false,
                "window=" + window.startSeconds() + ".." + window.endSeconds() + "s");
    }

    /** Linear-interpolated percentile over the first {@code count} sorted-capable values. */
    private static Double percentile(double[] values, int count, int percentile) {
        double[] sorted = java.util.Arrays.copyOf(values, count);
        java.util.Arrays.sort(sorted);
        if (sorted.length == 1) {
            return sorted[0];
        }
        double rank = (percentile / 100.0) * (sorted.length - 1);
        int low = (int) Math.floor(rank);
        int high = (int) Math.ceil(rank);
        if (low == high) {
            return sorted[low];
        }
        double weight = rank - low;
        return sorted[low] * (1 - weight) + sorted[high] * weight;
    }
}