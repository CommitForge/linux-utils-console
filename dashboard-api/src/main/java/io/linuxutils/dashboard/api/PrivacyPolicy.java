package io.linuxutils.dashboard.api;

import java.util.List;
import java.util.Objects;

/**
 * What a client may store, and where. The host enforces this: a request may not name
 * a file path, a command, an environment variable or a secret value. Only declared
 * config keys with validated values are accepted, and secrets are never echoed back.
 */
public record PrivacyPolicy(boolean allowProcessNames,
                            boolean allowCommandLineArguments,
                            boolean allowRemoteAddresses,
                            boolean allowUsernames,
                            boolean allowLocalFileContents,
                            boolean allowModelPrompts,
                            int retentionSeconds,
                            List<String> redactedFields) {

    public PrivacyPolicy {
        if (retentionSeconds <= 0) {
            throw new IllegalArgumentException("Positive retention required");
        }
        // Redaction names are field *names*, not wire identifiers: they are matched
        // case-sensitively (exact, or on a dot-boundary) by permits()/filter(), so a
        // namespaced all-lowercase identifier rule must not reject camelCase names here.
        redactedFields = redactedFields.stream().map(name -> Display.text(name, 120)).distinct().toList();
    }

    /** Most restrictive default: identifiers and command lines are not retained. */
    public static PrivacyPolicy strict() {
        return new PrivacyPolicy(false, false, false, false, false, false, 300,
                List.of("commandLine", "arguments", "remoteAddress", "username", "prompt", "response"));
    }

    /** Diagnostic export default: process names and counts only, never arguments or prompts. */
    public static PrivacyPolicy diagnostics() {
        return new PrivacyPolicy(true, false, false, false, false, false, 600,
                List.of("commandLine", "arguments", "prompt", "response", "token"));
    }

    /**
     * Whether a field may leave the host under this policy. Redaction is name-based:
     * the field name itself — bare or namespaced, e.g. {@code app.commandLine} — is
     * what the caller controls, so a field is redacted when it equals a declared name
     * or ends with it on a {@code .}-boundary.
     */
    public boolean permits(String field) {
        return !redactedFields.contains(field) && redactedFields.stream().noneMatch(name -> matches(name, field));
    }

    /** Redaction matching: exact match, or a {@code .}-boundary suffix (namespaced identifier). */
    private static boolean matches(String redactedName, String field) {
        return field.equals(redactedName) || field.endsWith("." + redactedName);
    }

    /** Drops fields that this policy redacts, so an export cannot leak them. */
    public java.util.Map<String, Object> filter(java.util.Map<String, Object> values) {
        Objects.requireNonNull(values);
        java.util.Map<String, Object> safe = new java.util.LinkedHashMap<>();
        values.forEach((key, value) -> {
            if (permits(key)) {
                safe.put(key, value);
            }
        });
        return java.util.Map.copyOf(safe);
    }
}