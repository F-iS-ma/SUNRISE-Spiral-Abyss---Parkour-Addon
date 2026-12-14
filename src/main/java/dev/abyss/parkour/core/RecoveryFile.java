package dev.abyss.parkour.core;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/** A single arena's undo record. Never replace an unresolved snapshot. */
public record RecoveryFile(Path path) {
    @FunctionalInterface
    public interface Restore {
        void apply(byte[] snapshot) throws IOException;
    }

    public void prepare(byte[] snapshot) throws IOException {
        Files.createDirectories(path.getParent());
        if (Files.exists(path)) throw new IOException("Unresolved terrain journal " + path);
        Path temp = Files.createTempFile(path.getParent(), "writing-", ".tmp");
        try {
            try (FileChannel out = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                var bytes = ByteBuffer.wrap(snapshot);
                while (bytes.hasRemaining()) out.write(bytes);
                out.force(true);
            }
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE);
            syncDirectory();
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** The callback must finish the chunk save before the journal is retired. */
    public void recover(Restore restore) throws IOException {
        restore.apply(Files.readAllBytes(path));
        Files.delete(path);
        syncDirectory();
    }

    private void syncDirectory() {
        try (FileChannel dir = FileChannel.open(path.getParent(), StandardOpenOption.READ)) {
            dir.force(true);
        } catch (IOException | UnsupportedOperationException ignored) {
            // Directory fsync is unavailable on some file systems (notably Windows).
        }
    }
}
