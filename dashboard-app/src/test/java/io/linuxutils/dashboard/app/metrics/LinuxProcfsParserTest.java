package io.linuxutils.dashboard.app.metrics;

import io.linuxutils.dashboard.app.metrics.LinuxProcfsParser.CpuObservation;
import io.linuxutils.dashboard.app.metrics.LinuxProcfsParser.CpuUsage;
import io.linuxutils.dashboard.app.metrics.LinuxProcfsParser.MemoryUsage;
import io.linuxutils.dashboard.app.metrics.LinuxProcfsParser.ParseResult;
import io.linuxutils.dashboard.app.metrics.LinuxProcfsParser.ProcfsParseException;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class LinuxProcfsParserTest {

    private final LinuxProcfsParser parser = new LinuxProcfsParser();

    // --- CPU busy percentage from two observations ---

    @Test
    void cpuBusyPercentFromTwoObservations() {
        CpuObservation before = CpuObservation.of(100, 20, 50, 1000, 30, 10, 10, 0);
        CpuObservation after = CpuObservation.of(120, 20, 60, 1070, 30, 10, 10, 0);
        Optional<Double> pct = parser.cpuBusyPercentBetween(before, after);
        assertTrue(pct.isPresent());
        assertEquals(30.0, pct.get(), 0.001);
    }

    @Test
    void guestCountersDoNotAffectCpuPercent() {
        CpuObservation before = CpuObservation.of(100, 20, 50, 1000, 30, 10, 10, 0);
        CpuObservation after1 = CpuObservation.of(120, 20, 60, 1070, 30, 10, 10, 0);
        CpuObservation after2 = CpuObservation.of(120, 20, 60, 1070, 30, 10, 10, 0);
        Optional<Double> pct1 = parser.cpuBusyPercentBetween(before, after1);
        Optional<Double> pct2 = parser.cpuBusyPercentBetween(before, after2);
        assertEquals(pct1, pct2);
    }

    @Test
    void cpuPercentUnavailableOnCounterReset() {
        CpuObservation before = CpuObservation.of(100, 20, 50, 1000, 30, 10, 10, 0);
        CpuObservation after = CpuObservation.of(50, 20, 60, 500, 30, 10, 10, 0);
        assertTrue(parser.cpuBusyPercentBetween(before, after).isEmpty());
    }

    @Test
    void cpuPercentUnavailableOnZeroElapsed() {
        CpuObservation same = CpuObservation.of(100, 20, 50, 1000, 30, 10, 10, 0);
        assertTrue(parser.cpuBusyPercentBetween(same, same).isEmpty());
    }

    @Test
    void cpuPercentUnavailableOnNullInput() {
        CpuObservation valid = CpuObservation.of(1, 0, 0, 0, 0, 0, 0, 0);
        assertTrue(parser.cpuBusyPercentBetween(null, valid).isEmpty());
        assertTrue(parser.cpuBusyPercentBetween(valid, null).isEmpty());
    }

    @Test
    void singleObservationYieldsNoPercent() {
        String doc = "cpu  100 20 50 1000 30 10 10 0 5 3\n";
        ParseResult result = parser.parseDocument(doc);
        assertTrue(result.cpu().isUnavailable());
    }

    @Test
    void duplicateAggregateCpuLineRejected() {
        String doc = "cpu  1 0 0 0 0 0 0 0\ncpu  2 0 0 0 0 0 0 0\n";
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument(doc));
    }

    @Test
    void cpuLineWithFewerThanEightCountersRejected() {
        String doc = "cpu  1 0 0\n";
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument(doc));
    }

    // --- Memory parsing ---

    @Test
    void meminfoFieldsParsedCorrectly() {
        String doc = "MemTotal:       16384000 kB\n"
                + "MemFree:         8192000 kB\n"
                + "MemAvailable:    12288000 kB\n"
                + "SwapTotal:        2097152 kB\n"
                + "SwapFree:         2097152 kB\n";
        ParseResult result = parser.parseDocument(doc);
        MemoryUsage mem = result.memory();
        assertTrue(mem.memTotalKb().isPresent());
        assertEquals(16384000L, mem.memTotalKb().get());
        assertTrue(mem.memAvailableKb().isPresent());
        assertEquals(12288000L, mem.memAvailableKb().get());
        assertTrue(mem.swapTotalKb().isPresent());
        assertEquals(2097152L, mem.swapTotalKb().get());
        assertTrue(mem.swapFreeKb().isPresent());
        assertEquals(2097152L, mem.swapFreeKb().get());
    }

    @Test
    void memAvailableNotDerivedFromMemFree() {
        String doc = "MemTotal:       16384000 kB\n"
                + "MemFree:         8192000 kB\n";
        ParseResult result = parser.parseDocument(doc);
        assertTrue(result.memory().memAvailableKb().isEmpty());
    }

    @Test
    void zeroSwapIsValidMeasuredZero() {
        String doc = "MemTotal:       4096000 kB\n"
                + "SwapTotal:        0 kB\n"
                + "SwapFree:         0 kB\n";
        ParseResult result = parser.parseDocument(doc);
        assertTrue(result.memory().swapTotalKb().isPresent());
        assertEquals(0L, result.memory().swapTotalKb().get());
        assertTrue(result.memory().swapFreeKb().isPresent());
        assertEquals(0L, result.memory().swapFreeKb().get());
    }

    @Test
    void memAvailableExceedingMemTotalRejected() {
        String doc = "MemTotal:       1000 kB\n"
                + "MemAvailable:    2000 kB\n";
        assertThrows(IllegalArgumentException.class, () -> parser.parseDocument(doc));
    }

    @Test
    void swapFreeExceedingSwapTotalRejected() {
        String doc = "SwapTotal:        1000 kB\n"
                + "SwapFree:         2000 kB\n";
        assertThrows(IllegalArgumentException.class, () -> parser.parseDocument(doc));
    }

    @Test
    void duplicateMeminfoFieldRejected() {
        String doc = "MemTotal:       1000 kB\n"
                + "MemTotal:       2000 kB\n";
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument(doc));
    }

    @Test
    void negativeMeminfoValueRejected() {
        String doc = "MemTotal:       -100 kB\n";
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument(doc));
    }

    @Test
    void unsupportedUnitRejected() {
        String doc = "MemTotal:       100 MB\n";
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument(doc));
    }

    @Test
    void missingMeminfoFieldsStayEmpty() {
        String doc = "SomeRandomField:  42 kB\n"
                + "AnotherField:       7 kB\n";
        ParseResult result = parser.parseDocument(doc);
        assertTrue(result.memory().allUnknown());
    }

    @Test
    void meminfoValueWithoutUnitRejected() {
        // Known meminfo fields must carry an explicit exact "kB" unit.
        String doc = "MemTotal:       16384000\n";
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument(doc));
    }

    @Test
    void meminfoValueWithMalformedUnitsRejected() {
        assertThrows(ProcfsParseException.class,
                () -> parser.parseDocument("MemTotal:       100 kb\n"));
        assertThrows(ProcfsParseException.class,
                () -> parser.parseDocument("MemTotal:       100 KB\n"));
        assertThrows(ProcfsParseException.class,
                () -> parser.parseDocument("MemTotal:       100 K\n"));
        assertThrows(ProcfsParseException.class,
                () -> parser.parseDocument("MemTotal:       100 kB kB\n"));
    }

    @Test
    void meminfoValueWithMissingUnitTextRejected() {
        // "MemTotal:" with nothing after the colon: empty value, not zero.
        assertThrows(ProcfsParseException.class,
                () -> parser.parseDocument("MemTotal:\n"));
        // Value-only line without a colon is not a known field: ignored.
        ParseResult result = parser.parseDocument("16384000 kB\n");
        assertTrue(result.memory().allUnknown());
    }

    @Test
    void meminfoValueWithValidKbAccepted() {
        ParseResult result = parser.parseDocument(
                "MemTotal:       1024 kB\n"
                        + "MemAvailable:    512 kB\n"
                        + "SwapTotal:        0 kB\n");
        assertEquals(1024L, result.memory().memTotalKb().orElseThrow());
        assertEquals(512L, result.memory().memAvailableKb().orElseThrow());
        assertEquals(0L, result.memory().swapTotalKb().orElseThrow());
    }

    // --- Bounds enforcement ---

    @Test
    void documentExceedingCharBoundRejected() {
        String big = "x".repeat(LinuxProcfsParser.MAX_DOCUMENT_CHARS + 1);
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument(big));
    }

    @Test
    void documentExceedingLineBoundRejected() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i <= LinuxProcfsParser.MAX_DOCUMENT_LINES; i++) {
            sb.append("cpu 1 0 0 0 0 0 0 0\n");
        }
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument(sb.toString()));
    }

    @Test
    void customTighterBoundsEnforced() {
        String doc = "line1\nline2\nline3\n";
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument(doc, 1024, 2));
    }

    @Test
    void nullDocumentRejected() {
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument(null));
    }

    @Test
    void invalidBoundsRejected() {
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument("ok", 0, 10));
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument("ok", 10, 0));
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument("ok", -1, 10));
    }

    // --- CpuUsage record invariants ---

    @Test
    void cpuUsageRejectsOutOfRangePercent() {
        assertThrows(IllegalArgumentException.class, () -> new CpuUsage(Optional.of(-1.0)));
        assertThrows(IllegalArgumentException.class, () -> new CpuUsage(Optional.of(101.0)));
        assertThrows(IllegalArgumentException.class, () -> new CpuUsage(Optional.of(Double.NaN)));
        assertThrows(IllegalArgumentException.class, () -> new CpuUsage(Optional.of(Double.POSITIVE_INFINITY)));
    }

    @Test
    void cpuUsageAcceptsValidPercent() {
        CpuUsage usage = new CpuUsage(Optional.of(42.5));
        assertFalse(usage.isUnavailable());
        assertEquals(42.5, usage.busyPercentOrThrow(), 0.001);
    }

    @Test
    void cpuUsageOfUnavailableIsUnavailable() {
        CpuUsage usage = CpuUsage.ofUnavailable();
        assertTrue(usage.isUnavailable());
        assertThrows(IllegalStateException.class, usage::busyPercentOrThrow);
    }

    // --- MemoryUsage record invariants ---

    @Test
    void memoryUsageEmptyIsAllUnknown() {
        MemoryUsage mem = MemoryUsage.empty();
        assertTrue(mem.allUnknown());
    }

    @Test
    void memoryUsageRejectsNegativeValues() {
        assertThrows(IllegalArgumentException.class,
                () -> new MemoryUsage(Optional.of(-1L), Optional.empty(), Optional.empty(), Optional.empty()));
    }

    // --- CpuObservation record invariants ---

    @Test
    void cpuObservationRejectsWrongLength() {
        assertThrows(IllegalArgumentException.class, () -> new CpuObservation(new long[]{1, 2, 3}));
    }

    @Test
    void cpuObservationRejectsNegativeCounter() {
        assertThrows(IllegalArgumentException.class,
                () -> new CpuObservation(new long[]{-1, 0, 0, 0, 0, 0, 0, 0}));
    }

    @Test
    void cpuObservationFirstEightCountersReturnsDefensiveCopy() {
        long[] original = {1, 2, 3, 4, 5, 6, 7, 8};
        CpuObservation obs = new CpuObservation(original);
        long[] copy = obs.firstEightCounters();
        assertArrayEquals(original, copy);
        copy[0] = 999;
        assertNotEquals(999L, obs.firstEightCounters()[0]);
    }

    @Test
    void cpuObservationCopiesConstructorInputArray() {
        long[] original = {1, 2, 3, 4, 5, 6, 7, 8};
        CpuObservation obs = new CpuObservation(original);
        // Mutating the caller's array afterwards must not change the observation.
        original[0] = 999;
        assertArrayEquals(new long[]{1, 2, 3, 4, 5, 6, 7, 8}, obs.firstEightCounters());
    }

    @Test
    void cpuObservationCountersAccessorCopiesOnEveryCall() {
        long[] original = {1, 2, 3, 4, 5, 6, 7, 8};
        CpuObservation obs = new CpuObservation(original);
        long[] exposed = obs.counters();
        assertArrayEquals(original, exposed);
        // Mutating the accessor result must not corrupt the stored observation.
        exposed[0] = 999;
        assertArrayEquals(original, obs.firstEightCounters());
        assertArrayEquals(original, obs.counters());
        assertNotSame(exposed, obs.counters());
    }

    @Test
    void mutatingOriginalCountersDoesNotChangeCpuDelta() {
        long[] beforeCounters = {100, 20, 50, 1000, 30, 10, 10, 0};
        long[] afterCounters = {120, 20, 60, 1070, 30, 10, 10, 0};
        CpuObservation before = new CpuObservation(beforeCounters);
        CpuObservation after = new CpuObservation(afterCounters);
        Optional<Double> expected = parser.cpuBusyPercentBetween(before, after);
        // Mutate both caller arrays after construction; the stored observations
        // and any later delta computation must be unaffected.
        beforeCounters[0] = 0;
        afterCounters[0] = 0;
        assertEquals(expected, parser.cpuBusyPercentBetween(before, after));
        assertTrue(expected.isPresent());
        assertEquals(30.0, expected.get(), 0.001);
    }

    // --- Edge cases ---

    @Test
    void emptyDocumentProducesAllUnknown() {
        ParseResult result = parser.parseDocument("");
        assertTrue(result.cpu().isUnavailable());
        assertTrue(result.memory().allUnknown());
    }

    @Test
    void cpuLineWithExtraTokensBeyondEightAccepted() {
        String doc = "cpu  100 20 50 1000 30 10 10 0 50 30\n";
        ParseResult result = parser.parseDocument(doc);
        assertTrue(result.cpu().isUnavailable());
    }

    @Test
    void meminfoLineWithNoColonIgnored() {
        String doc = "this is not a meminfo line\nMemTotal: 100 kB\n";
        ParseResult result = parser.parseDocument(doc);
        assertTrue(result.memory().memTotalKb().isPresent());
    }

    @Test
    void overflowNumericValueRejected() {
        String huge = "9".repeat(LinuxProcfsParser.MAX_NUMBER_CHARS + 1);
        String doc = "MemTotal:       " + huge + " kB\n";
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument(doc));
    }

    @Test
    void nonNumericMeminfoValueRejected() {
        String doc = "MemTotal:       abc kB\n";
        assertThrows(ProcfsParseException.class, () -> parser.parseDocument(doc));
    }

    @Test
    void cpuPercentHundredWhenAllBusy() {
        CpuObservation before = CpuObservation.of(0, 0, 0, 0, 0, 0, 0, 0);
        CpuObservation after = CpuObservation.of(100, 0, 0, 0, 0, 0, 0, 0);
        Optional<Double> pct = parser.cpuBusyPercentBetween(before, after);
        assertTrue(pct.isPresent());
        assertEquals(100.0, pct.get(), 0.001);
    }

    @Test
    void cpuPercentZeroWhenOnlyIdleIncreases() {
        CpuObservation before = CpuObservation.of(0, 0, 0, 0, 0, 0, 0, 0);
        CpuObservation after = CpuObservation.of(0, 0, 0, 100, 0, 0, 0, 0);
        Optional<Double> pct = parser.cpuBusyPercentBetween(before, after);
        assertTrue(pct.isPresent());
        assertEquals(0.0, pct.get(), 0.001);
    }
}