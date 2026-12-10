package io.linuxutils.dashboard.api;

import java.time.Instant;
import java.util.List;

/**
 * Public SPI implemented by an independently installable provider. Providers are
 * loaded through ServiceLoader and never call a private/internal application API.
 *
 * <p>ServiceLoader/classloaders do not provide a security sandbox: only trusted,
 * startup-installed providers may run in-process. A provider that cannot run on the
 * current host reports why through {@link #compatibility()} instead of throwing.
 */
public interface DashboardPlugin {

    /** Wire/API major version understood by this host. */
    int API_MAJOR = 1;

    /** Stable, namespaced descriptor; the host validates compatibility before registering. */
    Descriptor descriptor();

    /** Default: the plugin contributes no extra operations, capabilities or navigation. */
    default PluginContributions contributions() {
        return PluginContributions.empty();
    }

    /** Default: declares its own compatibility; the registry still enforces the API major gate. */
    default HostCompatibility compatibility() {
        Descriptor descriptor = descriptor();
        return new HostCompatibility(descriptor.id(), descriptor.version(), descriptor.apiMajor(),
                descriptor.apiMajor() == API_MAJOR,
                descriptor.apiMajor() == API_MAJOR ? null : "Unsupported API major " + descriptor.apiMajor());
    }

    /**
     * Metric sources this provider can supply. The host bounds scheduling, result count
     * and retention; providers must bound their own I/O.
     */
    default List<MetricSource> metricSources() {
        return List.of();
    }

    /** Optional lifecycle hook; a plugin must tolerate not being closed. */
    default void close() {
    }

    record Descriptor(String id, String label, String version, int apiMajor) {
        public Descriptor {
            id = MetricSample.identifier(id);
            label = MetricSample.text(label, 80);
            version = MetricSample.text(version, 40);
            if (apiMajor <= 0) throw new IllegalArgumentException("Positive API major required");
        }
        /** Host must call before registering any provider contributions. */
        public void requireCompatible() {
            if (apiMajor != API_MAJOR) throw new IllegalArgumentException("Incompatible provider API major: " + apiMajor);
        }
    }

    interface MetricSource {
        String id();
        /** Host bounds scheduling, result count and retention; providers must bound their own I/O. */
        List<MetricSample> collect(Instant observedAt) throws Exception;
    }

}
