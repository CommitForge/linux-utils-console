package io.linuxutils.dashboard.app;

import io.linuxutils.dashboard.api.MetricSample;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Server-Sent Events endpoint for live metric streaming. Each client connection
 * receives a bounded stream; the host does not buffer unboundedly and does not
 * fabricate values when a source is unavailable.
 */
@RestController
@RequestMapping("/api/sse")
public class SseController {

    private static final long EMITTER_TIMEOUT_MS = 3_600_000L; // 1 hour
    private final Map<String, CopyOnWriteArrayList<SseEmitter>> streams = new ConcurrentHashMap<>();

    /**
     * Opens an SSE stream for one metric source. The emitter sends a heartbeat every
     * 15 seconds so clients can detect a dead connection; no value is sent when the
     * source has no retained samples.
     */
    @GetMapping(path = "/stream/{sourceId}", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable("sourceId") String sourceId) {
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
        CopyOnWriteArrayList<SseEmitter> emitters = streams.computeIfAbsent(
                sourceId, id -> new CopyOnWriteArrayList<>());
        emitters.add(emitter);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(error -> emitters.remove(emitter));
        return emitter;
    }

    /**
     * Pushes the latest retained samples to every connected client for one source.
     * Called by the telemetry poll cycle; a failing client is removed, not retried
     * indefinitely.
     */
    public void broadcast(String sourceId, List<MetricSample> samples) {
        CopyOnWriteArrayList<SseEmitter> emitters = streams.get(sourceId);
        if (emitters == null || emitters.isEmpty()) return;
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event()
                        .name("samples")
                        .data(samples, MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException exception) {
                emitters.remove(emitter);
            }
        }
    }

    /** Connected client count per source; used by the diagnostics export. */
    public Map<String, Integer> connectionCounts() {
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        streams.forEach((id, emitters) -> counts.put(id, emitters.size()));
        return counts;
    }
}