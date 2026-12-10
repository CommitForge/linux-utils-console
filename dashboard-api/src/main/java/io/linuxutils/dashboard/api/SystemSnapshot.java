package io.linuxutils.dashboard.api;

import java.util.List;
import java.util.Objects;

/**
 * One observed operating-system fact set: the shared evidence behind the system,
 * gaming and AI-vs-gaming views. The host collects it once per tick so charts do not
 * each spawn their own command; every panel reads the same immutable snapshot.
 */
public record SystemSnapshot(java.time.Instant observedAt,
                             List<MetricSample> metrics,
                             List<SensorReading> sensors,
                             List<CounterSeries.Point> networkBytes,
                             List<CounterSeries.Point> diskBytes,
                             List<CounterSeries.Point> diskOperations,
                             String compatibilityNote) {

    public SystemSnapshot {
        Objects.requireNonNull(observedAt);
        metrics = List.copyOf(metrics);
        sensors = List.copyOf(sensors);
        networkBytes = List.copyOf(networkBytes);
        diskBytes = List.copyOf(diskBytes);
        diskOperations = List.copyOf(diskOperations);
        compatibilityNote = Display.optionalText(compatibilityNote, 200);
    }

    public boolean isEmpty() {
        return metrics.isEmpty() && sensors.isEmpty()
                && networkBytes.isEmpty() && diskBytes.isEmpty() && diskOperations.isEmpty();
    }

    /** Metrics of a declared unit, preserving collection order. */
    public List<MetricSample> metrics(MetricSample.Unit unit) {
        return metrics.stream().filter(metric -> metric.unit() == unit).toList();
    }

    /** Temperature sensors only, so a fan-only host does not break the temperature graph. */
    public List<SensorReading> temperatures() {
        return sensors.stream().filter(sensor -> sensor.channel() == SensorReading.Channel.TEMPERATURE)
                .toList();
    }

    /** Fan tachometer readings only. */
    public List<SensorReading> fans() {
        return sensors.stream().filter(sensor -> sensor.channel() == SensorReading.Channel.FAN_RPM)
                .toList();
    }

    /** A snapshot with no evidence is explicitly unknown, never zeroed. */
    public static SystemSnapshot unknown(java.time.Instant at, String note) {
        return new SystemSnapshot(at, List.of(), List.of(), List.of(), List.of(), List.of(), note);
    }
}