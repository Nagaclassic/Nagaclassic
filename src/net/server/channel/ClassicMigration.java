package net.server.channel;

import constants.ServerConstants;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import net.RecvOpcode;
import net.server.PrivatePendingFiles;
import tools.DatabaseConnection;

/**
 * Observed native C2S 0x7D and private, one-use local pending bindings. No network/DB access. A
 * listener must enforce loopback scope and DB ownership before treating the consumed binding as
 * authenticated. Never log Request.token.
 */
public final class ClassicMigration {

    public static final long MAX_AGE_MS = 60000;
    public static final int MAX_EXTENSION_BYTES = 4096;
    private static final Object STORE_LOCK = new Object();
    private static final String PENDING = "channel-migration-pending.properties";

    private ClassicMigration() {
    }

    public static final class Request {

        public final long accountId, characterId, token;
        public final int bodyLength, extensionLength;

        private Request(long account, long character, long token, int length, int extension) {
            accountId = account;
            characterId = character;
            this.token = token;
            bodyLength = length;
            extensionLength = extension;
        }

        /**
         * Deliberately excludes token, seed, opaque state and device data.
         */
        public Map<String, Long> metadata() {
            Map<String, Long> m = new LinkedHashMap<String, Long>();
            m.put("opcode", (long) RecvOpcode.PLAYER_LOGGEDIN.getValue());
            m.put("account_id", accountId);
            m.put("character_id", characterId);
            m.put("body_length", (long) bodyLength);
            m.put("extension_length", (long) extensionLength);
            return Collections.unmodifiableMap(m);
        }
    }

    public static final class Binding {

        public final long accountId, characterId;
        public final int channel;

        private Binding(long account, long character, int channel) {
            accountId = account;
            characterId = character;
            this.channel = channel;
        }
    }

    public enum Failure {

        MISSING,
        EXPIRED,
        MISMATCH,
        INVALID_PENDING,
        ALREADY_PENDING
    }

    public static final class Rejected extends IOException {

        public final Failure reason;

        private Rejected(Failure reason) {
            super("Migration rejected: " + reason.name());
            this.reason = reason;
        }
    }

    /** Channel migration tokens are local only: the channel listener must bind IPv4 loopback. */
    public static void requireLocalScope(java.net.InetAddress bind) {
        if (bind == null || !"127.0.0.1".equals(bind.getHostAddress())) {
            throw new IllegalArgumentException("Migration requires an IPv4 loopback channel listener");
        }
    }

    public static Request parse(byte[] packet) throws IOException {
        if (packet == null || packet.length < 71 || packet.length > 71 + MAX_EXTENSION_BYTES) {
            throw new IOException("Invalid migration packet size");
        }
        ByteBuffer b = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        if ((b.getShort(0) & 65535) != RecvOpcode.PLAYER_LOGGEDIN.getValue()) {
            throw new IOException("Expected migration opcode");
        }
        long account = u32(b, 6), character = u32(b, 10);
        if (account == 0 || character == 0) {
            throw new IOException("Invalid migration identity range");
        }
        long seed = u32(b, 40), encodedLength = u32(b, 44), encoded = u32(b, 48);
        if ((encodedLength ^ seed) != 4) {
            throw new IOException("Unsupported migration token length");
        }
        long token = (((encoded ^ seed) + (seed >>> 6) + 642576789L + seed + 642576788L) & 0xffffffffL) ^ 0xa0a0b0b0L;
        long extension = u32(b, 52);
        if (extension > MAX_EXTENSION_BYTES || packet.length != 71 + extension) {
            throw new IOException("Invalid migration extension length or trailing bytes");
        }
        // 166E0B0 writes a vector, D07D80 one byte, D07000/CF0440 u32/u16/u64.
        // Both observed native branches write version 100. Other fields are opaque.
        if (u32(b, 57 + (int) extension) != ServerConstants.VERSION) {
            throw new IOException("Unsupported migration client version");
        }
        return new Request(account, character, token, packet.length, (int) extension);
    }

    private static long u32(ByteBuffer b, int offset) {
        return b.getInt(offset) & 0xffffffffL;
    }

    public static void issue(long accountId, long characterId, int channel, long token) throws IOException {
        issue(pendingPath(), accountId, characterId, channel, token, System.currentTimeMillis());
    }

    public static Binding consume(Request request) throws IOException {
        return consume(pendingPath(), request, System.currentTimeMillis());
    }

