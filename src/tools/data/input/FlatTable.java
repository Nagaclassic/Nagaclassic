// Credits: NagasakiGG
package tools.data.input;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Reader for the FlatBuffers tables the Classic client uses inside some requests (party operations and
 * party invitation answers): a table starts with a signed offset to its vtable, the vtable lists the field
 * offsets. Every access is bounds-checked; malformed input throws.
 */
public final class FlatTable {

    private FlatTable() {
    }

    /** The rest of the request as the table's data (tables are read by absolute offsets). */
    public static ByteBuffer data(SeekableLittleEndianAccessor slea) {
        return ByteBuffer.wrap(slea.read((int) slea.available())).order(ByteOrder.LITTLE_ENDIAN);
    }

    /** Follows the u32 forward offset stored at {@code at}. */
    public static int forward(ByteBuffer data, int at) throws IOException {
        if (at < 0 || at > data.limit() - 4) {
            throw new IOException("Truncated table offset");
        }
        long offset = data.getInt(at) & 0xffffffffL;
        if (offset < 4 || offset > data.limit() - at - 4) {
            throw new IOException("Invalid table offset");
        }
        return at + (int) offset;
    }

    /** Absolute position of field {@code index} of the table at {@code table}, or 0 if it is absent. */
    public static int field(ByteBuffer data, int table, int index, int size) throws IOException {
        long vtable = (long) table - data.getInt(table);
        if (vtable < 0 || vtable > data.limit() - 4) {
            throw new IOException("Invalid table vtable");
        }
        int vt = (int) vtable;
        int vlength = data.getShort(vt) & 0xffff;
        int tlength = data.getShort(vt + 2) & 0xffff;
        if (vlength < 4 || vlength > data.limit() - vt || tlength < 4 || tlength > data.limit() - table) {
            throw new IOException("Invalid table size");
        }
        int entry = 4 + index * 2;
        if (entry + 2 > vlength) {
            return 0;
        }
        int offset = data.getShort(vt + entry) & 0xffff;
        if (offset == 0) {
            return 0;
        }
        if (offset < 4 || offset > tlength - size) {
            throw new IOException("Invalid table field");
        }
        return table + offset;
    }

    /** A u8 field, 0 if absent. */
    public static int byteField(ByteBuffer data, int table, int index) throws IOException {
        int offset = field(data, table, index, 1);
        return offset == 0 ? 0 : data.get(offset) & 255;
    }

    /** A u64 field, 0 if absent. */
    public static long longField(ByteBuffer data, int table, int index) throws IOException {
        int offset = field(data, table, index, 8);
        return offset == 0 ? 0L : data.getLong(offset);
    }

    /** A string field: u32 length, bytes, NUL; 1..maxLength bytes. */
    public static String text(ByteBuffer data, int table, int index, int maxLength) throws IOException {
        int text = field(data, table, index, 4);
        if (text == 0) {
            throw new IOException("Missing table string");
        }
        int start = forward(data, text);
        int length = data.getInt(start);
        if (length < 1 || length > maxLength || (long) start + 4 + length >= data.limit() || data.get(start + 4 + length) != 0) {
            throw new IOException("Invalid table string");
        }
        byte[] encoded = new byte[length];
        data.position(start + 4);
        data.get(encoded);
        String result = new String(encoded, StandardCharsets.UTF_8);
        if (result.indexOf('\0') >= 0) {
            throw new IOException("Invalid table string");
        }
        return result;
    }
}
