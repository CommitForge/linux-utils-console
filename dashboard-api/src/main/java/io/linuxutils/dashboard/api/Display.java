package io.linuxutils.dashboard.api;

/** Bounded, control-character-free display text used by all contract records. */
public final class Display {
    private Display() {}

    public static String text(String value, int max) {
        return MetricSample.text(value, max);
    }

    /** Optional display text: null stays unknown instead of becoming an empty label. */
    public static String optionalText(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return MetricSample.text(value, max);
    }
}