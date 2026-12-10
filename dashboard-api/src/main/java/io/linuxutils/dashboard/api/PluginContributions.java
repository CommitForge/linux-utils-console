package io.linuxutils.dashboard.api;

import java.util.List;
import java.util.Objects;

/**
 * What a plugin contributes. Every list is optional: a plugin is not required to
 * implement empty services. The host rejects duplicate/reserved identifiers and
 * unsupported required capabilities at startup.
 */
public record PluginContributions(List<OperationSpec> operations,
                                  List<MetricSourceDescriptor> metricDescriptors,
                                  List<Capability> capabilities,
                                  List<NavigationItem> navigation,
                                  List<ConfigSection> configSections) {

    public PluginContributions {
        operations = List.copyOf(operations);
        metricDescriptors = List.copyOf(metricDescriptors);
        capabilities = List.copyOf(capabilities);
        navigation = List.copyOf(navigation);
        configSections = List.copyOf(configSections);
        Objects.requireNonNull(operations);
    }

    public static PluginContributions empty() {
        return new PluginContributions(List.of(), List.of(), List.of(), List.of(), List.of());
    }

    /** Declares a metric a provider can supply, with its unit and retention semantics. */
    public record MetricSourceDescriptor(String id, String label, MetricSample.Unit unit,
                                         String reason, int maxSamples) {
        public MetricSourceDescriptor {
            id = FieldNames.identifier(id);
            label = Display.text(label, 80);
            Objects.requireNonNull(unit);
            reason = Display.optionalText(reason, 200);
            if (maxSamples <= 0) {
                throw new IllegalArgumentException("Positive sample bound required");
            }
        }
    }

    /** Declarative navigation entry; the browser renders metadata only. */
    public record NavigationItem(String id, String label, String pageId,
                                 Capability.Category category, int order) {
        public NavigationItem {
            id = FieldNames.identifier(id);
            label = Display.text(label, 60);
            pageId = FieldNames.identifier(pageId);
            Objects.requireNonNull(category);
        }
    }

    /** Grouped settings section; the host stores and version-checks values. */
    public record ConfigSection(String id, String label, List<ConfigField> fields,
                                boolean requiresRestart) {
        public ConfigSection {
            id = FieldNames.identifier(id);
            label = Display.text(label, 60);
            fields = List.copyOf(fields);
        }
    }

    public record ConfigField(String key, String label, OperationParameter.Type type,
                              OperationParameter.Bounds bounds, String defaultValue,
                              boolean secret) {
        public ConfigField {
            key = FieldNames.identifier(key);
            label = Display.text(label, 60);
            Objects.requireNonNull(type);
            Objects.requireNonNull(bounds);
        }
    }
}