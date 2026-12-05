// Credits: NagasakiGG
package provider.wz;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Reader for the ".ms" data packs of newer clients (Data/Packs/Mob_00000.ms, Skill_00000.ms), format version 4.
 * A pack holds WZ IMG files: the decrypted bytes of an entry are an ordinary WZ image that WzProperties reads
 * like one inside a .wz archive. Read-only; the client files are not changed.
 *
 * Format reference (layout, key derivation, constants): WzComparerR2 by Kagamia Studio, MIT license,
 * WzComparerR2.WzLib/Ms_FileV2.cs and Ms_ImageV2.cs (https://github.com/Kagamia/WzComparerR2). This is an
 * independent Java implementation; each step is checked by the header hash and every entry checksum.
 *
 * Layout: a random prefix (length from the lower-case file name), the version byte, a salt, then a
 * ChaCha20-encrypted header (hash, entry count) and entry table (name, checksum, flags, position in 1 KiB
 * units, sizes, a 16-byte entry key). Only the first 1 KiB of each entry is encrypted.
 */
public final class MsPack {

    static final int VERSION = 4;
    private static final int[] OBSCURE = { 0x7B, 0x2F, 0x35, 0x48, 0x43, 0x95, 0x02, 0xB9, 0xAE, 0x91, 0xA6, 0xE1, 0xD8, 0xD6, 0x24, 0xB4, 0x33, 0x10, 0x1D, 0x3D, 0xC1, 0xBB, 0xC6, 0xF4,
            0xA5, 0xFE, 0xB3, 0x69, 0x6B, 0x56, 0xE4, 0x75 };
    private static final int MAX_ENTRIES = 100000, MAX_NAME = 512;

    /** One packed WZ image. */
    public static final class Entry {

        public final String name;
        final int checksum, flags, start, size, sizeAligned;
        final byte[] key;

        Entry(String name, int checksum, int flags, int start, int size, int sizeAligned, byte[] key) {
            this.name = name;
            this.checksum = checksum;
            this.flags = flags;
            this.start = start;
            this.size = size;
            this.sizeAligned = sizeAligned;
            this.key = key;
        }
    }

    public final String salt;
    public final List<Entry> entries;
    private final byte[] data;
    private final long dataStart;

    private MsPack(byte[] data, String salt, List<Entry> entries, long dataStart) {
        this.data = data;
        this.salt = salt;
        this.entries = Collections.unmodifiableList(entries);
        this.dataStart = dataStart;
    }

    /** Indexes a .ms pack from disk without keeping its full archive payload in memory. */
    public static MsPack open(Path file) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            return readSource(new WzInput.PagedFileSource(channel), null, file.getFileName().toString());
        }
    }

    /** Parses a pack; fileName is its base name (the key depends on it). */
    public static MsPack read(byte[] data, String fileName) throws IOException {
        return readSource(new WzInput.ArraySource(data), data, fileName);
    }

    private static MsPack readSource(WzInput.Source source, byte[] retainedData, String fileName) throws IOException {
        String name = fileName.toLowerCase(Locale.ROOT);
        int nameSum = 0;
        for (int i = 0; i < name.length(); i++) {
            nameSum += name.charAt(i);
        }
        int prefix = nameSum % 312 + 30;
        int totalLength = source.length();
        if (totalLength < prefix + 5) {
            throw new IOException("Truncated .ms header");
        }
        int[] random = new int[prefix];
        for (int i = 0; i < prefix; i++) {
            random[i] = (((byte) source.readByte(i)) >> 1) & 0xff;
        }
        int encodedVersion = source.readByte(prefix);
        int version = encodedVersion ^ random[0];
        if (version != VERSION) {
            throw new IOException("Unsupported .ms version " + version);
        }
        int hashedSaltLength = readInt32(source, prefix + 1);
        int saltLength = (hashedSaltLength & 0xff) ^ random[0];
        int saltStart = prefix + 5;
        if (saltLength > prefix || totalLength < saltStart + saltLength * 2 + 8) {
            throw new IOException("Invalid .ms salt");
        }
        StringBuilder salt = new StringBuilder();
        long saltWords = 0;
        for (int i = 0; i < saltLength; i++) {
            int low = source.readByte(saltStart + 2 * i);
            int high = source.readByte(saltStart + 2 * i + 1);
            int a = random[i] ^ low;
            salt.append((char) ((((a | 0x4B) << 1) - a - 75) & 0xffff));
            saltWords += low | (high << 8);
        }
        int headerStart = saltStart + saltLength * 2;
        String keyed = name + salt;
        int length = keyed.length();
        byte[] headerKey = new byte[32], tableKey = new byte[32];
        for (int i = 0; i < 32; i++) {
            headerKey[i] = (byte) ((keyed.charAt(i % length) + i) ^ OBSCURE[i]);
            tableKey[i] = (byte) ((i + (i % 3 + 2) * keyed.charAt(length - 1 - i % length)) ^ OBSCURE[i]);
        }
        Reader header = new Reader(source, headerStart, headerKey, new byte[12], 0);
        int hash = header.int32();
        int count = header.int32();
        if (hash != (int) (hashedSaltLength + encodedVersion + version + count + saltWords)) {
            throw new IOException("Invalid .ms header hash");
        }
        if (count < 0 || count > MAX_ENTRIES) {
            throw new IOException("Invalid .ms entry count " + count);
        }
        Reader table = new Reader(source, headerStart + 8 + (nameSum * 3) % 212 + 64, tableKey, new byte[12], 0);
        List<Entry> entries = new ArrayList<>(count);
        for (int e = 0; e < count; e++) {
            int chars = table.int32();
            if (chars < 1 || chars > MAX_NAME) {
                throw new IOException("Invalid .ms entry name");
            }
            String entryName = new String(table.bytes(chars * 2), StandardCharsets.UTF_16LE);
            int checksum = table.int32(), flags = table.int32(), start = table.int32(), size = table.int32(), sizeAligned = table.int32();
            int unknown1 = table.int32();
            table.int32();
            byte[] key = table.bytes(16);
            table.int32();
            table.int32();
            int calculated = flags + start + size + sizeAligned + unknown1;
            for (byte b : key) {
                calculated += b & 0xff;
            }
            if (calculated != checksum || start < 0 || size < 0 || sizeAligned < size) {
                throw new IOException("Invalid .ms entry checksum: " + entryName);
            }
            entries.add(new Entry(entryName, checksum, flags, start, size, sizeAligned, key));
        }
        long dataStart = (table.position + 1023) / 1024 * 1024;
        for (Entry entry : entries) {
            if (dataStart + (long) entry.start * 1024 + entry.size > totalLength) {
                throw new IOException(".ms entry outside the pack: " + entry.name);
            }
        }
        return new MsPack(retainedData, salt.toString(), entries, dataStart);
    }

    private static int readInt32(WzInput.Source source, int offset) throws IOException {
        return source.readByte(offset)
                | (source.readByte(offset + 1) << 8)
                | (source.readByte(offset + 2) << 16)
                | (source.readByte(offset + 3) << 24);
    }

    /** The WZ IMG bytes of an entry from a file-backed index. */
    public byte[] image(Path file, Entry entry) throws IOException {
        long offset = dataStart + (long) entry.start * 1024;
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            return decryptImage(entry, WzInput.readChannelRange(channel, offset, entry.size));
        }
    }

    /** The WZ IMG bytes of an entry. */
    public byte[] image(Entry entry) {
        if (data == null) {
            throw new IllegalStateException("Use MsPack.image(Path, Entry) for indexed packs");
        }
        int offset = (int) (dataStart + (long) entry.start * 1024);
        return decryptImage(entry, java.util.Arrays.copyOfRange(data, offset, offset + entry.size));
    }

    private byte[] decryptImage(Entry entry, byte[] image) {
        long hash = 0x811C9DC5L;
        for (int i = 0; i < salt.length(); i++) {
            hash = ((hash ^ salt.charAt(i)) * 0x01000193L) & 0xffffffffL;
        }
        String digitsText = Long.toString(hash);
        int digitCount = digitsText.length();
        int[] digits = new int[digitCount];
        for (int i = 0; i < digitCount; i++) {
            digits[i] = digitsText.charAt(i) - '0';
        }
        String name = entry.name;
        byte[] key = new byte[32];
        for (int i = 0; i < 32; i++) {
            int factor = digits[i % digitCount] % 2 + (entry.key[(digits[(i + 2) % digitCount] + i) % 16] & 0xff) + (digits[(i + 1) % digitCount] + i) % 5;
            key[i] = (byte) ((name.charAt(i % name.length()) * factor + i) ^ OBSCURE[i]);
        }
        long hash2 = hash >>> 1, hash3 = hash2 ^ 0x6C;
        byte[] seed = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putInt((int) hash).putInt((int) hash2).putInt((int) hash3).array();
        int a = 0, b = 0, c = 90, d = 0;
        for (int i = 0; i < 12; i++) {
            seed[i] ^= (byte) (d + 11 * (i / 11) + (c ^ (i >> 2)) + (a ^ b));
            d--;
            a += 8;
            b += 17;
            c += 43;
        }
        byte[] nonce = new byte[12];
        System.arraycopy(seed, 0, nonce, 4, 8);
        int counter = ByteBuffer.wrap(seed, 8, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
        int encrypted = Math.min(entry.size, 1024);
        byte[] stream = new byte[64];
        for (int at = 0; at < encrypted; at += 64) {
            ChaCha20.block(key, counter++, nonce, stream);
            for (int i = 0; i < 64 && at + i < encrypted; i++) {
                image[at + i] ^= stream[i];
            }
        }
        return image;
    }

    /**
     * The table reader of the reference implementation: a ChaCha20 stream whose block counter starts over at 0
     * when a read ends exactly at the end of a 64-byte block (the pack was written the same way).
     */
    private static final class Reader {

        final WzInput.Source data;
        final byte[] key, nonce;
        final byte[] block = new byte[64];
        int position, used = 64, counter;

        Reader(WzInput.Source data, int position, byte[] key, byte[] nonce, int counter) {
            this.data = data;
            this.position = position;
            this.key = key;
            this.nonce = nonce;
            this.counter = counter;
        }

        byte[] bytes(int count) throws IOException {
            if (count < 0 || position + count > data.length()) {
                throw new IOException("Truncated .ms table");
            }
            byte[] out = new byte[count];
            for (int i = 0; i < count; i++) {
                if (used == 64) {
                    ChaCha20.block(key, counter++, nonce, block);
                    used = 0;
                }
                out[i] = (byte) (data.readByte(position++) ^ block[used++]);
            }
            if (used == 64) {
                counter = 0;
            }
            return out;
        }

        int int32() throws IOException {
            return ByteBuffer.wrap(bytes(4)).order(ByteOrder.LITTLE_ENDIAN).getInt();
        }
    }

    /** ChaCha20 block function (RFC 8439: 20 rounds, 32-bit counter, 96-bit nonce). */
    static final class ChaCha20 {

        private ChaCha20() {
        }

        static void block(byte[] key, int counter, byte[] nonce, byte[] out) {
            int[] s = new int[16];
            s[0] = 0x61707865;
            s[1] = 0x3320646e;
            s[2] = 0x79622d32;
            s[3] = 0x6b206574;
            ByteBuffer k = ByteBuffer.wrap(key).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < 8; i++) {
                s[4 + i] = k.getInt(i * 4);
            }
            s[12] = counter;
            ByteBuffer n = ByteBuffer.wrap(nonce).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < 3; i++) {
                s[13 + i] = n.getInt(i * 4);
            }
            int[] w = s.clone();
            for (int round = 0; round < 10; round++) {
                quarter(w, 0, 4, 8, 12);
                quarter(w, 1, 5, 9, 13);
                quarter(w, 2, 6, 10, 14);
                quarter(w, 3, 7, 11, 15);
                quarter(w, 0, 5, 10, 15);
                quarter(w, 1, 6, 11, 12);
                quarter(w, 2, 7, 8, 13);
                quarter(w, 3, 4, 9, 14);
            }
            ByteBuffer o = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < 16; i++) {
                o.putInt(i * 4, w[i] + s[i]);
            }
        }

        private static void quarter(int[] x, int a, int b, int c, int d) {
            x[a] += x[b];
            x[d] = Integer.rotateLeft(x[d] ^ x[a], 16);
            x[c] += x[d];
            x[b] = Integer.rotateLeft(x[b] ^ x[c], 12);
            x[a] += x[b];
            x[d] = Integer.rotateLeft(x[d] ^ x[a], 8);
            x[c] += x[d];
            x[b] = Integer.rotateLeft(x[b] ^ x[c], 7);
        }
    }
}
