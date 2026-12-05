// Credits: NagasakiGG
package tools.data.input;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Shared bounded little-endian reads for packet handlers.
 */
public final class PacketReader {

    private PacketReader() {
    }

    public static ByteBuffer body(byte[] packet) throws IOException {
        if (packet == null || packet.length < 2) {
            throw new IOException("Packet lacks opcode");
        }
        ByteBuffer buffer = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        buffer.position(2);
        return buffer;
    }

    public static long u32(ByteBuffer body) throws IOException {
        require(body, 4);
        return body.getInt() & 0xffffffffL;
    }

    public static void require(ByteBuffer body, int count) throws IOException {
        if (count < 0 || body.remaining() < count) {
            throw new IOException("Truncated packet field");
        }
    }

    public static void requireRemaining(ByteBuffer body, int count) throws IOException {
        if (body.remaining() != count) {
            throw new IOException("Unexpected packet size");
        }
    }

    public static byte[] stringBytes(ByteBuffer body, int limit) throws IOException {
        require(body, 2);
        int length = body.getShort() & 0xffff;
        if (length > limit) {
            throw new IOException("String exceeds packet field limit");
        }
        require(body, length);
        byte[] bytes = new byte[length];
        body.get(bytes);
        return bytes;
    }

    public static String string(ByteBuffer body, int limit) throws IOException {
        return new String(stringBytes(body, limit), StandardCharsets.UTF_8);
    }

    /**
     * Credentials reject malformed UTF-8 and erase their temporary byte copy.
     */
    public static String strictString(ByteBuffer body, int limit) throws IOException {
        byte[] bytes = stringBytes(body, limit);
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                                         .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException failure) {
            throw new IOException("Invalid UTF-8 packet text", failure);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }
}
