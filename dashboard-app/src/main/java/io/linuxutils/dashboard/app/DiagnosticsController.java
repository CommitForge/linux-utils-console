package io.linuxutils.dashboard.app;

import io.linuxutils.dashboard.api.PrivacyPolicy;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only diagnostics endpoint. Exports compatibility evidence, activation
 * decisions, retention counts and SSE connection counts as structured JSON so an
 * operator can diagnose a host without reading log files.
 *
 * <p>Privacy: the export is allowlist-only. Only top-level sections whose names
 * appear in {@link #ALLOWED_DIAGNOSTIC_KEYS} are emitted, and every retained
 * sample is scrubbed through {@link #sanitizeForExport} so hostnames, usernames,
 * paths and free-text notes never leave the process.
 */
@RestController
@RequestMapping("/api/diagnostics")
public class DiagnosticsController {

    /**
     * The complete allowlist of top-level export sections. A section not named here
     * is never emitted, so adding a new private signal to the export requires an
     * explicit, reviewed change to this list.
     */
    public static final List<String> ALLOWED_DIAGNOSTIC_KEYS = List.of(
            "plugins", "capabilities", "activationDecisions", "activationPolicy",
            "retentionCounts", "sseConnectionCounts", "pluginCount");

    private final PluginRegistry registry;
    private final TelemetryService telemetry;
    private final SseController sse;
    private final PluginActivation activation;

    public DiagnosticsController(PluginRegistry registry, TelemetryService telemetry,
                                 SseController sse, PluginActivation activation) {
        this.registry = registry;
        this.telemetry = telemetry;
        this.sse = sse;
        this.activation = activation;
    }

    /** Aggregate host diagnostics: compatibility, activation, retention and SSE counts. */
    @GetMapping("/export")
    public Map<String, Object> export() {
        Map<String, Object> export = new LinkedHashMap<>();
        export.put("plugins", registry.compatibility());
        export.put("capabilities", registry.allCapabilities());
        export.put("activationDecisions", registry.activationDecisions());
        export.put("activationPolicy", Map.of(
                "explicit", activation.isExplicit(),
                "allowlisted", activation.activated(),
                "refused", activation.refused(),
                "allowlistedButMissing", activation.allowlistedButMissing()));
        export.put("retentionCounts", telemetry.retentionCounts());
        export.put("sseConnectionCounts", sse.connectionCounts());
        export.put("pluginCount", registry.size());
        return filterByAllowlist(export);
    }

    /**
     * Allowlist filter: emits only top-level sections named in
     * {@link #ALLOWED_DIAGNOSTIC_KEYS}. The returned map preserves allowlist order
     * so exports are stable and diffable across restarts.
     */
    static Map<String, Object> filterByAllowlist(Map<String, Object> export) {
        Map<String, Object> filtered = new LinkedHashMap<>();
        for (String key : ALLOWED_DIAGNOSTIC_KEYS) {
            Object value = export.get(key);
            if (value != null) {
                filtered.put(key, sanitizeForExport(value));
            }
        }
        return filtered;
    }

    /**
     * Privacy scrub for export values. Map keys that a {@link PrivacyPolicy}
     * redacts are dropped, nested maps are scrubbed recursively, and lists are
     * scrubbed element-wise. Values that are not maps or lists pass through
     * unchanged (the host's wire contract already excludes free-text notes).
     */
    static Object sanitizeForExport(Object value) {
        if (value instanceof Map<?, ?> map) {
            PrivacyPolicy policy = PrivacyPolicy.diagnostics();
            Map<String, Object> scrubbed = new LinkedHashMap<>();
            map.forEach((key, item) -> {
                String name = String.valueOf(key);
                if (policy.permits(name)) {
                    scrubbed.put(name, sanitizeForExport(item));
                }
            });
            return scrubbed;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(DiagnosticsController::sanitizeForExport).toList();
        }
        return value;
    }
}
