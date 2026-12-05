// Credits: NagasakiGG
package tools.test;

import static tools.test.Reflect.t;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * .ms data pack reader (format 4): the ChaCha20 block against RFC 8439 section 2.3.2, and a small pack built
 * here (two entries, one longer than the encrypted first KiB) read back to the original bytes.
 */
final class MsPackCases {

    private static final String OWNER = "provider.wz.MsPack";
    private static final int[] OBSCURE = { 0x7B, 0x2F, 0x35, 0x48, 0x43, 0x95, 0x02, 0xB9, 0xAE, 0x91, 0xA6, 0xE1, 0xD8, 0xD6, 0x24, 0xB4, 0x33, 0x10, 0x1D, 0x3D, 0xC1, 0xBB, 0xC6, 0xF4,
            0xA5, 0xFE, 0xB3, 0x69, 0x6B, 0x56, 0xE4, 0x75 };

    private MsPackCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("wz.msPack.chacha20Rfc8439", MsPackCases::rfcVector);
        c.put("wz.msPack.roundTrip", MsPackCases::roundTrip);
    }

    private static Method block() throws Exception {
        Method m = Reflect.type(OWNER + "$ChaCha20").getDeclaredMethod("block", byte[].class, int.class, byte[].class, byte[].class);
        m.setAccessible(true);
        return m;
    }

    private static byte[] rfcVector() throws Exception {
        byte[] key = new byte[32];
        for (int i = 0; i < 32; i++) {
            key[i] = (byte) i;
        }
        byte[] nonce = { 0, 0, 0, 9, 0, 0, 0, 0x4a, 0, 0, 0, 0 };
        byte[] out = new byte[64];
        block().invoke(null, key, 1, nonce, out);
        return out;
    }

    /** Keystream with the table reader's rule: the counter restarts at 0 after a read ending on a block end. */
    private static final class Stream {

        final byte[] key;
        final byte[] block = new byte[64];
        int used = 64, counter;
        final ByteArrayOutputStream out = new ByteArrayOutputStream();

        Stream(byte[] key) {
            this.key = key;
        }

        void write(byte[] plain) throws Exception {
            for (byte b : plain) {
                if (used == 64) {
                    block().invoke(null, key, counter++, new byte[12], block);
                    used = 0;
                }
                out.write(b ^ block[used++]);
            }
            if (used == 64) {
                counter = 0;
            }
        }

        void int32(int value) throws Exception {
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array());
        }
    }

    private static byte[] roundTrip() throws Exception {
        String file = "test_00000.ms";
        String salt = "aB3x";
        String[] names = { "Mob/0000001.img", "Mob/Sub/0000002.img" };
        byte[][] payloads = { payload(300, 1), payload(2500, 2) };
        int nameSum = 0;
        for (char ch : file.toCharArray()) {
            nameSum += ch;
        }
        int prefix = nameSum % 312 + 30;
        ByteArrayOutputStream pack = new ByteArrayOutputStream();
        byte[] randomRaw = new byte[prefix];
        for (int i = 0; i < prefix; i++) {
            randomRaw[i] = (byte) (i * 37 + 11);
        }
        int[] random = new int[prefix];
        for (int i = 0; i < prefix; i++) {
            random[i] = (randomRaw[i] >> 1) & 0xff;
        }
        pack.write(randomRaw);
        int encodedVersion = 4 ^ random[0];
        pack.write(encodedVersion);
        int hashedSaltLength = (salt.length() ^ random[0]) | 0x1200;
        pack.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(hashedSaltLength).array());
        long saltWords = 0;
        for (int i = 0; i < salt.length(); i++) {
            int a = -1;
            for (int candidate = 0; candidate < 256; candidate++) {
                if (((((candidate | 0x4B) << 1) - candidate - 75) & 0xffff) == salt.charAt(i)) {
                    a = candidate;
                    break;
                }
            }
            if (a < 0) {
                throw new IllegalStateException("No salt encoding for " + salt.charAt(i));
            }
            int low = a ^ random[i];
            pack.write(low);
            pack.write(0x5a);
            saltWords += low | 0x5a << 8;
        }
        int headerStart = pack.size();
        String keyed = file + salt;
        int length = keyed.length();
        byte[] headerKey = new byte[32], tableKey = new byte[32];
        for (int i = 0; i < 32; i++) {
            headerKey[i] = (byte) ((keyed.charAt(i % length) + i) ^ OBSCURE[i]);
            tableKey[i] = (byte) ((i + (i % 3 + 2) * keyed.charAt(length - 1 - i % length)) ^ OBSCURE[i]);
        }
        Stream header = new Stream(headerKey);
        header.int32((int) (hashedSaltLength + encodedVersion + 4 + names.length + saltWords));
        header.int32(names.length);
        pack.write(header.out.toByteArray());
        int tableStart = headerStart + 8 + (nameSum * 3) % 212 + 64;
        while (pack.size() < tableStart) {
            pack.write(0);
        }
        Stream table = new Stream(tableKey);
        int start = 0;
        for (int e = 0; e < names.length; e++) {
            byte[] key = new byte[16];
            for (int i = 0; i < 16; i++) {
                key[i] = (byte) (e * 31 + i * 7);
            }
            int size = payloads[e].length, aligned = (size + 1023) / 1024 * 1024, flags = 0, unknown1 = 5;
            int checksum = flags + start + size + aligned + unknown1;
            for (byte b : key) {
                checksum += b & 0xff;
            }
            table.int32(names[e].length());
            table.write(names[e].getBytes(StandardCharsets.UTF_16LE));
            for (int value : new int[] { checksum, flags, start, size, aligned, unknown1, 0 }) {
                table.int32(value);
            }
            table.write(key);
            table.int32(0);
            table.int32(0);
            start += aligned / 1024;
        }
        pack.write(table.out.toByteArray());
        while (pack.size() % 1024 != 0) {
            pack.write(0);
        }
        for (byte[] payload : payloads) {
            pack.write(payload);
            for (int pad = payload.length; pad % 1024 != 0; pad++) {
                pack.write(0);
            }
        }
        byte[] bytes = pack.toByteArray();
        // The entry data cipher is a XOR stream: applying the reader's decryption to the plain payloads
        // gives the stored form, which then reads back to the payloads.
        Object parsed = Reflect.call(OWNER, "read", t(byte[].class, String.class), bytes, file);
        Method image = parsed.getClass().getDeclaredMethod("image", Reflect.type(OWNER + "$Entry"));
        image.setAccessible(true);
        List<?> entries = (List<?>) parsed.getClass().getField("entries").get(parsed);
        int dataStart = bytes.length - (1024 + 3072);
        int offset = dataStart;
        for (Object entry : entries) {
            byte[] stored = (byte[]) image.invoke(parsed, entry);
            System.arraycopy(stored, 0, bytes, offset, stored.length);
            offset += (stored.length + 1023) / 1024 * 1024;
        }
        Object reread = Reflect.call(OWNER, "read", t(byte[].class, String.class), bytes, file);
        StringBuilder out = new StringBuilder("salt=" + reread.getClass().getField("salt").get(reread) + "\n");
        int e = 0;
        for (Object entry : (List<?>) reread.getClass().getField("entries").get(reread)) {
            byte[] plain = (byte[]) image.invoke(reread, entry);
            out.append(entry.getClass().getField("name").get(entry)).append(" size=").append(plain.length)
               .append(" equal=").append(java.util.Arrays.equals(plain, payloads[e++])).append('\n');
        }
        bytes[headerStart] ^= 1;
        try {
            Reflect.call(OWNER, "read", t(byte[].class, String.class), bytes, file);
            out.append("tampered=read\n");
        } catch (java.io.IOException rejected) {
            out.append("tampered=").append(rejected.getMessage()).append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] payload(int size, int seed) {
        byte[] b = new byte[size];
        for (int i = 0; i < size; i++) {
            b[i] = (byte) (i * seed + seed * 13);
        }
        return b;
    }
}
