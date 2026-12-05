// Credits: NagasakiGG
package net.server;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import tools.DatabaseConnection;
import tools.PacketIO;

/**
 * Return from the channel to the login server after logout, as MoopleDEV's LOGIN_SERVER_TRANSITION state.
 * RETURN_TO_LOGIN carries a string that the Classic client keeps (CWvsContext+3318, 18.11 +3200). With it the
 * client skips the password dialog, re-requests the world list (SERVERLIST_REREQUEST) and then sends
 * CHARLIST_REQUEST of type 1 with that string (captured 2026-11-23: u32 1 at offset 6, string at offset 10)
 * for the world and channel it left. The server makes the string a one-time random token: when the channel
 * session that sent it has closed (character saved, out of the world), the channel stores account, channel
 * and token for the client's address. The login server consumes the binding once, within MAX_AGE_MS, only
 * for the same address and token.
 *
 * Login and channel run as separate processes, so the bindings live in one private file (like
 * ClassicMigration), keyed by address. No database state. Never log the token.
 */
public final class LoginTransition {

    public static final long MAX_AGE_MS = 60000;
    private static final int MAX_ENTRIES = 256;
    private static final String PENDING = "login-transition-pending.properties";
    private static final Object STORE_LOCK = new Object();
    private static final SecureRandom RANDOM = new SecureRandom();

    private LoginTransition() {
    }

    /** Why a binding was not consumed. */
    public enum Failure {

        MISSING,
        EXPIRED,
        MISMATCH,
        INVALID_PENDING
    }

    public static final class Rejected extends IOException {

        public final Failure reason;

        Rejected(Failure reason) {
            super("Login transition rejected: " + reason.name());
            this.reason = reason;
        }
    }

    /** Account and channel of a consumed binding. */
    public static final class Binding {

        public final long accountId;
        public final int world, channel;

        Binding(long accountId, int world, int channel) {
            this.accountId = accountId;
            this.world = world;
            this.channel = channel;
        }
    }

    /** A fresh token for RETURN_TO_LOGIN: 16 hex digits. */
    public static String newToken() {
        byte[] bytes = new byte[8];
        RANDOM.nextBytes(bytes);
        return PacketIO.hex(bytes);
    }

    public static void issue(long accountId, int world, int channel, String token, String address) throws IOException {
        issue(pendingPath(), accountId, world, channel, token, address, System.currentTimeMillis());
    }

    /** Whether an unexpired binding exists for this address (answers the world list re-request). */
    public static boolean pending(String address) throws IOException {
        return pending(pendingPath(), address, System.currentTimeMillis());
    }

    /** The binding of this address if the token matches; it is deleted before it is returned. */
    public static Binding consume(String address, String token) throws IOException {
        return consume(pendingPath(), address, token, System.currentTimeMillis());
    }

    private static Path pendingPath() throws IOException {
        return DatabaseConnection.getPrivatePath(PENDING).toAbsolutePath().normalize();
    }

    static void issue(Path pending, long account, int world, int channel, String token, String address, long now) throws IOException {
        if (account < 1 || account > 0xffffffffL || world < 0 || world > 255 || channel < 0 || channel > 255 || now < 0 || token == null || !token.matches("[0-9a-f]{16}")) {
            throw new IllegalArgumentException("Invalid login transition account, channel, token or clock");
        }
        String key = key(address);
        locked(pending, () -> {
            Map<String, Entry> entries = read(pending);
            entries.values().removeIf(entry -> expired(entry.created, now));
            entries.put(key, new Entry(account, world, channel, token, now));
            if (entries.size() > MAX_ENTRIES) {
                throw new IOException("Too many pending login transitions");
            }
            write(pending, entries);
            return null;
        });
    }

    static boolean pending(Path pending, String address, long now) throws IOException {
        String key = key(address);
        return locked(pending, () -> {
            Entry entry = read(pending).get(key);
            return entry != null && !expired(entry.created, now);
        });
    }

