package dev.abyss.parkour.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class RecoveryFileTest {
    @TempDir Path world;

    private RecoveryFile journal(String arena) {
        return new RecoveryFile(world.resolve("parkour").resolve(arena + ".nbt"));
    }

    @Test
    void freshHandleRecoversDurableBytesExactlyOnceAndRetiresAfterCallback() throws IOException {
        var file = journal("a");
        byte[] original = new byte[256 * 1024 + 7];
        new Random(42).nextBytes(original);
        byte[] supplied = original.clone();
        file.prepare(supplied);
        supplied[0]++;
        assertArrayEquals(original, Files.readAllBytes(file.path()));

        // A new handle models re-opening the journal after the server lost all in-memory state.
        var reopened = journal("a");
        reopened.recover(bytes -> {
            assertArrayEquals(original, bytes);
            assertTrue(Files.isRegularFile(reopened.path()));
        });
        assertFalse(Files.exists(file.path()));
        assertThrows(IOException.class, () -> file.recover(bytes -> fail("Unexpected second restore")));
        try (var contents = Files.list(file.path().getParent())) {
            assertEquals(0, contents.count());
        }
    }

    @Test
    void anUnresolvedSnapshotCannotBeReplacedByAnotherAttempt() throws IOException {
        var file = journal("a");
        var original = new byte[]{4, 5, 6};
        var next = new byte[]{8, 9};
        file.prepare(original);
        assertThrows(IOException.class, () -> journal("a").prepare(next));
        file.recover(bytes -> assertArrayEquals(original, bytes));
        file.prepare(next);
        file.recover(bytes -> assertArrayEquals(next, bytes));
    }

    @Test
    void failedChunkSaveAndFailedDecodeBothLeaveTheOriginalForRetry() throws IOException {
        var file = journal("a");
        var original = new byte[]{1, 2, 3};
        file.prepare(original);
        var saveFailure = new IOException("chunk save failed");
        assertSame(saveFailure, assertThrows(IOException.class, () -> file.recover(bytes -> {
            bytes[0] = 99;
            throw saveFailure;
        })));
        assertArrayEquals(original, Files.readAllBytes(file.path()));
        assertThrows(IllegalArgumentException.class, () -> journal("a").recover(bytes -> {
            throw new IllegalArgumentException("bad template");
        }));
        assertThrows(IOException.class, () -> file.prepare(new byte[]{0}));
        journal("a").recover(bytes -> assertArrayEquals(original, bytes));
        assertFalse(Files.exists(file.path()));
    }

    @Test
    void failuresInOneArenaDoNotBlockOrOverwriteAnother() throws IOException {
        var a = journal("a");
        var b = journal("b");
        a.prepare(new byte[]{1});
        b.prepare(new byte[]{2});
        assertThrows(IOException.class, () -> a.recover(bytes -> { throw new IOException("unavailable"); }));
        b.recover(bytes -> assertArrayEquals(new byte[]{2}, bytes));
        assertFalse(Files.exists(b.path()));
        a.recover(bytes -> assertArrayEquals(new byte[]{1}, bytes));
    }

    @Test
    void cannotPrepareOrRunRestoreWhenTheStoragePathIsInvalid() throws IOException {
        var file = journal("a");
        Path blocker = file.path().getParent();
        Files.writeString(blocker, "existing data");
        assertThrows(IOException.class, () -> file.prepare(new byte[]{1}));
        assertThrows(IOException.class, () -> file.recover(bytes -> fail("No valid snapshot")));
        assertEquals("existing data", Files.readString(blocker));
    }
}
