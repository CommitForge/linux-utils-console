package io.linuxutils.dashboard.example;

import io.linuxutils.dashboard.api.DashboardPlugin;
import io.linuxutils.dashboard.api.MetricSample;
import java.time.Instant;
import java.util.List;

/** Synthetic compatibility fixture. Its constant sample is explicitly not live telemetry. */
@io.linuxutils.dashboard.api.DashboardExtension("example.status")
public final class SyntheticStatusPlugin implements DashboardPlugin {
    @Override public Descriptor descriptor() {
        return new Descriptor("example.status", "Synthetic example", "0.1.0", API_MAJOR);
    }
    @Override public List<MetricSource> metricSources() {
        return List.of(new MetricSource() {
            @Override public String id() { return "example.status.samples"; }
            @Override public List<MetricSample> collect(Instant now) {
                return List.of(new MetricSample("example.status.samples", "Synthetic fixture sample",
                        MetricSample.Unit.COUNT, 1.0, MetricSample.State.AVAILABLE,
                        MetricSample.Scope.PROCESS, now, "Synthetic fixture; not live telemetry"));
            }
        });
    }
}