    public static void cancel(long accountId, long characterId, long token) throws IOException {
        Path pending = pendingPath();
        locked(pending, () -> {
            if (Files.exists(pending, LinkOption.NOFOLLOW_LINKS)) {
                Pending binding = readPending(pending);
                if (binding.account == accountId && binding.character == characterId && binding.token == token) {
                    Files.delete(pending);
                }
            }
            return null;
        });
    }

    private static Path pendingPath() throws IOException {
        return DatabaseConnection.getPrivatePath(PENDING).toAbsolutePath().normalize();
    }

    private static <T> T locked(Path pending, PrivatePendingFiles.LockedAction<T> action) throws IOException {
        return PrivatePendingFiles.locked(pending, STORE_LOCK, "Invalid private migration path", action);
    }

    static void issue(final Path pending, final long account, final long character, final int channel, final long token, final long now) throws IOException {
        validate(account, character, channel, token);
        if (now < 0) {
            throw new IllegalArgumentException("Invalid migration clock");
        }
        locked(pending, () -> {
            if (Files.exists(pending, LinkOption.NOFOLLOW_LINKS)) {
                Pending old = readPending(pending);
                // A newer selection by the same account replaces its unused one (the client did not
                // reach the channel, e.g. after a failed return to login); another account must wait.
                if (!expired(old, now) && old.account != account) {
                    throw new Rejected(Failure.ALREADY_PENDING);
                }
                Files.delete(pending);
            }
            String text = "account=" + account + "\ncharacter=" + character + "\nchannel=" + channel + "\ntoken=" + token + "\ncreated_ms=" + now + "\n";
            PrivatePendingFiles.writeAtomic(pending, "channel-migration-", text, false);
            return null;
        });
    }

    static Binding consume(final Path pending, final Request request, final long now) throws IOException {
        if (request == null || now < 0) {
            throw new IllegalArgumentException("Invalid migration request or clock");
        }
        return locked(pending, () -> {
            if (!Files.exists(pending, LinkOption.NOFOLLOW_LINKS)) {
                throw new Rejected(Failure.MISSING);
            }
            Pending p = readPending(pending);
            if (expired(p, now)) {
                Files.delete(pending);
                throw new Rejected(Failure.EXPIRED);
            }
            if (p.account != request.accountId || p.character != request.characterId || p.token != request.token) {
                throw new Rejected(Failure.MISMATCH);
            }
            // Delete under the cross-process lock before releasing authorization material.
            // Failure to delete throws and returns no binding. There is no reusable token
            // in Binding.
            Files.delete(pending);
            return new Binding(p.account, p.character, p.channel);
        });
    }

    private static boolean expired(Pending p, long now) {
        return now < p.created || now - p.created > MAX_AGE_MS;
    }

    private static void validate(long account, long character, int channel, long token) {
        if (account < 1 || account > 0xffffffffL || character < 1 || character > 0xffffffffL || channel < 0 || channel >= ServerConstants.CHANNELS || token < 0 || token > 0xffffffffL) {
            throw new IllegalArgumentException("Invalid migration binding ranges");
        }
    }

    private static final class Pending {

        final long account, character, token, created;
        final int channel;

        Pending(long a, long c, int ch, long t, long created) {
            account = a;
            character = c;
            channel = ch;
            token = t;
            this.created = created;
        }
    }

    private static Pending readPending(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new Rejected(Failure.INVALID_PENDING);
        }
        byte[] bytes = new byte[2049];
        int used = 0;
        try (InputStream in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            while (used < bytes.length) {
                int n = in.read(bytes, used, bytes.length - used);
                if (n < 0) {
                    break;
                }
                used += n;
            }
            if (used > 2048) {
                throw new Rejected(Failure.INVALID_PENDING);
            }
            Properties p = new Properties();
            p.load(new ByteArrayInputStream(bytes, 0, used));
            try {
                if (p.size() != 5) {
                    throw new IllegalArgumentException();
                }
                long account = number(p, "account"), character = number(p, "character"), ch = number(p, "channel");
                long token = number(p, "token"), created = number(p, "created_ms");
                if (ch > 4 || created < 0) {
                    throw new IllegalArgumentException();
                }
                validate(account, character, (int) ch, token);
                return new Pending(account, character, (int) ch, token, created);
            } catch (IllegalArgumentException failure) {
                throw new Rejected(Failure.INVALID_PENDING);
            } finally {
                p.clear();
            }
        } catch (IllegalArgumentException malformedProperties) {
            throw new Rejected(Failure.INVALID_PENDING);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private static long number(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || !value.matches("[0-9]{1,19}")) {
            throw new IllegalArgumentException();
        }
        return Long.parseLong(value);
    }
}
