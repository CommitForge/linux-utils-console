package io.linuxutils.dashboard.app;

import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class StorageSafetyTest {
    @TempDir Path directory;
    Path file() { return directory.resolve("settings.tsv"); }
    VersionedConfigStore store() { return new VersionedConfigStore(file(), 100); }
    void privateFile(String text) throws Exception {
        Files.writeString(file(), text);
        Files.setPosixFilePermissions(file(), PosixFilePermissions.fromString("rw-------"));
    }

    @Test void malformedUnicodeCannotChangeStoredValueDuringEncoding() throws Exception {
        var store = store();store.append("appearance", "theme", "dark", "admin", false, null);
        byte[] before = Files.readAllBytes(file());
        assertThrows(IllegalArgumentException.class, () -> store.append("appearance", "theme", "\uD800", "admin", false, null));
        assertThrows(IllegalArgumentException.class, () -> store.append("appearance", "theme", "light", "admin", false, "\uDC00"));
        assertArrayEquals(before, Files.readAllBytes(file()));assertEquals(1, store.currentRevision());
    }

    @Test void negativeRestoreAndAppendCannotBypassRevisionCheck() throws Exception {
        var store = store();store.append("appearance", "theme", "dark", "admin", false, null);
        byte[] before = Files.readAllBytes(file());
        assertThrows(IllegalArgumentException.class, () -> store.restore(1, "admin", -1));
        assertThrows(IllegalArgumentException.class, () -> store.append("appearance", "theme", "light", "admin", false, null, -1));
        assertEquals(1, store.currentRevision());assertArrayEquals(before, Files.readAllBytes(file()));
    }

    @Test void secretReferencesCannotBeRestoredAsIfTheyContainedCredentials() {
        var store = store();store.append("app", "token", "synthetic-secret", "admin", true, null);
        assertThrows(IllegalArgumentException.class, () -> store.restore(1, "admin", 1));
        assertEquals(1, store.currentRevision());
    }

    @Test void sharedParentPermissionsAreNeverChanged() throws Exception {
        Path shared = directory.resolve("shared");Files.createDirectory(shared);
        Files.setPosixFilePermissions(shared, PosixFilePermissions.fromString("rwxr-xr-x"));
        assertThrows(SecurityException.class, () -> new VersionedConfigStore(shared.resolve("settings.tsv"), 100));
        assertEquals(PosixFilePermissions.fromString("rwxr-xr-x"), Files.getPosixFilePermissions(shared));
        assertFalse(Files.exists(shared.resolve("settings.tsv")));
    }

    @Test void absentLeafUnderLinkedParentIsRejectedImmediately() throws Exception {
        Path linked = directory.resolve("link");Files.createSymbolicLink(linked, directory);
        assertThrows(SecurityException.class, () -> new VersionedConfigStore(linked.resolve("missing.tsv"), 100));
        assertFalse(Files.exists(directory.resolve("missing.tsv")));
    }

    @Test void parentSubstitutionBeforeWriteDoesNotTouchTarget() throws Exception {
        Path parent = directory.resolve("parent");Files.createDirectory(parent, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        var store = new VersionedConfigStore(parent.resolve("settings.tsv"), 100);
        Files.delete(parent);Files.createSymbolicLink(parent, directory);
        assertThrows(SecurityException.class, () -> store.append("app", "name", "value", "admin", false, null));
        assertEquals(0, store.currentRevision());assertFalse(Files.exists(file()));
    }

    @Test void hardlinkOnExistingFileBlocksReadsAndFurtherWrites() throws Exception {
        var store = store();store.append("app", "name", "before", "admin", false, null);
        byte[] before = Files.readAllBytes(file());Files.createLink(directory.resolve("alias"), file());
        assertThrows(SecurityException.class, this::store);
        assertThrows(SecurityException.class, () -> store.append("app", "name", "after", "admin", false, null));
        assertArrayEquals(before, Files.readAllBytes(file()));assertEquals(1, store.currentRevision());
    }

    @Test void fifoIsRejectedBeforeOpening() throws Exception {
        Process process = new ProcessBuilder("mkfifo", "--", file().toString()).start();
        assertEquals(0, process.waitFor());
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> assertThrows(SecurityException.class, this::store));
    }

    @Test void fileTooLargeIsRejectedWithoutReadingContent() throws Exception {
        try (var file = new java.io.RandomAccessFile(file().toFile(), "rw")) { file.setLength(10L * 1024 * 1024 + 1); }
        Files.setPosixFilePermissions(file(), PosixFilePermissions.fromString("rw-------"));
        assertThrows(IllegalStateException.class, this::store);
    }

    @Test void literalBackslashSequencesAndEmailActorRoundtrip() {
        var store = store();String note = "literal \\n and \\t and \\\\";
        store.append("app", "name", "測定値", "admin@example.invalid", false, note);
        var loaded = store();assertEquals(note, loaded.all().getFirst().note());
        assertEquals("admin@example.invalid", loaded.all().getFirst().actor());
        assertEquals("測定値", loaded.all().getFirst().value());
    }

    @Test void malformedRowsAndEscapesAreRejectedAfterRealPermissionChecks() throws Exception {
        String row = "1\tapp\tname\tvalue\tadmin\t2026-01-01T00:00:00Z\t";
        for (String content : new String[]{row + "\textra\n", row, row + "\n\n", row + "invalid\\n\n"}) {
            privateFile(content);assertThrows(IllegalStateException.class, this::store);
        }
    }

    @Test void failedWriteLeavesDiskAndMemoryUnchanged() throws Exception {
        var store = store();store.append("app", "name", "before", "admin", false, null);
        byte[] before = Files.readAllBytes(file());
        Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("r-x------"));
        try {
            assertThrows(SecurityException.class, () -> store.append("app", "name", "after", "admin", false, null));
            assertEquals(1, store.currentRevision());assertArrayEquals(before, Files.readAllBytes(file()));
        } finally { Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------")); }
    }

    @Test void journalWithMoreRowsThanCapacityCannotLoad() {
        var store = store();store.append("app", "name", "one", "admin", false, null);
        store.append("app", "name", "two", "admin", false, null);
        assertThrows(IllegalStateException.class, () -> new VersionedConfigStore(file(), 1));
    }

    @Test void newDirectoriesAndJournalArePrivate() throws Exception {
        Path nested = directory.resolve("new/nested/settings.tsv");
        var store = new VersionedConfigStore(nested, 100);store.append("app", "name", "one", "admin", false, null);
        assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(nested.getParent()));
        assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(nested.getParent().getParent()));
        assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(nested));
    }
}
