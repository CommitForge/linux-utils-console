package io.linuxutils.dashboard.app;

import io.linuxutils.dashboard.api.DashboardPlugin;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

/**
 * Host application entry point. Loads trusted, startup-installed providers through
 * ServiceLoader; there is no runtime plugin installation. A provider that cannot run
 * on this host is reported through compatibility evidence, not silently dropped.
 *
 * <p>Plugin activation is explicitly allowlisted at the host: a discovered plugin is
 * activated only when its id passes the activation policy (see {@link PluginActivation}).
 * Discovery alone never activates a plugin.
 */
@SpringBootApplication
@EnableScheduling
public class DashboardApplication {

    public static void main(String[] args) {
        SpringApplication.run(DashboardApplication.class, args);
    }

    /** The API major this host understands; providers are gated on it at registration. */
    @Bean
    public int expectedApiMajor() {
        return DashboardPlugin.API_MAJOR;
    }

    /**
     * The append-only configuration store. The on-disk path comes from
     * {@code dashboard.config.file} (default {@code ./data/config-revisions.tsv});
     * the revision bound from {@code dashboard.max-revisions} (default 500).
     */
    @Bean
    public VersionedConfigStore versionedConfigStore(
            @Value("${dashboard.config.file:./data/config-revisions.tsv}") String configPath,
            @Value("${dashboard.config.max-revisions:500}") long maxRevisions) {
        return new VersionedConfigStore(java.nio.file.Path.of(configPath), maxRevisions);
    }

    /**
     * Activation policy from configuration. {@code dashboard.plugins.allowlist} is a
     * comma-separated list of plugin ids; when empty, no discovered plugin is constructed or activated.
     */
    @Bean
    public PluginActivation pluginActivation(
            @Value("${dashboard.plugins.allowlist:}") String allowlistCsv) {
        List<String> ids = new ArrayList<>();
        for (String id : allowlistCsv.split(",")) {
            if (!id.isBlank()) ids.add(id.strip());
        }
        return new PluginActivation(ids);
    }

    /**
     * Registry seeded from ServiceLoader-discovered providers on the classpath. Each
     * discovered provider is gated through the activation policy before registration;
     * refused providers are reported through compatibility evidence, not silently dropped.
     */
    @Bean
    public PluginRegistry pluginRegistry(int expectedApiMajor, PluginActivation activation) {
        PluginRegistry registry = new PluginRegistry(expectedApiMajor);
        PluginDiscovery.register(ServiceLoader.load(DashboardPlugin.class).stream().toList(),registry,activation);
        return registry;
    }
}