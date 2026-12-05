package net.codec;

import java.util.Arrays;
import tools.PacketIO;

/**
 * Native mode2 payload reconstruction, selected explicitly for the observed normal channel's
 * server-to-client direction. Alternate login and observed client-to-server channel frames use the
 * separate AES mode1 codec. Payload: client encode RVA 0x763b80(mode=2), decode RVA
 * 0x763a70(flag=1). Header: RVA 0x762450; reader 0x75d440. IV shuffle: RVA 0xced1e0. This class is
 * deliberately stateless: callers supply the directional IV and version word, and explicitly
 * advance the IV only after a whole packet. Client-receive advance is observed statically;
 * client-send advance timing remains outside the proven call path. No opcode or login semantics are
 * implied.
 */
public final class ClassicSimpleCodec {

    // Local resource guard, not a claim about the client's accepted maximum.
    public static final int MAX_FRAME_BODY = 1024 * 1024;

    private ClassicSimpleCodec() {
    }

    private static void validate(byte[] iv, int versionWord) {
        if (iv == null || iv.length != 4 || versionWord < 0 || versionWord > 65535) {
            throw new IllegalArgumentException("Four-byte IV and unsigned version word required");
        }
    }

    public static byte[] encodeBody(byte[] plain, byte[] iv) {
        return transform(plain, iv, 1);
    }

    public static byte[] decodeBody(byte[] encrypted, byte[] iv) {
        return transform(encrypted, iv, -1);
    }

    private static byte[] transform(byte[] input, byte[] iv, int direction) {
        validate(iv, 0);
        if (input.length > MAX_FRAME_BODY) {
            throw new IllegalArgumentException("Local body limit exceeded");
        }
        byte[] result = input.clone();
        int delta = direction * (iv[0] & 255);
        for (int i = 0; i < result.length; i++) {
            result[i] = (byte) ((result[i] & 255) + delta);
        }
        return result;
    }

    public static byte[] header(int bodyLength, byte[] iv, int versionWord) {
        validate(iv, versionWord);
        if (bodyLength < 0 || bodyLength > MAX_FRAME_BODY) {
            throw new IllegalArgumentException("Local body limit exceeded");
        }
        int h0 = versionWord ^ PacketIO.u16(iv, 2);
        byte[] header = new byte[bodyLength < 0xff00 ? 4 : 8];
        write16(header, 0, h0);
        write16(header, 2, h0 ^ (header.length == 4 ? bodyLength : 0xff00));
        if (header.length == 8) {
            write32(header, 4, bodyLength ^ h0);
        }
        return header;
    }

    public static int headerLength(byte[] firstFourBytes) {
        if (firstFourBytes.length < 4) {
            throw new IllegalArgumentException("Truncated header");
        }
        return (PacketIO.u16(firstFourBytes, 0) ^ PacketIO.u16(firstFourBytes, 2)) >= 0xff00 ? 8 : 4;
    }

    public static int bodyLength(byte[] header, byte[] iv, int expectedVersionWord) {
        validate(iv, expectedVersionWord);
        int size = headerLength(header);
        if (header.length != size) {
            throw new IllegalArgumentException("Header size does not match marker");
        }
        int h0 = PacketIO.u16(header, 0);
        if ((h0 ^ PacketIO.u16(iv, 2)) != expectedVersionWord) {
            throw new IllegalArgumentException("IV/version header mismatch");
        }
        long length = size == 4 ? (h0 ^ PacketIO.u16(header, 2)) : (read32(header, 4) ^ h0);
        if (length < 0 || length > MAX_FRAME_BODY) {
            throw new IllegalArgumentException("Local body limit exceeded");
        }
        return (int) length;
    }

    public static byte[] encodeFrame(byte[] plain, byte[] iv, int versionWord) {
        byte[] h = header(plain.length, iv, versionWord), body = encodeBody(plain, iv), result = Arrays.copyOf(h, h.length + body.length);
        System.arraycopy(body, 0, result, h.length, body.length);
        return result;
    }

    public static byte[] decodeFrame(byte[] frame, byte[] iv, int expectedVersionWord) {
        int hsize = headerLength(frame);
        if (frame.length < hsize) {
            throw new IllegalArgumentException("Truncated extended header");
        }
        int length = bodyLength(Arrays.copyOf(frame, hsize), iv, expectedVersionWord);
        if (frame.length != hsize + length) {
            throw new IllegalArgumentException("Truncated frame or trailing bytes");
        }
        return decodeBody(Arrays.copyOfRange(frame, hsize, frame.length), iv);
    }

    public static byte[] nextIv(byte[] iv) {
        validate(iv, 0);
        return ClassicIv.next(iv);
    }

    private static void write16(byte[] bytes, int offset, int n) {
        bytes[offset] = (byte) n;
        bytes[offset + 1] = (byte) (n >>> 8);
    }

    private static void write32(byte[] bytes, int offset, int n) {
        for (int i = 0; i < 4; i++) {
            bytes[offset + i] = (byte) (n >>> (8 * i));
        }
    }

    private static long read32(byte[] bytes, int offset) {
        return (bytes[offset] & 255L) | ((bytes[offset + 1] & 255L) << 8) | ((bytes[offset + 2] & 255L) << 16) | ((bytes[offset + 3] & 255L) << 24);
    }
}
