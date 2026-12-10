package io.linuxutils.dashboard.app;

import io.linuxutils.dashboard.api.CumulativeMath;
import io.linuxutils.dashboard.api.MetricSample;
import io.linuxutils.dashboard.api.RingBuffer;
import io.linuxutils.dashboard.api.DashboardPlugin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Collects metric samples from registered providers, retains them in bounded ring
 * buffers, and computes on-demand summaries over caller-supplied windows. Missing
 * readings are never fabricated as zero; a provider that throws is reported, not
 * silently swallowed.
 */
@Service
public class TelemetryService {

    private final PluginRegistry registry;
    private final SseController sse;
    private final Map<String, RingBuffer.Window> buffers = new ConcurrentHashMap<>();
    private final Map<String, DashboardPlugin.MetricSource> sources = new ConcurrentHashMap<>();
    private final Map<String, String> sourceLabels = new ConcurrentHashMap<>();
    private final Map<String, MetricSample.Unit> sourceUnits = new ConcurrentHashMap<>();
    private final int retentionSamples;
    private final Duration maximumAge;

    @Autowired
    public TelemetryService(PluginRegistry registry, SseController sse,
            @Value("${dashboard.telemetry.retention-samples:120}") int retentionSamples,
            @Value("${dashboard.telemetry.maximum-age:PT5M}") Duration maximumAge) {
        this.registry = Objects.requireNonNull(registry);
        this.sse = sse;
        if (retentionSamples <= 0) throw new IllegalArgumentException("Positive retention required");
        this.retentionSamples = retentionSamples;
        this.maximumAge = Objects.requireNonNull(maximumAge);
        initializeSources();
    }

    public TelemetryService(PluginRegistry registry, SseController sse) {
        this(registry, sse, 120, Duration.ofMinutes(5));
    }

    /** Discovers metric sources from registered plugins and allocates bounded buffers. */
    private void initializeSources() {
        for (String pluginId : registry.pluginIds()) {
            DashboardPlugin plugin = registry.plugin(pluginId);
            if (plugin == null) continue;
            for (DashboardPlugin.MetricSource source : plugin.metricSources()) {
                sources.put(source.id(), source);
                buffers.computeIfAbsent(source.id(), id -> new RingBuffer.Window(retentionSamples));
            }
        }
    }

    /**
     * Records one sample for a source. The buffer is bounded; the oldest sample is
     * dropped when full. A sample in STALE state is aged out by maximumAge before
     * storage so the UI never shows a stale value as live. New samples are pushed to
     * connected SSE clients.
     */
    public void record(String sourceId, MetricSample sample) {
        Objects.requireNonNull(sample);
        RingBuffer.Window window = buffers.computeIfAbsent(sourceId,
                id -> new RingBuffer.Window(retentionSamples));
        MetricSample aged = sample.staleAt(Instant.now(), maximumAge);
        window.add(aged);
        if (sse != null) {
            sse.broadcast(sourceId, samples(sourceId));
        }
    }

    /** Oldest-to-newest retained samples for one source; empty when none retained. */
    public List<MetricSample> samples(String sourceId) {
        RingBuffer.Window window = buffers.get(sourceId);
        if (window == null) return List.of();
        @SuppressWarnings("unchecked")
        List<MetricSample> snapshot = (List<MetricSample>) (List<?>) window.snapshot();
        return snapshot;
    }

    /**
     * Computes a bounded-window summary for one source using the API math layer.
     * The window is caller-supplied; the host does not invent a window.
     */
    public CumulativeMath.Summary summarize(String sourceId, CumulativeMath.Window window) {
        Objects.requireNonNull(window);
        List<MetricSample> samples = samples(sourceId);
        String label = sourceLabels.getOrDefault(sourceId, sourceId);
        MetricSample.Unit unit = sourceUnits.get(sourceId);
        return CumulativeMath.summarize(sourceId, label, unit, samples, window);
    }

    /** Registers a source's display metadata so summaries carry the right label/unit. */
    public void registerSource(String sourceId, String label, MetricSample.Unit unit) {
        sourceLabels.put(sourceId, label);
        sourceUnits.put(sourceId, unit);
        buffers.computeIfAbsent(sourceId, id -> new RingBuffer.Window(retentionSamples));
    }

    /** Number of retained samples per source; used by the diagnostics export. */
    public Map<String, Integer> retentionCounts() {
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        buffers.forEach((id, window) -> counts.put(id, window.size()));
        return counts;
    }

    /** Polls all registered metric sources on a fixed schedule; failures are reported, not hidden. */
    @Scheduled(fixedDelayString = "${dashboard.telemetry.poll-ms:5000}")
    public void pollSources() {
        Instant now = Instant.now();
        for (Map.Entry<String, DashboardPlugin.MetricSource> entry : sources.entrySet()) {
            String sourceId = entry.getKey();
            try {
                List<MetricSample> collected = entry.getValue().collect(now);
                for (MetricSample sample : collected) {
                    record(sourceId, sample);
                }
            } catch (Exception exception) {
                // A throwing source is recorded as an error sample, not silently swallowed.
                record(sourceId, new MetricSample(sourceId, "Collection failed",
                        MetricSample.Unit.COUNT, null, MetricSample.State.ERROR,
                        MetricSample.Scope.UNKNOWN, now, exception.getClass().getSimpleName()));
            }
        }
    }
}