package tools;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Explicit little-endian primitives. No Classic World layout is implied.
 */
public final class PacketIO {

    private PacketIO() {
    }

    public static int u16(byte[] b, int offset) {
        if (offset < 0 || offset + 2 > b.length) {
            throw new IllegalArgumentException("Truncated uint16");
        }
        return (b[offset] & 255) | ((b[offset + 1] & 255) << 8);
    }

    public static byte[] readExact(InputStream in, int length) throws IOException {
        if (length < 0 || length > 65535) {
            throw new IOException("Invalid frame length: " + length);
        }
        byte[] b = new byte[length];
        int offset = 0;
        while (offset < length) {
            int n = in.read(b, offset, length - offset);
            if (n < 0) {
                throw new EOFException("Truncated frame: " + offset + "/" + length);
            }
            offset += n;
        }
        return b;
    }

    private static void write16(ByteArrayOutputStream out, int n) {
        out.write(n & 255);
        out.write((n >>> 8) & 255);
    }

    private static void write32(ByteArrayOutputStream out, long n) {
        for (int i = 0; i < 4; i++) {
            out.write((int) (n >>> (8 * i)) & 255);
        }
    }

    public static byte[] classicExperimentalHello(int versionFlags, long extra, String subversion, byte[] receiveIv, byte[] sendIv, int localeCandidate, int connectionTypeCandidate) {
        if (versionFlags < 0 || versionFlags > 65535 || extra < 0 || extra > 0xffffffffL || localeCandidate < 0 || localeCandidate > 255 || connectionTypeCandidate < 0 || connectionTypeCandidate > 255 || receiveIv.length != 4 || sendIv.length != 4) {
            throw new IllegalArgumentException("Invalid experimental hello fields");
        }
        byte[] sub = subversion.getBytes(StandardCharsets.US_ASCII);
        if (sub.length > 65517) {
            throw new IllegalArgumentException("Subversion too long");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write16(out, 18 + sub.length);
        write16(out, versionFlags);
        for (int i = 0; i < 4; i++) {
            out.write((int) (extra >>> (8 * i)) & 255);
        }
        write16(out, sub.length);
        out.write(sub, 0, sub.length);
        out.write(receiveIv, 0, 4);
        out.write(sendIv, 0, 4);
        out.write(localeCandidate);
        out.write(connectionTypeCandidate);
        return out.toByteArray();
    }

    /**
     * Alternate socket+0x48!=0 parser. Prefix mirrors common fields as an explicitly experimental
     * choice; only the common IVs drive the connection.
     */
    public static byte[] classicExperimentalAlternateHello(int versionFlags, long extra, String subversion, byte[] receiveIv, byte[] sendIv, int localeCandidate, int connectionTypeCandidate, long minimumVersion, long maximumVersion, long temporaryVersion, int unusedFlag, int appSettingCandidate) {
        byte[] normal = classicExperimentalHello(versionFlags, extra, subversion, receiveIv, sendIv, localeCandidate, connectionTypeCandidate);
        int subLength = normal.length - 20;
        int bodyLength = 46 + 2 * subLength;
        if (bodyLength > 65535 || minimumVersion < 0 || minimumVersion > 0xffffffffL || maximumVersion < 0 || maximumVersion > 0xffffffffL || temporaryVersion < 0 || temporaryVersion > 0xffffffffL || unusedFlag < 0 || unusedFlag > 255 || appSettingCandidate < 0 || appSettingCandidate > 255) {
            throw new IllegalArgumentException("Invalid alternate experimental hello fields");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write16(out, bodyLength);
        // Prefix: u16 version, string, IV1, IV2, locale, type. It has no extra u32.
        out.write(normal, 2, 2);
        out.write(normal, 8, normal.length - 8);
        // Shared normal fields, withholding its final connection type.
        out.write(normal, 2, normal.length - 3);
        write32(out, minimumVersion);
        write32(out, maximumVersion);
        write32(out, temporaryVersion);
        out.write(unusedFlag);
        out.write(appSettingCandidate);
        out.write(connectionTypeCandidate);
        return out.toByteArray();
    }

    public static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static String sha256Hex(byte[] bytes) {
        return hex(sha256().digest(bytes));
    }

    public static String hex(byte[] bytes) {
        StringBuilder s = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            s.append(String.format("%02x", b & 255));
        }
        return s.toString();
    }

    public static byte[] unhex(String value) {
        if (value == null || !value.matches("(?:[0-9a-fA-F]{2})*")) {
            throw new IllegalArgumentException("Expected even hexadecimal bytes");
        }
        byte[] b = new byte[value.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        }
        return b;
    }
}
