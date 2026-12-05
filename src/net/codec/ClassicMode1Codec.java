package net.codec;

import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * Mode 1 AES-256 OFB, validated against unchanged CEA310/CEA430 native bytes. Runtime key was
 * observed in hang-visible-01.json and independently validates all frames of the first real client
 * capture. No v83 custom transform applies. Stateless: caller supplies directional IV and advances
 * it once per full frame.
 */
public final class ClassicMode1Codec {

    private static final byte[] OBSERVED_KEY = { 15, 0, 0, 0, 27, 0, 0, 0, (byte) 197, 0, 0, 0, 70, 0, 0, 0, (byte) 243, 0, 0, 0, (byte) 190, 0, 0, 0, (byte) 255, 0, 0, 0, 117, 0, 0, 0 };

    private ClassicMode1Codec() {
    }

    public static byte[] encodeBody(byte[] plain, byte[] iv) {
        return transform(plain, iv);
    }

    public static byte[] decodeBody(byte[] encrypted, byte[] iv) {
        return transform(encrypted, iv);
    }

    private static byte[] transform(byte[] input, byte[] iv) {
        if (iv == null || iv.length != 4) {
            throw new IllegalArgumentException("Four-byte IV required");
        }
        if (input == null || input.length > ClassicSimpleCodec.MAX_FRAME_BODY) {
            throw new IllegalArgumentException("Local body limit exceeded");
        }
        try {
            Cipher aes = Cipher.getInstance("AES/ECB/NoPadding");
            aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(OBSERVED_KEY, "AES"));
            byte[] output = input.clone();
            int offset = 0;
            // Native 75D970: strict > 0xFF00 adjustment differs from header >=.
            int chunk = input.length > 0xFF00 ? 0x5AC : 0x5B0;
            while (offset < input.length) {
                int end = Math.min(input.length, offset + chunk);
                byte[] stream = new byte[16];
                for (int i = 0; i < 16; i++) {
                    stream[i] = iv[i % 4];
                }
                for (int pos = offset; pos < end; pos++) {
                    int index = (pos - offset) % 16;
                    if (index == 0) {
                        stream = aes.doFinal(stream);
                    }
                    output[pos] ^= stream[index];
                }
                offset = end;
                chunk = 0x5B4;
            }
            return output;
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("AES-256 provider unavailable", failure);
        }
    }

    public static byte[] header(int length, byte[] iv, int versionWord) {
        return ClassicSimpleCodec.header(length, iv, versionWord);
    }

    public static int headerLength(byte[] firstFourBytes) {
        return ClassicSimpleCodec.headerLength(firstFourBytes);
    }

    public static int bodyLength(byte[] header, byte[] iv, int versionWord) {
        return ClassicSimpleCodec.bodyLength(header, iv, versionWord);
    }

    public static byte[] nextIv(byte[] iv) {
        return ClassicSimpleCodec.nextIv(iv);
    }

    public static byte[] encodeFrame(byte[] plain, byte[] iv, int versionWord) {
        byte[] h = header(plain.length, iv, versionWord), body = encodeBody(plain, iv);
        byte[] result = Arrays.copyOf(h, h.length + body.length);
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
}
