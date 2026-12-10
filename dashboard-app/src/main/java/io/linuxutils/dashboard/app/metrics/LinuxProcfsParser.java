package io.linuxutils.dashboard.app.metrics;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure parser for caller-supplied text that looks like the aggregate {@code cpu}
 * line of {@code /proc/stat} and selected fields of {@code /proc/meminfo}.
 *
 * <h3>Scope</h3>
 * This class never chooses, opens or reads a path, never runs a command, and
 * never claims host or container scope. All input arrives as caller-supplied
 * {@link String}s; the parser only classifies the text it is given. Whether the
 * text actually describes this host, a container, or anything else is a separate
 * question that only a collector answering for a defined scope may settle.
 *
 * <h3>Bounds</h3>
 * Inputs are length-checked before any line is split, the number of lines is
 * counted before parsing, every numeric field has a hard width, and the parser
 * allocates only bounded structures. There is no regex, no unbounded scan and
 * no I/O of any kind.
 *
 * <h3>Unknown vs zero</h3>
 * Missing, malformed, duplicated, negative, overflowing, reset or zero-elapsed
 * data are reported as unknown ({@link Optional#empty()}). Unknown is never
 * rendered as zero, never clamped into a plausible-looking number, and never
 * substituted from another field (for example MemAvailable is not derived from
 * MemFree).
 */
public final class LinuxProcfsParser {

    /** Hard cap on any single supplied document, counted in characters. */
    public static final int MAX_DOCUMENT_CHARS = 64 * 1024;

    /** Hard cap on the number of lines in a supplied document. */
    public static final int MAX_DOCUMENT_LINES = 512;

    /** Hard cap on the number of whitespace-separated tokens in one line. */
    public static final int MAX_LINE_TOKENS = 32;

    /** Hard cap on the width of a single unsigned integer field in characters. */
    public static final int MAX_NUMBER_CHARS = 19;

    /** The eight aggregate CPU counters summed for the busy percentage. */
    public static final int CPU_COUNTER_COUNT = 8;

    private static final String CPU_LINE_PREFIX = "cpu ";
    private static final String MEMINFO_KEY_SEPARATOR = ":";

    LinuxProcfsParser() {
    }

    // ------------------------------------------------------------------
    // Public result types
    // ------------------------------------------------------------------

    /**
     * Aggregate CPU busy percentage derived from two observations of the same
     * CPU identity. {@code busyPercent} is present only when both observations
     * are valid and the elapsed first-eight-counter sum is strictly positive;
     * it is never zero-by-fabrication.
     *
     * @param busyPercent busy percentage in [0,100], empty when unavailable
     */
    public record CpuUsage(Optional<Double> busyPercent) {

        public CpuUsage {
            Objects.requireNonNull(busyPercent);
            busyPercent.ifPresent(value -> {
                if (!Double.isFinite(value) || value < 0.0 || value > 100.0) {
                    throw new IllegalArgumentException("Busy percent must be a finite value in [0,100]");
                }
            });
        }

        /** Factory for a result whose percentage is unknown. */
        public static CpuUsage ofUnavailable() {
            return new CpuUsage(Optional.empty());
        }

        /** True when this result carries an unknown (absent) percentage. */
        public boolean isUnavailable() {
            return busyPercent.isEmpty();
        }

        public double busyPercentOrThrow() {
            return busyPercent.orElseThrow(() ->
                    new IllegalStateException("CPU busy percent is unknown for these observations"));
        }
    }

    /**
     * Selected {@code /proc/meminfo} fields, all in kB (1 kB = 1024 bytes).
     * Each field is {@link Optional}; an absent field is explicitly unknown and
     * is never replaced by another field or by zero.
     *
     * @param memTotalKb     MemTotal in kB, empty when absent/invalid
     * @param memAvailableKb MemAvailable in kB, empty when absent; never derived from MemFree
     * @param swapTotalKb    SwapTotal in kB, empty when absent; zero is a valid measured value
     * @param swapFreeKb     SwapFree in kB, empty when absent; zero is a valid measured value
     */
    public record MemoryUsage(Optional<Long> memTotalKb,
                              Optional<Long> memAvailableKb,
                              Optional<Long> swapTotalKb,
                              Optional<Long> swapFreeKb) {

        public MemoryUsage {
            Objects.requireNonNull(memTotalKb);
            Objects.requireNonNull(memAvailableKb);
            Objects.requireNonNull(swapTotalKb);
            Objects.requireNonNull(swapFreeKb);
            memTotalKb.ifPresent(LinuxProcfsParser::requireNonNegativeLong);
            memAvailableKb.ifPresent(LinuxProcfsParser::requireNonNegativeLong);
            swapTotalKb.ifPresent(LinuxProcfsParser::requireNonNegativeLong);
            swapFreeKb.ifPresent(LinuxProcfsParser::requireNonNegativeLong);
            if (memTotalKb.isPresent() && memAvailableKb.isPresent()
                    && memAvailableKb.get() > memTotalKb.get()) {
                throw new IllegalArgumentException("MemAvailable exceeds MemTotal");
            }
            if (swapTotalKb.isPresent() && swapFreeKb.isPresent()
                    && swapFreeKb.get() > swapTotalKb.get()) {
                throw new IllegalArgumentException("SwapFree exceeds SwapTotal");
            }
        }

        public static MemoryUsage empty() {
            return new MemoryUsage(Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty());
        }

        /** True when every field of this record is unknown. */
        public boolean allUnknown() {
            return memTotalKb.isEmpty() && memAvailableKb.isEmpty()
                    && swapTotalKb.isEmpty() && swapFreeKb.isEmpty();
        }
    }

    /** Immutable, bounded parse of one supplied document. */
    public record ParseResult(LinuxProcfsParser.CpuUsage cpu,
                              LinuxProcfsParser.MemoryUsage memory) {

        public ParseResult {
            Objects.requireNonNull(cpu);
            Objects.requireNonNull(memory);
        }
    }

    // ------------------------------------------------------------------
    // Parsing entry points
    // ------------------------------------------------------------------

    /**
     * Parses one caller-supplied document that may contain the aggregate CPU
     * line (a line starting with the literal {@code cpu } followed by at least
     * eight unsigned integer tokens) and/or meminfo-style
     * {@code Name: value kB} lines. Unknown lines are ignored; duplicates and
     * malformed known fields make the whole document invalid.
     *
     * @throws ProcfsParseException when the document exceeds bounds, repeats a
     *         known field, or carries inconsistent memory values
     */
    public ParseResult parseDocument(String document) {
        return parseDocument(document, MAX_DOCUMENT_CHARS, MAX_DOCUMENT_LINES);
    }

    /**
     * Parses one caller-supplied document with explicit bounds. The bounds may
     * be tightened by the caller but never exceed the {@code MAX_*} constants.
     *
     * @throws ProcfsParseException when bounds are exceeded or the document is
     *         invalid as described in {@link #parseDocument(String)}
     */
    public ParseResult parseDocument(String document, int maxChars, int maxLines) {
        if (document == null) {
            throw new ProcfsParseException("Document must not be null");
        }
        if (maxChars <= 0 || maxChars > MAX_DOCUMENT_CHARS) {
            throw new ProcfsParseException("maxChars must be in (0, " + MAX_DOCUMENT_CHARS + "]");
        }
        if (maxLines <= 0 || maxLines > MAX_DOCUMENT_LINES) {
            throw new ProcfsParseException("maxLines must be in (0, " + MAX_DOCUMENT_LINES + "]");
        }
        if (document.length() > maxChars) {
            throw new ProcfsParseException("Document exceeds the character bound");
        }

        BoundedParse bounded = new BoundedParse();
        int lines = 0;
        int index = 0;
        while (index <= document.length()) {
            int newline = document.indexOf('\n', index);
            String line = newline < 0 ? document.substring(index) : document.substring(index, newline);
            index = newline < 0 ? document.length() + 1 : newline + 1;
            lines++;
            if (lines > maxLines) {
                throw new ProcfsParseException("Document exceeds the line bound");
            }
            bounded.accept(line);
            if (newline < 0) {
                break;
            }
        }
        return new ParseResult(bounded.cpuResult(), bounded.memoryResult());
    }

    /**
     * Computes the aggregate busy percentage from exactly two observations of
     * the same CPU identity. Only the first eight aggregate counters are summed;
     * guest and guest_nice are already included in user/nice and are therefore
     * never added again. A single observation never yields a percentage.
     *
     * @return the busy percentage, or empty when either observation is invalid
     *         or the elapsed first-eight-counter sum is zero
     */
    public Optional<Double> cpuBusyPercentBetween(CpuObservation before, CpuObservation after) {
        if (before == null || after == null) {
            return Optional.empty();
        }
        long[] first = before.firstEightCounters();
        long[] second = after.firstEightCounters();
        if (first == null || second == null) {
            return Optional.empty();
        }
        // Compute all deltas; reject if any counter went backwards (reset).
        long[] deltas = new long[CPU_COUNTER_COUNT];
        long totalDelta = 0;
        for (int i = 0; i < CPU_COUNTER_COUNT; i++) {
            long delta = second[i] - first[i];
            if (delta < 0) {
                // A counter that went backwards is a reset; the pair is unusable.
                return Optional.empty();
            }
            deltas[i] = delta;
            totalDelta = addSaturated(totalDelta, delta);
        }
        if (totalDelta == 0) {
            // Zero elapsed CPU time: percentage is undefined, not zero.
            return Optional.empty();
        }
        // Idle (index 3) and iowait (index 4) represent non-busy time.
        long idlePlusIowait = addSaturated(deltas[3], deltas[4]);
        long busySum = totalDelta > idlePlusIowait ? totalDelta - idlePlusIowait : 0;
        double percent = 100.0 * (double) busySum / (double) totalDelta;
        return Optional.of(roundPercent(percent));
    }

    private static double roundPercent(double percent) {
        if (percent < 0.0) {
            return 0.0;
        }
        if (percent > 100.0) {
            return 100.0;
        }
        return Math.round(percent * 1_000_000.0) / 1_000_000.0;
    }

    private static long addSaturated(long a, long b) {
        long sum = a + b;
        if (Long.compareUnsigned(sum, Long.MAX_VALUE) > 0 && a >= 0 && b >= 0) {
            // Signed overflow guard; both operands are non-negative deltas.
            return Long.MAX_VALUE;
        }
        return sum;
    }

    // ------------------------------------------------------------------
    // Internal parsing state
    // ------------------------------------------------------------------

    /** Mutable accumulator for one bounded document parse. */
    private static final class BoundedParse {
        private boolean cpuLineSeen;
        private long[] cpuFirstEight;
        private final long[] memTotalKb = new long[1];
        private final boolean[] memTotalPresent = new boolean[1];
        private final long[] memAvailableKb = new long[1];
        private final boolean[] memAvailablePresent = new boolean[1];
        private final long[] swapTotalKb = new long[1];
        private final boolean[] swapTotalPresent = new boolean[1];
        private final long[] swapFreeKb = new long[1];
        private final boolean[] swapFreePresent = new boolean[1];

        void accept(String line) {
            String trimmed = trimLine(line);
            if (trimmed.isEmpty()) {
                return;
            }
            if (trimmed.startsWith(CPU_LINE_PREFIX)) {
                acceptCpuLine(trimmed);
                return;
            }
            acceptMeminfoLine(trimmed);
        }

        private void acceptCpuLine(String line) {
            if (cpuLineSeen) {
                throw new ProcfsParseException("Duplicate aggregate cpu line");
            }
            cpuLineSeen = true;
            String remainder = line.substring(CPU_LINE_PREFIX.length());
            List<String> tokens = splitBounded(remainder);
            if (tokens.size() < CPU_COUNTER_COUNT) {
                throw new ProcfsParseException("Aggregate cpu line has fewer than eight counters");
            }
            long[] counters = new long[CPU_COUNTER_COUNT];
            for (int i = 0; i < CPU_COUNTER_COUNT; i++) {
                counters[i] = parseUnsigned(tokens.get(i), "cpu counter " + i);
            }
            cpuFirstEight = counters;
        }

        private void acceptMeminfoLine(String line) {
            int colon = line.indexOf(MEMINFO_KEY_SEPARATOR);
            if (colon <= 0) {
                // Not a "Name: value" line; unknown lines are ignored.
                return;
            }
            String key = line.substring(0, colon).trim();
            if (!isKnownMeminfoKey(key)) {
                return; // Unknown unrelated field: ignored, not rejected.
            }
            String valueText = line.substring(colon + 1).trim();
            long value = parseMeminfoValue(valueText);
            switch (key) {
                case "MemTotal" -> putOnce(memTotalPresent, memTotalKb, value);
                case "MemAvailable" -> putOnce(memAvailablePresent, memAvailableKb, value);
                case "SwapTotal" -> putOnce(swapTotalPresent, swapTotalKb, value);
                case "SwapFree" -> putOnce(swapFreePresent, swapFreeKb, value);
                default -> throw new ProcfsParseException("Unhandled meminfo key: " + key);
            }
        }

        private void putOnce(boolean[] present, long[] value, long parsed) {
            if (present[0]) {
                throw new ProcfsParseException("Duplicate known meminfo field");
            }
            present[0] = true;
            value[0] = parsed;
        }

        LinuxProcfsParser.CpuUsage cpuResult() {
            // A single aggregate line yields no percentage; two observations of
            // the same identity are required. This document may be one of them.
            return LinuxProcfsParser.CpuUsage.ofUnavailable();
        }

        LinuxProcfsParser.MemoryUsage memoryResult() {
            return new LinuxProcfsParser.MemoryUsage(
                    memTotalPresent[0] ? Optional.of(memTotalKb[0]) : Optional.empty(),
                    memAvailablePresent[0] ? Optional.of(memAvailableKb[0]) : Optional.empty(),
                    swapTotalPresent[0] ? Optional.of(swapTotalKb[0]) : Optional.empty(),
                    swapFreePresent[0] ? Optional.of(swapFreeKb[0]) : Optional.empty());
        }
    }

    // ------------------------------------------------------------------
    // Text helpers (bounded, no regex)
    // ------------------------------------------------------------------

    private static boolean isKnownMeminfoKey(String key) {
        return switch (key) {
            case "MemTotal", "MemAvailable", "SwapTotal", "SwapFree" -> true;
            default -> false;
        };
    }

    private static String trimLine(String line) {
        int start = 0;
        int end = line.length();
        while (start < end && isSpace(line.charAt(start))) {
            start++;
        }
        while (end > start && isSpace(line.charAt(end - 1))) {
            end--;
        }
        return start == 0 && end == line.length() ? line : line.substring(start, end);
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\r' || c == '\f' || c == 11;
    }

    private static List<String> splitBounded(String text) {
        List<String> tokens = new ArrayList<>();
        int index = 0;
        int length = text.length();
        while (index < length) {
            while (index < length && isSpace(text.charAt(index))) {
                index++;
            }
            if (index >= length) {
                break;
            }
            int start = index;
            while (index < length && !isSpace(text.charAt(index))) {
                index++;
            }
            tokens.add(text.substring(start, index));
            if (tokens.size() > MAX_LINE_TOKENS) {
                throw new ProcfsParseException("Line exceeds the token bound");
            }
        }
        return tokens;
    }

    /**
     * Parses a single whitespace-delimited unsigned integer token. Rejects
     * negative signs, non-digit characters, and values wider than
     * {@link #MAX_NUMBER_CHARS}.
     */
    private static long parseUnsigned(String token, String context) {
        if (token.isEmpty()) {
            throw new ProcfsParseException("Empty numeric token for " + context);
        }
        if (token.length() > MAX_NUMBER_CHARS) {
            throw new ProcfsParseException("Numeric token too wide for " + context);
        }
        long value = 0;
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c < '0' || c > '9') {
                throw new ProcfsParseException("Non-digit character in " + context + ": " + token);
            }
            value = value * 10 + (c - '0');
            // Detect signed overflow (values beyond Long.MAX_VALUE).
            if (value < 0) {
                throw new ProcfsParseException("Numeric overflow in " + context + ": " + token);
            }
        }
        return value;
    }

    /**
     * Parses a meminfo value text such as {@code "100 kB"}. The unit must be
     * present and exactly {@code kB}; a missing or unitless value, and any
     * other or malformed unit, are rejected as unsupported.
     */
    private static long parseMeminfoValue(String valueText) {
        if (valueText.isEmpty()) {
            throw new ProcfsParseException("Empty meminfo value");
        }
        // Split on the first whitespace to separate the number from the unit.
        int space = -1;
        for (int i = 0; i < valueText.length(); i++) {
            if (isSpace(valueText.charAt(i))) {
                space = i;
                break;
            }
        }
        String numberPart = space < 0 ? valueText : valueText.substring(0, space);
        String unitPart = space < 0 ? "" : valueText.substring(space + 1).trim();
        long value = parseUnsigned(numberPart, "meminfo value");
        if (!unitPart.equals("kB")) {
            throw new ProcfsParseException("Unsupported unit in meminfo value: " + unitPart);
        }
        return value;
    }

    private static void requireNonNegativeLong(Long value) {
        if (value < 0) {
            throw new IllegalArgumentException("kB values must not be negative");
        }
    }

    // ------------------------------------------------------------------
    // Public supporting types
    // ------------------------------------------------------------------

    /**
     * Thrown when a supplied document is structurally invalid: it exceeds
     * bounds, repeats a known field, or carries inconsistent values.
     */
    public static final class ProcfsParseException extends RuntimeException {
        public ProcfsParseException(String message) {
            super(message);
        }
    }

    /**
     * One observation of the eight aggregate CPU counters from the same
     * identity (e.g. one {@code /proc/stat} aggregate line at one point
     * in time). The eight values are user, nice, system, idle, iowait,
     * irq, softirq, steal — exactly the first eight columns after the
     * {@code cpu} label. Guest and guest_nice are excluded because they
     * are already included in user/nice.
     *
     * <p>The record component itself is not privately hidden (Java forbids
     * modifiers on record components), but the compact constructor copies
     * the input array and {@link #counters()} / {@link #firstEightCounters()}
     * each return a fresh copy, so callers cannot mutate the stored values
     * through any array they hold.
     *
     * @param counters eight non-negative unsigned counter values
     */
    public record CpuObservation(long[] counters) {

        public CpuObservation {
            Objects.requireNonNull(counters, "counters must not be null");
            if (counters.length != CPU_COUNTER_COUNT) {
                throw new IllegalArgumentException(
                        "Expected exactly " + CPU_COUNTER_COUNT + " counters, got " + counters.length);
            }
            for (int i = 0; i < counters.length; i++) {
                if (counters[i] < 0) {
                    throw new IllegalArgumentException("Counter " + i + " must be non-negative");
                }
            }
            // Copy the caller's array so later mutation of it cannot change
            // this observation or any CPU delta computed from it.
            counters = counters.clone();
        }

        /** Returns a defensive copy of the eight counters. */
        public long[] counters() {
            return counters.clone();
        }

        /** Returns a defensive copy of the eight counters. */
        public long[] firstEightCounters() {
            return counters.clone();
        }

        /**
         * Convenience factory that accepts eight individual values.
         */
        public static CpuObservation of(long user, long nice, long system, long idle,
                                          long iowait, long irq, long softirq, long steal) {
            return new CpuObservation(new long[]{user, nice, system, idle, iowait, irq, softirq, steal});
        }
    }
}