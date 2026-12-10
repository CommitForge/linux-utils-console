package io.linuxutils.dashboard.app;

import io.linuxutils.dashboard.api.Display;
import io.linuxutils.dashboard.api.PrivacyPolicy;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.*;

/**
 * Bounded, single-writer configuration journal. Atomic replacement precedes memory
 * publication. Directory sync is attempted separately: atomicity is not a promise
 * of power-loss durability. Callers must not run multiple writers for the same path.
 * Private parent permissions prevent other OS users from changing journal entries;
 * this is not a sandbox against another process running as the same OS user.
 */
public final class VersionedConfigStore {
    private static final int MAX_FILE_BYTES = 10 * 1024 * 1024;
    private static final Set<PosixFilePermission> DIRECTORY = PosixFilePermissions.fromString("rwx------");
    private static final Set<PosixFilePermission> FILE = PosixFilePermissions.fromString("rw-------");

    public record Revision(long revision, String section, String key, String value,
                           String actor, Instant createdAt, String note) {
        public Revision {
            if (revision < 1) throw new IllegalArgumentException("Positive revision required");
            section = field(section);
            key = field(key);
            if (actor == null || !actor.matches("[A-Za-z0-9][A-Za-z0-9_.@-]{0,253}"))
                throw new IllegalArgumentException("Invalid audit identity");
            value = Display.text(value, 4096);
            note = Display.optionalText(note, 200);
            Objects.requireNonNull(createdAt);
            if (!StandardCharsets.UTF_8.newEncoder().canEncode(value)
                    || (note != null && !StandardCharsets.UTF_8.newEncoder().canEncode(note)))
                throw new IllegalArgumentException("Settings text must be valid Unicode");
        }
        public boolean secretReference() { return value.startsWith("${secret:"); }
    }

    private final Path file;
    private final long maxRevisions;
    private final PrivacyPolicy privacyPolicy;
    private List<Revision> history = List.of();
    private boolean directorySyncConfirmed;

