package io.linuxutils.dashboard.api;

import java.util.Objects;

/** One provider observation. Missing telemetry remains unknown, even for completed requests. */
public record AiRequestMetrics(String requestId, String model, Outcome outcome,
        Long inputTokens, Long outputTokens, Long totalTokens,
        Double firstTokenMillis, Double totalMillis, Long cancelledAtMillis, String errorKind,
        Long promptEvaluationNanos, Long generationEvaluationNanos) {

    public enum Outcome { COMPLETED, CANCELLED, TIMED_OUT, REFUSED, FAILED, UNKNOWN }

    public AiRequestMetrics {
        requestId = MetricSample.identifier(requestId);
        model = MetricSample.text(model, 120);
        Objects.requireNonNull(outcome);
        if (errorKind != null) errorKind = MetricSample.text(errorKind, 60);
        nonnegative(inputTokens);
        nonnegative(outputTokens);
        nonnegative(totalTokens);
        nonnegative(promptEvaluationNanos);
        nonnegative(generationEvaluationNanos);
        finiteNonnegative(firstTokenMillis);
        finiteNonnegative(totalMillis);
        if (firstTokenMillis != null && totalMillis != null && firstTokenMillis > totalMillis)
            throw new IllegalArgumentException("First token occurs after request completion");
        if (totalTokens != null && inputTokens != null && outputTokens != null) {
            long sum;
            try { sum = Math.addExact(inputTokens, outputTokens); }
            catch (ArithmeticException overflow) { throw new IllegalArgumentException("Token total overflow", overflow); }
            if (totalTokens != sum) throw new IllegalArgumentException("Inconsistent token total");
        }
    }

    /** Prototype constructor: absence of provider evaluation durations means unknown throughput. */
    public AiRequestMetrics(String requestId, String model, Outcome outcome,
            Long inputTokens, Long outputTokens, Long totalTokens,
            Double firstTokenMillis, Double totalMillis, Long cancelledAtMillis, String errorKind) {
        this(requestId, model, outcome, inputTokens, outputTokens, totalTokens,
                firstTokenMillis, totalMillis, cancelledAtMillis, errorKind, null, null);
    }

    /** Generation throughput uses provider generation time, independently of total latency or TTFT. */
    public Double tokensPerSecond() {
        return TelemetryMath.tokensPerSecond(outputTokens, generationEvaluationNanos).stream()
                .boxed().findFirst().orElse(null);
    }

    public Double inputTokensPerSecond() {
        return TelemetryMath.tokensPerSecond(inputTokens, promptEvaluationNanos).stream()
                .boxed().findFirst().orElse(null);
    }

    public Double totalSeconds() { return totalMillis == null ? null : totalMillis / 1000; }
    public Double firstTokenSeconds() { return firstTokenMillis == null ? null : firstTokenMillis / 1000; }

    private static void nonnegative(Long value) {
        if (value != null && value < 0) throw new IllegalArgumentException("Negative observation");
    }
    private static void finiteNonnegative(Double value) {
        if (value != null && (!Double.isFinite(value) || value < 0))
            throw new IllegalArgumentException("Invalid duration");
    }
}
