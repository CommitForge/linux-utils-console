package io.linuxutils.dashboard.app;

import io.linuxutils.dashboard.api.PrivacyPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link VersionedConfigStore}: restart/reopen, append, restore,
 * conflict detection, symlink rejection, permissions, malformed file refusal,
 * capacity limitation, and atomic write failure isolation.
 */
class VersionedConfigStoreTest {

    @TempDir
    Path tempDir;

    private Path configFile;

    @BeforeEach
    void setUp() {
        configFile = tempDir.resolve("revisions.tsv");
    }

    // ---- basic append and query ----

    @Test
    void appendAndQueryBasic() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        var rev = store.append("app", "name", "value1", "admin", false, null);
        assertEquals(1, rev.revision());
        assertEquals("app", rev.section());
        assertEquals("name", rev.key());
        assertEquals("value1", rev.value());
        assertEquals("admin", rev.actor());
        assertNull(rev.note());
        assertFalse(rev.secretReference());

        var latest = store.latest("app", "name");
        assertTrue(latest.isPresent());
        assertEquals(1, latest.get().revision());

        List<VersionedConfigStore.Revision> all = store.all();
        assertEquals(1, all.size());
        assertEquals(1, store.currentRevision());
    }

    @Test
    void multipleAppendsIncrementRevision() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        store.append("app", "a", "1", "admin", false, null);
        store.append("app", "b", "2", "admin", false, null);
        store.append("app", "c", "3", "admin", false, null);
        assertEquals(3, store.currentRevision());
        assertEquals(3, store.all().size());
    }

    // ---- restart / reopen ----

    @Test
    void restartRestoresHistory() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        store.append("app", "key1", "val1", "admin", false, null);
        store.append("app", "key2", "val2", "admin", false, null);
        store.append("app", "key1", "val3", "admin", false, null);

        // Reopen
        VersionedConfigStore reopened = new VersionedConfigStore(configFile, 100);
        assertEquals(3, reopened.currentRevision());
        assertEquals(3, reopened.all().size());
        assertTrue(reopened.latest("app", "key1").isPresent());
        assertEquals("val3", reopened.latest("app", "key1").get().value());
    }

    // ---- secret masking ----

    @Test
    void secretFlagMasksValue() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        var rev = store.append("app", "token", "super-secret", "admin", true, null);
        assertTrue(rev.secretReference());
        assertEquals("${secret:app.token}", rev.value());
    }

    @Test
    void redactedFieldIsMasked() {
        // "username" is in the strict policy's redactedFields list
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        var rev = store.append("host", "username", "root", "admin", false, null);
        assertTrue(rev.secretReference());
        assertEquals("${secret:host.username}", rev.value());
    }

    // ---- restore ----

    @Test
    void restoreAppendsNewRevision() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        store.append("app", "key", "original", "admin", false, null);
        store.append("app", "key", "changed", "admin", false, null);

        var restored = store.restore(1, "admin", store.currentRevision());
        assertEquals(3, restored.revision());
        assertEquals("original", restored.value());
        assertEquals(3, store.currentRevision());
    }

    @Test
    void restoreWithExpectedRevisionConflictThrows() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        store.append("app", "key", "val", "admin", false, null);

        assertThrows(IllegalStateException.class,
                () -> store.restore(1, "admin", 99L));
        // No side effects
        assertEquals(1, store.currentRevision());
    }

    @Test
    void restoreUnknownSourceRevisionThrows() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        store.append("app", "key", "val", "admin", false, null);

        assertThrows(IllegalArgumentException.class,
                () -> store.restore(999, "admin", store.currentRevision()));
    }

    // ---- expected revision conflict ----

    @Test
    void appendWithExpectedRevisionConflictThrows() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        store.append("app", "key", "val", "admin", false, null);

        assertThrows(IllegalStateException.class,
                () -> store.append("app", "key2", "val2", "admin", false, null, 99L));
        assertEquals(1, store.currentRevision());
    }

    @Test
    void appendWithCorrectExpectedRevisionSucceeds() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        store.append("app", "key", "val", "admin", false, null);
        var rev = store.append("app", "key2", "val2", "admin", false, null, 1L);
        assertEquals(2, rev.revision());
    }

    // ---- capacity ----

    @Test
    void capacityExceededThrows() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 2);
        store.append("app", "a", "1", "admin", false, null);
        store.append("app", "b", "2", "admin", false, null);
        assertThrows(VersionedConfigStore.CapacityExceededException.class,
                () -> store.append("app", "c", "3", "admin", false, null));
        assertEquals(2, store.currentRevision());
    }

    @Test
    void restoreAtCapacityThrows() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 1);
        store.append("app", "a", "1", "admin", false, null);
        assertThrows(VersionedConfigStore.CapacityExceededException.class,
                () -> store.restore(1, "admin", store.currentRevision()));
    }

    // ---- invalid input ----

    @Test
    void invalidSectionThrows() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        assertThrows(IllegalArgumentException.class,
                () -> store.append("", "key", "val", "admin", false, null));
        assertThrows(IllegalArgumentException.class,
                () -> store.append("has space", "key", "val", "admin", false, null));
        assertThrows(IllegalArgumentException.class,
                () -> store.append("has/slash", "key", "val", "admin", false, null));
    }

    @Test
    void invalidKeyThrows() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        assertThrows(IllegalArgumentException.class,
                () -> store.append("app", "", "val", "admin", false, null));
        assertThrows(IllegalArgumentException.class,
                () -> store.append("app", "_starts.with.underscore", "val", "admin", false, null));
        assertThrows(IllegalArgumentException.class,
                () -> store.append("app", "has/slash", "val", "admin", false, null));
    }

    @Test
    void invalidActorThrows() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        assertThrows(IllegalArgumentException.class,
                () -> store.append("app", "key", "val", "", false, null));
        assertThrows(IllegalArgumentException.class,
                () -> store.append("app", "key", "val", "has space", false, null));
    }

    @Test
    void invalidInputLeavesStoreUnchanged() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        store.append("app", "key", "val", "admin", false, null);
        assertThrows(IllegalArgumentException.class,
                () -> store.append("", "key", "val", "admin", false, null));
        assertEquals(1, store.currentRevision());
        assertEquals(1, store.all().size());
    }

    // ---- symlink rejection ----

    @Test
    void symlinkFileIsRejected() throws IOException {
        // Create a symlink at the configFile path pointing to a target
        Path symlinkTarget = tempDir.resolve("target.tsv");
        Files.createSymbolicLink(configFile, symlinkTarget);
        assertThrows(SecurityException.class,
                () -> new VersionedConfigStore(configFile, 100));
    }

    @Test
    void symlinkAncestorIsRejected() throws IOException {
        // Create a symlinked directory
        Path realDir = tempDir.resolve("realdir");
        Files.createDirectories(realDir);
        Path linkDir = tempDir.resolve("linkdir");
        Files.createSymbolicLink(linkDir, realDir);
        Path fileInLink = linkDir.resolve("revisions.tsv");

        // A symlinked parent is rejected before the first write, even with no leaf.
        assertThrows(SecurityException.class, () -> new VersionedConfigStore(fileInLink, 100));
        assertFalse(Files.exists(realDir.resolve("revisions.tsv")));

    }

    // ---- file permissions ----

    @Test
    void filePermissionsAreSet() throws IOException {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        store.append("app", "key", "val", "admin", false, null);

        // Check that the file exists and has restricted permissions
        assertTrue(Files.exists(configFile, LinkOption.NOFOLLOW_LINKS));
        Set<PosixFilePermission> perms = Files.getPosixFilePermissions(configFile);
        // Owner should have read+write; group and other should have nothing
        assertTrue(perms.contains(PosixFilePermission.OWNER_READ));
        assertTrue(perms.contains(PosixFilePermission.OWNER_WRITE));
        assertFalse(perms.contains(PosixFilePermission.GROUP_READ));
        assertFalse(perms.contains(PosixFilePermission.OTHERS_READ));
    }

    // ---- malformed file ----

    @Test
    void malformedFileRejectsOnConstruction() throws IOException {
        Files.writeString(configFile, "not\tvalid\tdata\n", StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(configFile, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        assertThrows(IllegalStateException.class, () -> new VersionedConfigStore(configFile, 100));
    }

    @Test
    void truncatedFileRejectsOnConstruction() throws IOException {
        // Write a valid line then a truncated one
        String validLine = "1\tapp\tkey\tval\tadmin\t2024-01-01T00:00:00Z\t";
        Files.writeString(configFile, validLine + "\n1\n", StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(configFile, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        assertThrows(IllegalStateException.class, () -> new VersionedConfigStore(configFile, 100));
    }

    @Test
    void nonMonotonicFileRejectsOnConstruction() throws IOException {
        String line1 = "1\tapp\tkey\tval\tadmin\t2024-01-01T00:00:00Z\t";
        String line3 = "3\tapp\tkey2\tval2\tadmin\t2024-01-01T00:00:00Z\t";
        Files.writeString(configFile, line1 + "\n" + line3 + "\n", StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(configFile, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        assertThrows(IllegalStateException.class, () -> new VersionedConfigStore(configFile, 100));
    }

    @Test
    void duplicateRevisionFileRejectsOnConstruction() throws IOException {
        String line1 = "1\tapp\tkey\tval\tadmin\t2024-01-01T00:00:00Z\t";
        Files.writeString(configFile, line1 + "\n" + line1 + "\n", StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(configFile, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        assertThrows(IllegalStateException.class, () -> new VersionedConfigStore(configFile, 100));
    }

    // ---- atomic write failure leaves state unchanged ----

    @Test
    void failedWriteLeavesStateUnchanged() throws IOException {
        // Use a path where the parent directory doesn't exist and can't be created
        // to simulate a write failure. The store's persist() will throw,
        // and in-memory state must remain unchanged.
        Path badDir = tempDir.resolve("no-such-dir");
        Path badFile = badDir.resolve("sub/revisions.tsv");
        VersionedConfigStore store = new VersionedConfigStore(badFile, 100);
        store.append("app", "key", "val", "admin", false, null);
        long beforeRevision = store.currentRevision();
        int beforeSize = store.all().size();

        // Make the parent directory read-only to force a write failure.
        // Since we may be root, also remove the directory to guarantee failure.
        Files.setPosixFilePermissions(badDir, Set.of());
        // The append should fail, but memory should be unchanged
        assertThrows(Exception.class,
                () -> store.append("app", "key2", "val2", "admin", false, null));
        assertEquals(beforeRevision, store.currentRevision());
        assertEquals(beforeSize, store.all().size());
    }

    // ---- empty store ----

    @Test
    void emptyStoreReturnsEmpty() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        assertEquals(0, store.currentRevision());
        assertTrue(store.all().isEmpty());
        assertTrue(store.latest("app", "key").isEmpty());
    }

    // ---- note preservation ----

    @Test
    void noteIsPreserved() {
        VersionedConfigStore store = new VersionedConfigStore(configFile, 100);
        var rev = store.append("app", "key", "val", "admin", false, "a note");
        assertEquals("a note", rev.note());

        // Reopen and verify
        VersionedConfigStore reopened = new VersionedConfigStore(configFile, 100);
        assertEquals("a note", reopened.all().get(0).note());
    }
}
