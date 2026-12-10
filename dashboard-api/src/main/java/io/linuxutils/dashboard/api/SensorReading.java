package io.linuxutils.dashboard.api;

import java.util.Objects;

/**
 * One hardware sensor reading with its real identity, unit and threshold evidence.
 * A missing/faulted sensor is represented by an absent reading, never by zero.
 */
public record SensorReading(String sensorId,
                            String label,
                            Channel channel,
                            Double value,
                            Unit unit,
                            State state,
                            Double warning,
                            Double critical,
                            String source) {

    public enum Channel { TEMPERATURE, FAN_RPM, VOLTAGE, POWER, CLOCK }
    public enum State { OK, MISSING, FAULTED, DISABLED, STALE, HOTPLUGGED }
    public enum Unit { CELSIUS, RPM, VOLTAGE, WATTS, MHZ, PERCENT }

    public SensorReading {
        sensorId = FieldNames.identifier(sensorId);
        label = Display.text(label, 80);
        Objects.requireNonNull(channel);
        Objects.requireNonNull(unit);
        Objects.requireNonNull(state);
        source = Display.text(source, 120);
        if (value != null && !Double.isFinite(value)) {
            throw new IllegalArgumentException("Non-finite sensor value");
        }
        if (state == State.OK && value == null) {
            throw new IllegalArgumentException("An OK sensor reading requires a measured value");
        }
        if (state != State.OK && value != null) {
            throw new IllegalArgumentException("Non-OK state must not fabricate a reading");
        }
        if (channel == Channel.TEMPERATURE && unit != Unit.CELSIUS) {
            throw new IllegalArgumentException("Temperature channel requires Celsius");
        }
        if (channel == Channel.FAN_RPM && unit != Unit.RPM) {
            throw new IllegalArgumentException("Fan channel requires RPM");
        }
        if ((warning != null && critical != null) && critical < warning) {
            throw new IllegalArgumentException("Critical threshold below warning");
        }
    }

    /** Display-only conversion; never mutates the recorded unit or source semantics. */
    public Double toFahrenheit() {
        if (unit != Unit.CELSIUS || value == null) {
            return value;
        }
        return value * 9.0 / 5.0 + 32.0;
    }

    public Threshold severity() {
        if (value == null) {
            return Threshold.UNKNOWN;
        }
        if (critical != null && value >= critical) {
            return Threshold.CRITICAL;
        }
        if (warning != null && value >= warning) {
            return Threshold.WARNING;
        }
        return Threshold.NORMAL;
    }

    public enum Threshold { NORMAL, WARNING, CRITICAL, UNKNOWN }
}