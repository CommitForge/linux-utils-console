package io.linuxutils.dashboard.api;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContractTest {

    @Test
    void argvTemplateRefusesToAcceptCallerControlledOptions() {
        ArgvTemplate template = new ArgvTemplate("/bin/bash",
                List.of("script.sh", "--round", "{round}"), List.of(), -1);
        assertEquals(List.of("/bin/bash", "script.sh", "--round", "3"),
                template.render(Map.of("round", "3")));
        // A value that looks like an option is substituted in place, never appended as a new flag.
        assertEquals(List.of("/bin/bash", "script.sh", "--round", "--apply"),
                template.render(Map.of("round", "--apply")));
        assertThrows(IllegalArgumentException.class,
                () -> template.render(Map.of()), "missing placeholder must be rejected");
        assertEquals(List.of("round"), template.requiredPlaceholders());
    }

    @Test
    void optionTerminatorProtectsPathArguments() {
        ArgvTemplate template = new ArgvTemplate("/bin/cat",
                List.of(), List.of("{path}"), -1);
        assertEquals(List.of("/bin/cat", "/var/log/syslog"),
                template.render(Map.of("path", "/var/log/syslog")));
        ArgvTemplate terminated = new ArgvTemplate("/bin/cat",
                List.of(), List.of("{path}"), 0);
        assertEquals(List.of("/bin/cat", "--", "/var/log/syslog"),
                terminated.render(Map.of("path", "/var/log/syslog")));
        // Even a value beginning with '-' stays after the terminator.
        assertEquals(List.of("/bin/cat", "--", "-weird-name"),
                terminated.render(Map.of("path", "-weird-name")));
    }

    @Test
    void parameterValidationEnforcesBoundsAndAllowlists() {
        OperationParameter bounded = new OperationParameter("app.duration",
                OperationParameter.Type.INTEGER, true, "seconds",
                new OperationParameter.Bounds(null, 8, List.of(), 1L, 600L));
        assertEquals("42", bounded.validate("42"));
        assertThrows(IllegalArgumentException.class, () -> bounded.validate("0"));
        assertThrows(IllegalArgumentException.class, () -> bounded.validate("601"));
        assertThrows(IllegalArgumentException.class, () -> bounded.validate("abc"));

        OperationParameter enumerated = new OperationParameter("app.mode",
                OperationParameter.Type.ENUM, true, "mode",
                new OperationParameter.Bounds(null, 16, List.of("summary", "live"), null, null));
        assertEquals("live", enumerated.validate("live"));
        assertThrows(IllegalArgumentException.class, () -> enumerated.validate("shell"));
    }

    @Test
    void sensorReadingRejectsFabricatedValuesAndInvertedThresholds() {
        assertThrows(IllegalArgumentException.class, () -> new SensorReading(
                "hwmon.temp1", "CPU", SensorReading.Channel.TEMPERATURE,
                60.0, SensorReading.Unit.CELSIUS, SensorReading.State.FAULTED,
                null, null, "hwmon"));
        // The fixture threshold pair is warning=90, critical=80 — an intentionally inverted pair
        // that the wire contract must reject rather than store.
        assertThrows(IllegalArgumentException.class, () -> new SensorReading(
                "hwmon.temp1", "CPU", SensorReading.Channel.TEMPERATURE,
                60.0, SensorReading.Unit.CELSIUS, SensorReading.State.OK,
                90.0, 80.0, "hwmon"));
        // A consistent pair (warning below critical) is accepted; value above critical is CRITICAL.
        SensorReading reading = new SensorReading("hwmon.temp1", "CPU",
                SensorReading.Channel.TEMPERATURE, 95.0, SensorReading.Unit.CELSIUS,
                SensorReading.State.OK, 90.0, 94.0, "hwmon");
        assertEquals(95.0, reading.value(), 1e-9);
        assertEquals(SensorReading.Threshold.CRITICAL, reading.severity());
    }

    @Test
    void cumulativeMathNeverInventsStatisticsForAnEmptyWindow() {
        CumulativeMath.Summary summary = CumulativeMath.summarize("cpu.utilization", "CPU",
                MetricSample.Unit.PERCENT, List.of(),
                new CumulativeMath.Window(0, 60));
        assertNull(summary.mean());
        assertNull(summary.median());
        assertNull(summary.min());
        assertEquals(0, summary.observed().usable());
    }

    @Test
    void cumulativeMathIgnoresSamplesOutsideTheWindow() {
        java.time.Instant base = java.time.Instant.ofEpochSecond(1_700_000_000L);
        List<MetricSample> samples = List.of(
                sample(base, 10.0), sample(base.plusSeconds(30), 20.0), sample(base.plusSeconds(60), 30.0));
        // Window excludes the first sample (before start) but keeps the last two.
        CumulativeMath.Summary inWindow = CumulativeMath.summarize("cpu.utilization", "CPU",
                MetricSample.Unit.PERCENT, samples,
                new CumulativeMath.Window(base.getEpochSecond() + 1, base.getEpochSecond() + 60));
        assertEquals(2, inWindow.observed().usable());
        assertEquals(1, inWindow.observed().rejected());
        assertEquals(25.0, inWindow.mean(), 1e-9);
        assertEquals(20.0, inWindow.min(), 1e-9);
        assertEquals(30.0, inWindow.max(), 1e-9);
        // Rate derives from wall-clock timestamps of the usable samples: (30-20)/30s = 1/3 per second.
        assertEquals(1.0 / 3.0, inWindow.ratePerSecond(), 1e-9);
    }

    private static MetricSample sample(java.time.Instant at, double value) {
        return new MetricSample("cpu.utilization", "CPU", MetricSample.Unit.PERCENT, value,
                MetricSample.State.AVAILABLE, MetricSample.Scope.HOST, at, "procfs");
    }

    private static double relative(java.time.Instant instant) {
        return instant.getEpochSecond() + instant.getNano() / 1_000_000_000.0;
    }

    @Test
    void counterSeriesDetectsResetWithoutNegativeRates() {
        List<CounterSeries.Point> points = List.of(
                new CounterSeries.Point(0, 100L),
                new CounterSeries.Point(1_000_000_000L, 300L),
                new CounterSeries.Point(2_000_000_000L, 50L),  // counter reset
                new CounterSeries.Point(3_000_000_000L, 250L));
        List<CounterSeries.RateResult> rates = CounterSeries.rates(points);
        assertEquals(200.0, rates.get(0).rate(), 1e-9);
        assertTrue(rates.stream().noneMatch(rate -> rate.rate() != null && rate.rate() < 0),
                "a counter reset must never produce a negative rate");
        CounterSeries.TotalResult total = CounterSeries.total(points);
        assertTrue(total.incomplete(), "a reset makes the total incomplete, not wrong");
    }

    @Test
    void privacyPolicyRedactsDeclaredFields() {
        PrivacyPolicy policy = PrivacyPolicy.strict();
        // Redaction is name-based and case-sensitive: bare camelCase names match exactly,
        // namespaced keys match on a dot-boundary.
        Map<String, Object> filtered = policy.filter(Map.of(
                "app.commandLine", "secret", "app.remoteAddress", "10.0.0.1",
                "app.username", "root", "app.pid", 1));
        assertFalse(filtered.containsKey("app.commandLine"));
        assertFalse(filtered.containsKey("app.remoteAddress"));
        assertFalse(filtered.containsKey("app.username"));
        assertEquals(1, filtered.get("app.pid"));
        assertFalse(policy.permits("app.remoteAddress"));
        assertTrue(policy.permits("app.pid"));
        // Bare names are redacted too (exact match against the declared redaction list).
        assertFalse(policy.permits("commandLine"));
        assertTrue(policy.permits("processName"));
    }

    @Test
    void pluginContributionsAreImmutableAndEmptyByDefault() {
        PluginContributions empty = PluginContributions.empty();
        assertTrue(empty.operations().isEmpty());
        assertTrue(empty.capabilities().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> empty.operations().add(null));
    }
}