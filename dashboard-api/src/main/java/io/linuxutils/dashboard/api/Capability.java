package io.linuxutils.dashboard.api;

import java.util.Optional;

/**
 * A capability the host may display and authorize. Availability is data, not a
 * boolean guess: an unsupported capability states why it is unavailable so the UI
 * and tests can assert on the exact missing adapter/permission.
 */
public record Capability(String id,
                         String label,
                         Category category,
                         Availability availability,
                         String reason,
                         OperationSpec.Privilege privilege) {

    public enum Category { UTILITIES, TELEMETRY, UPDATE, LIFECYCLE, DIAGNOSTICS, CONFIGURATION }
    public enum Availability { AVAILABLE, UNAVAILABLE, CONDITIONAL, UNVERIFIED }

    public Capability {
        id = FieldNames.identifier(id);
        label = Display.text(label, 80);
        java.util.Objects.requireNonNull(category);
        java.util.Objects.requireNonNull(availability);
        if (availability != Availability.AVAILABLE
                && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException("Unavailable/conditional reasons must be explicit");
        }
    }

    public boolean offered() {
        return availability == Availability.AVAILABLE || availability == Availability.CONDITIONAL;
    }

    public Optional<String> missingEvidence() {
        return availability == Availability.AVAILABLE ? Optional.empty() : Optional.ofNullable(reason);
    }
}