package io.linuxutils.dashboard.app;

import io.linuxutils.dashboard.api.CumulativeMath;
import io.linuxutils.dashboard.api.MetricSample;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Read-only telemetry endpoints. Samples are retained in bounded ring buffers;
 * window summaries are computed on demand from actual observed samples. An empty
 * window yields no statistics rather than a fabricated zero.
 */
@RestController
@RequestMapping("/api/metrics")
public class MetricsController {

    private final TelemetryService telemetry;

    public MetricsController(TelemetryService telemetry) {
        this.telemetry = telemetry;
    }

    /** All retained source ids with their current sample counts. */
    @GetMapping("/sources")
    public Map<String, Integer> sources() {
        return telemetry.retentionCounts();
    }

    /** Retained samples for one source, oldest first; empty when none retained. */
    @GetMapping("/samples/{sourceId}")
    public List<MetricSample> samples(@PathVariable("sourceId") String sourceId) {
        return telemetry.samples(sourceId);
    }

    /**
     * Bounded-window summary for one source. Window bounds are caller-supplied
     * epoch seconds; the host does not invent a window.
     */
    @GetMapping("/summary/{sourceId}")
    public CumulativeMath.Summary summarize(@PathVariable("sourceId") String sourceId,
                                            @RequestParam("start") double start,
                                            @RequestParam("end") double end) {
        return telemetry.summarize(sourceId, new CumulativeMath.Window(start, end));
    }
}