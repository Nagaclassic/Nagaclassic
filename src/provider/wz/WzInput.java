// Credits: NagasakiGG
package provider.wz;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Bounded little-endian reader for the verified Classic PKG1, zero-IV string format.
 */
final class WzInput {

    interface Source {

        int length();

        int readByte(int position) throws IOException;
    }

    static final class ArraySource implements Source {

        private final byte[] bytes;

        ArraySource(byte[] bytes) {
            this.bytes = bytes;
        }

        @Override
        public int length() {
            return bytes.length;
        }

        @Override
        public int readByte(int position) {
            return bytes[position] & 255;
        }
    }

    /** Single-page buffered reader over a FileChannel so indexing large archives reads only headers/tables. */
    static final class PagedFileSource implements Source {

        private static final int PAGE_SIZE = 65536;
        private final FileChannel channel;
        private final int length;
        private final byte[] page = new byte[PAGE_SIZE];
        private final ByteBuffer buffer = ByteBuffer.wrap(page);
        private long pageStart = -1L;
        private int pageLength;

        PagedFileSource(FileChannel channel) throws IOException {
            this.channel = channel;
            long size = channel.size();
            if (size > Integer.MAX_VALUE) {
                throw new IOException("Archive exceeds 2 GiB bounded WZ limit: " + size);
            }
            this.length = (int) size;
        }

        @Override
        public int length() {
            return length;
        }

        @Override
        public int readByte(int position) throws IOException {
            if (position < 0 || position >= length) {
                throw new IOException("WZ read out of bounds: " + position);
            }
            long start = pageStart;
            if (start < 0 || position < start || position >= start + pageLength) {
                start = (position / (long) PAGE_SIZE) * PAGE_SIZE;
                buffer.clear();
                int toRead = (int) Math.min(PAGE_SIZE, length - start);
                buffer.limit(toRead);
                long cursor = start;
                while (buffer.hasRemaining()) {
                    int n = channel.read(buffer, cursor);
                    if (n < 0) {
                        throw new EOFException("Unexpected EOF at " + cursor);
                    }
                    cursor += n;
                }
                pageStart = start;
                pageLength = toRead;
            }
            return page[(int) (position - start)] & 255;
        }
    }

    static byte[] readChannelRange(FileChannel channel, long offset, int size) throws IOException {
        byte[] out = new byte[size];
        ByteBuffer buf = ByteBuffer.wrap(out);
        long cursor = offset;
        while (buf.hasRemaining()) {
            int n = channel.read(buf, cursor);
            if (n < 0) {
                throw new EOFException("Unexpected EOF reading range at " + cursor);
            }
            cursor += n;
        }
        return out;
    }

    static final int MAX_COUNT = 500000;
    static final int MAX_DEPTH = 128;
    private static final int MAX_STRING_BYTES = 4 * 1024 * 1024;
    final Source source;
    final int lower;

    int position;

    int upper;

    WzInput(byte[] bytes, int position, int lower, int upper) {
        this(new ArraySource(bytes), position, lower, upper);
    }

    WzInput(Source source, int position, int lower, int upper) {
        this.source = source;
        this.position = position;
        this.lower = lower;
        this.upper = upper;
    }

    void require(int count) throws IOException {
        if (count < 0 || position < lower || position > upper - count) {
            throw new IOException("WZ read exceeds its container at offset " + position);
        }
    }

    void skip(int count) throws IOException {
        require(count);
        position += count;
    }

    int u8() throws IOException {
        require(1);
        return source.readByte(position++);
    }

    int i8() throws IOException {
        return (byte) u8();
    }

    int u16() throws IOException {
        return u8() | (u8() << 8);
    }

    int i16() throws IOException {
        return (short) u16();
    }

    int i32() throws IOException {
        return u16() | (u16() << 16);
    }

    long u32() throws IOException {
        return i32() & 0xffffffffL;
    }

    long i64() throws IOException {
        return u32() | (u32() << 32);
    }

    int compact() throws IOException {
        int value = i8();
        return value == -128 ? i32() : value;
    }

    long compactLong() throws IOException {
        int value = i8();
        return value == -128 ? i64() : value;
    }

    int count() throws IOException {
        int count = compact();
        if (count < 0 || count > MAX_COUNT) {
            throw new IOException("Invalid WZ entry count: " + count);
        }
        return count;
    }

    String string() throws IOException {
        int marker = i8();
        if (marker == 0) {
            return "";
        }
        boolean wide = marker > 0;
        int length = marker == 127 || marker == -128 ? i32() : Math.abs(marker);
        if (length < 0 || length > MAX_STRING_BYTES / (wide ? 2 : 1)) {
            throw new IOException("Invalid WZ string length: " + length);
        }
        require(length * (wide ? 2 : 1));
        if (wide) {
            byte[] decoded = new byte[length * 2];
            ByteBuffer output = ByteBuffer.wrap(decoded).order(ByteOrder.LITTLE_ENDIAN);
            for (int index = 0; index < length; index++) {
                output.putShort((short) (u16() ^ ((0xaaaa + index) & 0xffff)));
            }
            return StandardCharsets.UTF_16LE.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                                            .decode(ByteBuffer.wrap(decoded)).toString();
        }
        char[] decoded = new char[length];
        for (int index = 0; index < length; index++) {
            decoded[index] = (char) (u8() ^ ((0xaa + index) & 255));
        }
        return new String(decoded);
    }

    String stringBlock(int imageStart) throws IOException {
        int marker = u8();
        if (marker == 0 || marker == 0x73) {
            return string();
        }
        if (marker == 1 || marker == 0x1b) {
            long offset = (long) imageStart + i32();
            if (offset < lower || offset >= upper) {
                throw new IOException("WZ string reference exceeds IMG bounds");
            }
            return new WzInput(source, (int) offset, lower, upper).string();
        }
        throw new IOException("Unsupported WZ string marker: " + marker);
    }

    static String safeName(String name) throws IOException {
        if (name.isEmpty() || name.equals(".") || name.equals("..") || java.util.regex.Pattern.compile("[<>:\"/\\\\|?*\\x00-\\x1f]").matcher(name).find() || name.endsWith(" ") || name.endsWith(".")) {
            throw new IOException("Unsafe WZ path component: " + name);
        }
        String base = name.split("\\.", 2)[0].toUpperCase(java.util.Locale.ROOT);
        if (base.matches("CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]")) {
            throw new IOException("Reserved WZ path component: " + name);
        }
        return name;
    }

    static String xmlText(String value) throws IOException {
        for (int offset = 0; offset < value.length(); ) {
            int code = value.codePointAt(offset);
            if (!(code == 9 || code == 10 || code == 13 || code >= 0x20 && code <= 0xd7ff || code >= 0xe000 && code <= 0xfffd || code >= 0x10000 && code <= 0x10ffff)) {
                throw new IOException("WZ string contains a character forbidden by XML 1.0");
            }
            offset += Character.charCount(code);
        }
        return value;
    }
}
