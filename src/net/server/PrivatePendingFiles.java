// Credits: NagasakiGG
package net.server;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

/**
 * Cross-process file-locked, atomic-publish storage helpers for sensitive private state files
 * ({@link LoginTransition}, {@link net.server.channel.ClassicMigration}).
 */
public final class PrivatePendingFiles {

    @FunctionalInterface
    public interface LockedAction<T> {

        T run() throws IOException;
    }

    private PrivatePendingFiles() {
    }

    public static <T> T locked(Path pending, Object processLock, String invalidMessage, LockedAction<T> action) throws IOException {
        Path parent = pending.getParent();
        if (!pending.isAbsolute() || parent == null || !Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(pending)) {
            throw new IOException(invalidMessage);
        }
        Path lock = pending.resolveSibling(pending.getFileName() + ".lock");
        synchronized (processLock) {
            try (FileChannel channel = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                    FileLock held = channel.lock()) {
                return action.run();
            }
        }
    }

    public static void writeAtomic(Path pending, String tempPrefix, String asciiContent, boolean replaceExisting) throws IOException {
        Path temp = Files.createTempFile(pending.getParent(), tempPrefix, ".tmp");
        try {
            byte[] bytes = asciiContent.getBytes(StandardCharsets.US_ASCII);
            try (FileChannel out = FileChannel.open(temp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) {
                    out.write(buffer);
                }
                out.force(true);
            } finally {
                Arrays.fill(bytes, (byte) 0);
            }
            if (replaceExisting) {
                Files.move(temp, pending, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(temp, pending, StandardCopyOption.ATOMIC_MOVE);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
