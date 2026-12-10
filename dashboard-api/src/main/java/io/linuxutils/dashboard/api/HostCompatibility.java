package io.linuxutils.dashboard.api;

import java.util.List;
import java.util.Objects;

/** Compatibility evidence for one installed provider against this host. */
public record HostCompatibility(String pluginId,
                                String pluginVersion,
                                int pluginApiMajor,
                                boolean compatible,
                                String reason) {

    public HostCompatibility {
        pluginId = FieldNames.identifier(pluginId);
        pluginVersion = Display.text(pluginVersion, 40);
        reason = Display.optionalText(reason, 200);
        if (!compatible && reason == null) {
            throw new IllegalArgumentException("Incompatible registration must state a reason");
        }
    }

    public static HostCompatibility compatible(String pluginId, String version, int apiMajor) {
        return new HostCompatibility(pluginId, version, apiMajor, true, null);
    }

    public static HostCompatibility incompatible(String pluginId, String version, int apiMajor,
                                                 String reason) {
        return new HostCompatibility(pluginId, version, apiMajor, false, reason);
    }

    /** Aggregate view used by the host startup report and the diagnostics export. */
    public static List<HostCompatibility> summarize(List<? extends HostCompatibility> all) {
        Objects.requireNonNull(all);
        return List.copyOf(all);
    }
}