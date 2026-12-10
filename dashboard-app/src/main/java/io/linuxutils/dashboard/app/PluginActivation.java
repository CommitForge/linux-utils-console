package io.linuxutils.dashboard.app;

import io.linuxutils.dashboard.api.DashboardPlugin;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Explicit host-side allowlist for plugin activation. Discovery (ServiceLoader)
 * only finds candidates; a candidate is activated only when its descriptor id is
 * present in the configured allowlist. This keeps plugin activation an explicit
 * operator decision at the host, never an automatic consequence of being on the
 * classpath.
 *
 * <p>Allowlist semantics are strict by default:
 * <ul>
 *   <li>Empty allowlist: nothing is activated. Discovery alone never grants
 *       execution; an operator must explicitly name each plugin id.</li>
 *   <li>Non-empty allowlist: only explicitly listed plugin ids are activated. A
 *       listed id that was never discovered is reported as "allowlisted but not
 *       found", not silently ignored.</li>
 * </ul>
 */
public final class PluginActivation {

    private final Set<String> allowlist;
    private final Set<String> activated = new LinkedHashSet<>();
    private final Set<String> refused = new LinkedHashSet<>();
    private final Set<String> allowlistedButMissing = new LinkedHashSet<>();

    public PluginActivation(Iterable<String> allowlistedIds) {
        Set<String> normalized = new LinkedHashSet<>();
        for (String id : allowlistedIds) {
            if (id != null && !id.isBlank()) {
                normalized.add(id.strip().toLowerCase(Locale.ROOT));
            }
        }
        this.allowlist = Set.copyOf(normalized);
    }

    /** Empty allowlist: nothing is activated; the operator must name each plugin id. */
    public static PluginActivation open() {
        return new PluginActivation(java.util.Set.of());
    }

    /** Safe metadata-only check before a provider constructor is invoked. */
    public boolean allows(String id) { return allowlist.contains(id.toLowerCase(Locale.ROOT)); }

    /**
     * Always true: activation is allowlist-gated even with an empty allowlist (which
     * activates nothing). The value is constant, so it is emitted from this single
     * source rather than duplicated in callers.
     */
    public boolean isExplicit() {
        return true;
    }

    /**
     * The activation decision for one discovered plugin. A plugin is activated only
     * when it is compatible AND its id is explicitly allowlisted. Discovery alone
     * never activates a plugin; every refusal is recorded so the host startup report
     * can show what was refused and why.
     */
    public boolean decide(DashboardPlugin plugin, boolean compatible) {
        String id = plugin.descriptor().id().toLowerCase(Locale.ROOT);
        if (!compatible) {
            refused.add(id);
            return false;
        }
        if (!allowlist.contains(id)) {
            refused.add(id);
            return false;
        }
        activated.add(id);
        return true;
    }

    /**
     * Reconciles the allowlist against what was discovered: ids that were
     * allowlisted but never found on the classpath are recorded so the operator
     * sees them in diagnostics instead of assuming activation succeeded.
     */
    public void reconcileMissing(Iterable<String> discoveredIds) {
        Set<String> discovered = new LinkedHashSet<>();
        for (String id : discoveredIds) {
            discovered.add(id.toLowerCase(Locale.ROOT));
        }
        for (String id : allowlist) {
            if (!discovered.contains(id)) {
                allowlistedButMissing.add(id);
            }
        }
    }

    /** Activated plugin ids, in discovery order. */
    public Set<String> activated() {
        return Set.copyOf(activated);
    }

    /** Plugin ids the policy refused (incompatible or not allowlisted). */
    public Set<String> refused() {
        return Set.copyOf(refused);
    }

    /** Allowlisted ids that were never discovered on the classpath. */
    public Set<String> allowlistedButMissing() {
        return Set.copyOf(allowlistedButMissing);
    }
}