package io.linuxutils.dashboard.api;

import java.util.List;
import java.util.Objects;

/** A caller-supplied parameter: named value with validated type, bounds and allowlist. */
public record OperationParameter(String name, Type type, boolean required, String help, Bounds bounds) {

    public enum Type { STRING, PATH, INTEGER, BOOLEAN, ENUM, SECRET_REFERENCE }

    public record Bounds(String pattern, int maxLength, List<String> allowed,
                         Long minimum, Long maximum) {
        public Bounds {
            allowed = allowed == null ? List.of() : List.copyOf(allowed);
            if (maxLength <= 0) {
                throw new IllegalArgumentException("Positive length bound required");
            }
        }
    }

    public OperationParameter {
        name = FieldNames.identifier(name);
        help = Display.text(help, 200);
        Objects.requireNonNull(type);
        Objects.requireNonNull(bounds);
        if (type == Type.ENUM && bounds.allowed().isEmpty()) {
            throw new IllegalArgumentException("ENUM parameter requires an allowlist");
        }
        if (type == Type.INTEGER && bounds.minimum() != null && !patternAllowsDigits(bounds.pattern())) {
            throw new IllegalArgumentException("INTEGER bounds must allow digits");
        }
    }

    /** Validates one caller-supplied value. Rejects option injection shapes and bad bounds. */
    public String validate(String value) {
        if (value == null) {
            if (required) {
                throw new IllegalArgumentException("Missing required value for " + name);
            }
            return null;
        }
        if (value.isEmpty() || value.length() > bounds.maxLength()) {
            throw new IllegalArgumentException("Missing or oversized value for " + name);
        }
        if (value.codePoints().anyMatch(Character::isISOControl) || value.contains("\u0000")) {
            throw new IllegalArgumentException("Control characters rejected for " + name);
        }
        switch (type) {
            case ENUM -> {
                if (!bounds.allowed().contains(value)) {
                    throw new IllegalArgumentException("Value not allowed for " + name);
                }
            }
            case INTEGER -> {
                if (!value.matches("-?[0-9]+")) {
                    throw new IllegalArgumentException("Expected integer for " + name);
                }
                long number = Long.parseLong(value);
                if (bounds.minimum() != null && number < bounds.minimum()) {
                    throw new IllegalArgumentException("Value below minimum for " + name);
                }
                if (bounds.maximum() != null && number > bounds.maximum()) {
                    throw new IllegalArgumentException("Value above maximum for " + name);
                }
            }
            case BOOLEAN -> {
                if (!value.equals("true") && !value.equals("false")) {
                    throw new IllegalArgumentException("Expected boolean for " + name);
                }
            }
            default -> {
                if (bounds.pattern() != null && !value.matches(bounds.pattern())) {
                    throw new IllegalArgumentException("Value format rejected for " + name);
                }
            }
        }
        return value;
    }

    private static boolean patternAllowsDigits(String pattern) {
        return pattern == null || pattern.contains("[0-9]");
    }
}