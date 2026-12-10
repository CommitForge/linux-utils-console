package io.linuxutils.dashboard.app.metrics;

import io.linuxutils.dashboard.api.MetricSample;
import io.linuxutils.dashboard.app.TelemetryService;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Console-process memory, separate from the shared Linux host measurements. */
@Component
public final class RuntimeMetrics {
    private final TelemetryService telemetry;
    public RuntimeMetrics(TelemetryService telemetry) { this.telemetry=telemetry; }
    @Scheduled(fixedDelayString="${dashboard.telemetry.poll-ms:5000}")
    public void collect(){
        var sample=observation(ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed(),Instant.now());
        telemetry.registerSource(sample.id(),sample.label(),sample.unit());telemetry.record(sample.id(),sample);
    }
    static MetricSample observation(long heap,Instant at){
        return new MetricSample("runtime.heap.used","Console heap",MetricSample.Unit.BYTES,
            heap>=0?(double)heap:null,heap>=0?MetricSample.State.AVAILABLE:MetricSample.State.UNAVAILABLE,
            MetricSample.Scope.PROCESS,at,"JVM management API; dashboard process only");
    }
}