    public VersionedConfigStore(Path file, long maxRevisions) {
        this(file, maxRevisions, PrivacyPolicy.strict());
    }
    public VersionedConfigStore(Path file, long maxRevisions, PrivacyPolicy privacyPolicy) {
        Objects.requireNonNull(file);
        rejectLinks(file.toAbsolutePath());
        this.file = file.toAbsolutePath().normalize();
        if (maxRevisions < 1 || maxRevisions > 10_000)
            throw new IllegalArgumentException("History capacity must be 1 through 10000");
        this.maxRevisions = maxRevisions;
        this.privacyPolicy = Objects.requireNonNull(privacyPolicy);
        try {
            inspect(false);
            if (Files.exists(this.file, LinkOption.NOFOLLOW_LINKS)) {
                byte[] bytes;
                try (var input = Files.newInputStream(this.file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                    bytes = input.readNBytes(MAX_FILE_BYTES + 1);
                }
                if (bytes.length > MAX_FILE_BYTES) throw new IllegalStateException("Journal exceeds byte limit");
                String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
                if (!text.isEmpty() && !text.endsWith("\n")) throw new IllegalStateException("Incomplete journal row");
                String[] rows = text.split("\n", -1);
                if (rows.length - 1 > maxRevisions) throw new IllegalStateException("Journal exceeds revision limit");
                List<Revision> loaded = new ArrayList<>();
                for (int i = 0; i < rows.length - 1; i++) {
                    Revision entry = parse(rows[i]);
                    if (entry.revision() != i + 1L) throw new IllegalStateException("Invalid revision sequence");
                    loaded.add(entry);
                }
                history = List.copyOf(loaded);
            }
        } catch (IOException error) { throw new UncheckedIOException("Unable to load settings", error); }
    }

    public synchronized long currentRevision() { return history.isEmpty() ? 0 : history.getLast().revision(); }
    public synchronized List<Revision> all() { return history; }
    public synchronized boolean directorySyncConfirmed() { return directorySyncConfirmed; }
    public synchronized Optional<Revision> latest(String section, String key) {
        return history.reversed().stream().filter(r -> r.section().equals(section) && r.key().equals(key)).findFirst();
    }

    public synchronized Revision append(String section, String key, String value,
            String actor, boolean secret, String note) {
        return append(section, key, value, actor, secret, note, currentRevision());
    }
    public synchronized Revision append(String section, String key, String value,
            String actor, boolean secret, String note, long expectedRevision) {
        checkRevision(expectedRevision);
        if (history.size() >= maxRevisions) throw new CapacityExceededException("Settings history is full");
        field(section); field(key); Objects.requireNonNull(value);
        String stored = secret || !privacyPolicy.permits(section + "." + key)
                ? "${secret:" + section + "." + key + "}" : value;
        Revision entry = new Revision(currentRevision() + 1, section, key, stored, actor, Instant.now(), note);
        List<Revision> next = new ArrayList<>(history);
        next.add(entry);
        List<Revision> snapshot = List.copyOf(next); // allocate before publication
        boolean synced = persist(snapshot);
        history = snapshot;
        directorySyncConfirmed = synced;
        return entry;
    }
    public synchronized Revision restore(long sourceRevision, String actor, long expectedRevision) {
        checkRevision(expectedRevision);
        Revision source = history.stream().filter(r -> r.revision() == sourceRevision).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown revision"));
        if (source.secretReference()) throw new IllegalArgumentException("Secret references cannot restore secret values");
        return append(source.section(), source.key(), source.value(), actor, false,
                "Restored revision " + sourceRevision, expectedRevision);
    }
    private void checkRevision(long expected) {
        if (expected < 0) throw new IllegalArgumentException("Non-negative expected revision required");
        if (expected != currentRevision()) throw new IllegalStateException("Settings revision conflict");
    }

    private boolean persist(List<Revision> snapshot) {
        Path temporary = null;
        try {
            inspect(true);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            for (Revision r : snapshot) {
                String row = r.revision() + "\t" + r.section() + "\t" + r.key() + "\t" + r.value()
                        + "\t" + r.actor() + "\t" + r.createdAt() + "\t" + escape(r.note()) + "\n";
                byte[] bytes = row.getBytes(StandardCharsets.UTF_8);
                if (output.size() + bytes.length > MAX_FILE_BYTES) throw new IllegalStateException("Journal exceeds byte limit");
                output.writeBytes(bytes);
            }
            temporary = Files.createTempFile(file.getParent(), ".settings-", ".tmp",
                    PosixFilePermissions.asFileAttribute(FILE));
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                ByteBuffer buffer = ByteBuffer.wrap(output.toByteArray());
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            inspect(false); // reject substituted links or unsafe targets before publication
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            temporary = null;
            // No failing chmod or other bookkeeping after publication: memory must agree with disk.
            try (FileChannel directory = FileChannel.open(file.getParent(), StandardOpenOption.READ)) {
                directory.force(true);
                return true;
            } catch (IOException | RuntimeException unsupportedSync) { return false; }
        } catch (IOException error) { throw new UncheckedIOException("Unable to save settings", error); }
        finally {
            if (temporary != null) try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
        }
    }

    private void inspect(boolean createParent) throws IOException {
        rejectLinks(file);
        Path parent = file.getParent();
        if (createParent) Files.createDirectories(parent, PosixFilePermissions.asFileAttribute(DIRECTORY));
        rejectLinks(file);
        if (Files.exists(parent, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)
                    || !Files.getPosixFilePermissions(parent, LinkOption.NOFOLLOW_LINKS).equals(DIRECTORY))
                throw new SecurityException("Settings require a private directory; existing permissions are unchanged");
        }
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return;
        BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile() || ((Number) Files.getAttribute(file, "unix:nlink", LinkOption.NOFOLLOW_LINKS)).longValue() != 1)
            throw new SecurityException("Settings require a regular single-link file");
        if (!Files.getPosixFilePermissions(file, LinkOption.NOFOLLOW_LINKS).equals(FILE))
            throw new SecurityException("Settings file must have owner-only read/write permissions");
        if (attributes.size() > MAX_FILE_BYTES) throw new IllegalStateException("Journal exceeds byte limit");
    }
    private static void rejectLinks(Path path) {
        for (Path current = path; current != null; current = current.getParent())
            if (Files.isSymbolicLink(current)) throw new SecurityException("Settings path contains a symbolic link");
    }
    private static String field(String value) {
        if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,119}"))
            throw new IllegalArgumentException("Invalid settings field");
        return value;
    }
    private static Revision parse(String row) {
        String[] parts = row.split("\t", -1);
        if (parts.length != 7) throw new IllegalStateException("Invalid journal row");
        try {
            return new Revision(Long.parseLong(parts[0]), parts[1], parts[2], parts[3], parts[4],
                    Instant.parse(parts[5]), unescape(parts[6]));
        } catch (IllegalArgumentException | java.time.DateTimeException error) {
            throw new IllegalStateException("Invalid journal row", error);
        }
    }
    private static String escape(String text) { return text == null ? "" : text.replace("\\", "\\\\"); }
    private static String unescape(String text) {
        if (text.isEmpty()) return null;
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') {
                if (++i >= text.length() || text.charAt(i) != '\\') throw new IllegalStateException("Invalid journal escape");
            }
            result.append(c);
        }
        return result.toString();
    }
    public static final class CapacityExceededException extends IllegalStateException {
        public CapacityExceededException(String message) { super(message); }
    }
}
