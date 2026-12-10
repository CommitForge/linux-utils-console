package io.linuxutils.dashboard.app;

import io.linuxutils.dashboard.api.Capability;
import io.linuxutils.dashboard.api.DashboardPlugin;
import io.linuxutils.dashboard.api.HostCompatibility;
import io.linuxutils.dashboard.api.OperationSpec;
import io.linuxutils.dashboard.api.PluginContributions;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Registry of installed providers. It enforces the API major gate, rejects duplicate
 * ids, and keeps contributions separate per plugin so one bad provider cannot corrupt
 * another. A plugin that fails compatibility is reported, not silently dropped.
 *
 * <p>Activation is explicitly allowlisted at the host (see {@link PluginActivation});
 * the registry records the activation decision for each discovered plugin so the
 * diagnostics export can distinguish "activated", "refused by policy" and
 * "allowlisted but never discovered".
 */
public final class PluginRegistry {

    private final Map<String, DashboardPlugin> plugins = new LinkedHashMap<>();
    private final Map<String, List<Capability>> capabilities = new LinkedHashMap<>();
    private final Map<String, List<OperationSpec>> operations = new LinkedHashMap<>();
    private final Map<String, HostCompatibility> compatibilityReport = new LinkedHashMap<>();
    private final Map<String, String> activationReport = new LinkedHashMap<>();
    private final int expectedApiMajor;

    public PluginRegistry(int expectedApiMajor) {
        if (expectedApiMajor <= 0) throw new IllegalArgumentException("Positive API major required");
        this.expectedApiMajor = expectedApiMajor;
    }

    /**
     * Registers one plugin. Incompatible providers are refused with an explicit reason
     * so the host startup report and diagnostics export can state what is missing.
     *
     * @return the registered plugin, or empty when refused
     */
    public synchronized Optional<DashboardPlugin> register(DashboardPlugin plugin) {
        Objects.requireNonNull(plugin);
        DashboardPlugin.Descriptor descriptor = plugin.descriptor();
        if (plugins.containsKey(descriptor.id())) {
            throw new IllegalArgumentException("Duplicate plugin id: " + descriptor.id());
        }
        if (descriptor.apiMajor() != expectedApiMajor) {
            capabilities.put(descriptor.id(), List.of(new Capability(
                    descriptor.id() + ".incompatible", descriptor.label() + " (incompatible)",
                    Capability.Category.DIAGNOSTICS, Capability.Availability.UNAVAILABLE,
                    "Provider API major " + descriptor.apiMajor() + " != host " + expectedApiMajor,
                    OperationSpec.Privilege.NONE)));
            compatibilityReport.put(descriptor.id(), HostCompatibility.incompatible(
                    descriptor.id(), descriptor.version(), descriptor.apiMajor(),
                    "Provider API major " + descriptor.apiMajor() + " != host " + expectedApiMajor));
            activationReport.put(descriptor.id(), "refused: incompatible API major");
            return Optional.empty();
        }
        PluginContributions contributions = plugin.contributions();
        plugins.put(descriptor.id(), plugin);
        capabilities.put(descriptor.id(), contributions.capabilities());
        operations.put(descriptor.id(), contributions.operations());
        compatibilityReport.put(descriptor.id(), plugin.compatibility());
        activationReport.put(descriptor.id(), "activated");
        return Optional.of(plugin);
    }

    /** Records an explicit activation-policy refusal (not allowlisted) for a discovered plugin. */
    public synchronized void recordRefused(String pluginId, String reason) {
        activationReport.put(pluginId, "refused: " + reason);
    }

    /** Activation decision per discovered plugin id, for the diagnostics export. */
    public synchronized Map<String, String> activationDecisions() {
        return Map.copyOf(activationReport);
    }

    /** Registered plugin ids, in registration order. */
    public synchronized List<String> pluginIds() {
        return List.copyOf(plugins.keySet());
    }

    /** Looks up one registered plugin by id; null when not registered. */
    public synchronized DashboardPlugin plugin(String pluginId) {
        return plugins.get(pluginId);
    }

    /** All declared capabilities across registered providers. */
    public synchronized List<Capability> allCapabilities() {
        List<Capability> all = new ArrayList<>();
        capabilities.values().forEach(all::addAll);
        return List.copyOf(all);
    }

    /** All operations offered by registered providers, keyed by plugin id. */
    public synchronized Map<String, List<OperationSpec>> allOperations() {
        Map<String, List<OperationSpec>> copy = new LinkedHashMap<>();
        operations.forEach((id, specs) -> copy.put(id, List.copyOf(specs)));
        return Map.copyOf(copy);
    }

    /** Looks up one operation by its globally unique id. */
    public synchronized Optional<OperationSpec> operation(String operationId) {
        return allOperations().values().stream()
                .flatMap(List::stream)
                .filter(spec -> spec.id().equals(operationId))
                .findFirst();
    }

    /** Compatibility evidence for every loaded plugin, including refused ones. */
    public synchronized List<HostCompatibility> compatibility() {
        return List.copyOf(compatibilityReport.values());
    }

    public synchronized int size() {
        return plugins.size();
    }
}