    static Binding consume(Path pending, String address, String token, long now) throws IOException {
        if (now < 0) {
            throw new IllegalArgumentException("Invalid login transition clock");
        }
        String key = key(address);
        return locked(pending, () -> {
            Map<String, Entry> entries = read(pending);
            Entry entry = entries.remove(key);
            boolean pruned = entries.values().removeIf(other -> expired(other.created, now));
            if (entry == null) {
                if (pruned) {
                    write(pending, entries);
                }
                throw new Rejected(Failure.MISSING);
            }
            // One attempt: the binding is deleted under the cross-process lock whatever the outcome.
            write(pending, entries);
            if (expired(entry.created, now)) {
                throw new Rejected(Failure.EXPIRED);
            }
            if (token == null || !MessageDigest.isEqual(entry.token.getBytes(StandardCharsets.US_ASCII), token.getBytes(StandardCharsets.US_ASCII))) {
                throw new Rejected(Failure.MISMATCH);
            }
            return new Binding(entry.account, entry.world, entry.channel);
        });
    }

    private static boolean expired(long created, long now) {
        return now < created || now - created > MAX_AGE_MS;
    }

    /** IPv4 or IPv6 literal as Socket#getInetAddress().getHostAddress() writes it. */
    static String key(String address) {
        if (address == null || !address.matches("[0-9A-Fa-f:.%]{2,64}")) {
            throw new IllegalArgumentException("Invalid client address");
        }
        return address.toLowerCase(java.util.Locale.ROOT).replace(':', '_').replace('%', '-');
    }

    private static final class Entry {

        final long account, created;
        final int world, channel;
        final String token;

        Entry(long account, int world, int channel, String token, long created) {
            this.account = account;
            this.world = world;
            this.channel = channel;
            this.token = token;
            this.created = created;
        }
    }

    private static <T> T locked(Path pending, PrivatePendingFiles.LockedAction<T> action) throws IOException {
        return PrivatePendingFiles.locked(pending, STORE_LOCK, "Invalid private login transition path", action);
    }

    private static Map<String, Entry> read(Path pending) throws IOException {
        Map<String, Entry> entries = new TreeMap<>();
        if (!Files.exists(pending, LinkOption.NOFOLLOW_LINKS)) {
            return entries;
        }
        if (!Files.isRegularFile(pending, LinkOption.NOFOLLOW_LINKS) || Files.size(pending) > 64 * 1024) {
            throw new Rejected(Failure.INVALID_PENDING);
        }
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(pending, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = new byte[(int) Files.size(pending)];
            int used = 0;
            while (used < bytes.length) {
                int n = in.read(bytes, used, bytes.length - used);
                if (n < 0) {
                    break;
                }
                used += n;
            }
            properties.load(new ByteArrayInputStream(bytes, 0, used));
            Arrays.fill(bytes, (byte) 0);
        } catch (IllegalArgumentException malformed) {
            throw new Rejected(Failure.INVALID_PENDING);
        }
        for (String name : properties.stringPropertyNames()) {
            String[] parts = properties.getProperty(name).split(",");
            if (parts.length != 5 || !parts[0].matches("[0-9]{1,10}") || !parts[1].matches("[0-9]{1,3}") || !parts[2].matches("[0-9]{1,3}")
                || !parts[3].matches("[0-9a-f]{16}") || !parts[4].matches("[0-9]{1,19}") || !name.matches("[0-9a-f_.\\-]{2,64}")) {
                throw new Rejected(Failure.INVALID_PENDING);
            }
            entries.put(name, new Entry(Long.parseLong(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), parts[3], Long.parseLong(parts[4])));
        }
        return entries;
    }

    private static void write(Path pending, Map<String, Entry> entries) throws IOException {
        if (entries.isEmpty()) {
            Files.deleteIfExists(pending);
            return;
        }
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, Entry> entry : entries.entrySet()) {
            Entry e = entry.getValue();
            text.append(entry.getKey()).append('=').append(e.account).append(',').append(e.world).append(',').append(e.channel).append(',').append(e.token).append(',').append(e.created).append('\n');
        }
        PrivatePendingFiles.writeAtomic(pending, "login-transition-", text.toString(), true);
    }
}
