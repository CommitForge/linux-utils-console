package io.linuxutils.dashboard.api;

/** Shared bounded-text validation for wire contract fields. */
public final class FieldNames {
    private FieldNames() {}

    /** Namespaced lowercase identifier, e.g. {@code linux-utils.files.cat-by-round}. */
    public static String identifier(String value) {
        return MetricSample.identifier(value);
    }

    /** A fixed interpreter/executable reference such as {@code /bin/bash} or {@code bash}. */
    public static String executable(String value) {
        if (value == null || value.isBlank() || value.length() > 400
                || value.codePoints().anyMatch(Character::isISOControl)
                || value.contains(" ") && !value.startsWith("/")) {
            throw new IllegalArgumentException("Invalid executable reference");
        }
        return value;
    }
}