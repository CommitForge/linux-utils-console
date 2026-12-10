package io.linuxutils.dashboard.app;

import io.linuxutils.dashboard.api.Capability;
import io.linuxutils.dashboard.api.HostCompatibility;
import io.linuxutils.dashboard.api.OperationSpec;
import io.linuxutils.dashboard.api.PluginContributions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only plugin inventory endpoints. The host reports what each provider
 * contributed and whether it is compatible; nothing here installs or removes
 * providers at runtime.
 */
@RestController
@RequestMapping("/api/plugins")
public class PluginController {

    private final PluginRegistry registry;

    public PluginController(PluginRegistry registry) {
        this.registry = registry;
    }

    /** Compatibility evidence for every loaded plugin, including refused ones. */
    @GetMapping("/compatibility")
    public List<HostCompatibility> compatibility() {
        return registry.compatibility();
    }

    /** Per-plugin contributions: capabilities and operation specs. */
    @GetMapping("/contributions")
    public Map<String, PluginContributions> contributions() {
        Map<String, PluginContributions> result = new LinkedHashMap<>();
        for (String pluginId : registry.pluginIds()) {
            result.put(pluginId, contributionsFor(pluginId));
        }
        return result;
    }

    /** All capabilities declared by registered providers, flat list. */
    @GetMapping("/capabilities")
    public List<Capability> capabilities() {
        return registry.allCapabilities();
    }

    /** All operations offered by registered providers, keyed by plugin id. */
    @GetMapping("/operations")
    public Map<String, List<OperationSpec>> operations() {
        return registry.allOperations();
    }

    private PluginContributions contributionsFor(String pluginId) {
        List<Capability> caps = registry.allCapabilities().stream()
                .filter(cap -> cap.id().startsWith(pluginId + "."))
                .toList();
        List<OperationSpec> ops = registry.allOperations()
                .getOrDefault(pluginId, List.of());
        return new PluginContributions(ops, List.of(), caps, List.of(), List.of());
    }
}