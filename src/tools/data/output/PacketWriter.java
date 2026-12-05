// Credits: NagasakiGG
package tools.data.output;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import net.Opcode;

/**
 * Little-endian fields shared by login and channel packets.
 */
public final class PacketWriter {

    private final ByteArrayOutputStream output = new ByteArrayOutputStream();

    public PacketWriter opcode(Opcode opcode) {
        return u16(opcode.getValue());
    }

    public PacketWriter u8(int value) {
        output.write(value);
        return this;
    }

    public PacketWriter u16(int value) {
        return u8(value).u8(value >>> 8);
    }

    public PacketWriter u32(long value) {
        for (int index = 0; index < 4; index++) {
            u8((int) (value >>> (8 * index)));
        }
        return this;
    }

    public PacketWriter u64(long value) {
        for (int index = 0; index < 8; index++) {
            u8((int) (value >>> (8 * index)));
        }
        return this;
    }

    public PacketWriter text(String value) {
        byte[] encoded = value.getBytes(StandardCharsets.UTF_8);
        if (encoded.length > 0xffff) {
            throw new IllegalArgumentException("Packet string exceeds uint16 length");
        }
        return u16(encoded.length).raw(encoded);
    }

    public PacketWriter raw(byte[] bytes) {
        return raw(bytes, bytes.length);
    }

    public PacketWriter raw(byte[] bytes, int length) {
        output.write(bytes, 0, length);
        return this;
    }

    public byte[] bytes() {
        return output.toByteArray();
    }

    // MoopleDEV MaplePacketLittleEndianWriter names, so reference code ports with few edits.
    // They delegate to the methods above; strings keep this writer's UTF-8 encoding.

    public PacketWriter writeByte(int value) {
        return u8(value);
    }

    public PacketWriter writeBool(boolean value) {
        return u8(value ? 1 : 0);
    }

    public PacketWriter writeShort(int value) {
        return u16(value);
    }

    public PacketWriter writeInt(int value) {
        return u32(value);
    }

    public PacketWriter writeLong(long value) {
        return u64(value);
    }

    public PacketWriter write(int value) {
        return u8(value);
    }

    public PacketWriter write(byte[] bytes) {
        return raw(bytes);
    }

    /** Writes count zero bytes. */
    public PacketWriter skip(int count) {
        return raw(new byte[count]);
    }

    /** Length-prefixed string; unlike MoopleDEV this stays UTF-8 for the Classic client. */
    public PacketWriter writeMapleAsciiString(String value) {
        return text(value);
    }

    public byte[] getPacket() {
        return bytes();
    }
}
