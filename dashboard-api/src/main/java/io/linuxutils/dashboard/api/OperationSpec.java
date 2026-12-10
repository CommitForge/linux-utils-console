package io.linuxutils.dashboard.api;

import java.util.List;
import java.util.Objects;

/**
 * Typed description of one approved operation: fixed interpreter/entrypoint, fixed
 * argument template, accepted parameters, privilege and bounds. Callers submit
 * parameter values only; they never supply a command, argv, working directory,
 * environment, script path or URL.
 */
public record OperationSpec(String id,
                            String label,
                            String providerId,
                            List<OperationParameter> parameters,
                            ArgvTemplate argv,
                            Privilege privilege,
                            Mode mode,
                            int timeoutSeconds,
                            int maxOutputBytes,
                            boolean planSupported,
                            String availabilityReason) {

    public enum Privilege { NONE, USER_FILESYSTEM, ADMIN_HELPER_REQUIRED }
    public enum Mode { READ_ONLY, PREVIEW_THEN_APPLY, MUTATION, PRIVILEGED_MUTATION }

    public OperationSpec {
        id = FieldNames.identifier(id);
        label = Display.text(label, 80);
        providerId = FieldNames.identifier(providerId);
        parameters = List.copyOf(parameters);
        Objects.requireNonNull(argv);
        Objects.requireNonNull(privilege);
        Objects.requireNonNull(mode);
        if (timeoutSeconds <= 0 || maxOutputBytes <= 0) {
            throw new IllegalArgumentException("Positive timeout and output limit required");
        }
        if (mode == Mode.PRIVILEGED_MUTATION && privilege == Privilege.NONE) {
            throw new IllegalArgumentException("Privileged mode requires an admin helper privilege");
        }
        if (!planSupported && mode == Mode.PREVIEW_THEN_APPLY) {
            throw new IllegalArgumentException("Preview-then-apply mode must support a plan");
        }
    }
}