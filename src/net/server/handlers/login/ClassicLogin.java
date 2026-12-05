package net.server.handlers.login;

import constants.ServerConstants;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import net.RecvOpcode;
import tools.PacketIO;

/**
 * Client-native local login layout; semantic defaults are experimental.
 */
public final class ClassicLogin {

    public static int channelCount() {
        ServerConstants.getProperties();
        return ServerConstants.CHANNELS;
    }

    public static final class Request implements AutoCloseable {

        public final String first, second;

        Request(String a, String b) {
            first = a;
            second = b;
        }

        // Decrypted frame is erased by the caller; Java strings cannot be wiped.

        public void close() {
        }
    }

    public static Request parse(byte[] packet) throws IOException {
        if (packet.length < 33 || PacketIO.u16(packet, 0) != RecvOpcode.LOGIN_PASSWORD.getValue() || packet[2] != 0) {
            throw new IOException("Expected local login mode0");
        }
        ByteBuffer b = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        b.position(3);
        String a = tools.data.input.PacketReader.strictString(b, 256), c = tools.data.input.PacketReader.strictString(b, 256);
        if (b.remaining() != 26) {
            throw new IOException("Unexpected local login fixed-tail size");
        }
        return new Request(a, c);
    }

    public static final class Selection {

        public final int world, channel;

        Selection(int world, int channel) {
            this.world = world;
            this.channel = channel;
        }
    }

    public static Selection parseSelection(byte[] packet) throws IOException {
        // Both real Local-3 captures put channel:u32=2 at offset6. Bytes2..5
        // differ (00000000 / 00000100); they are NOT a u32 world identifier.
        // The authenticated session has already checked the sole configured world0.
        // Treat the unresolved prefix and remaining identity/launcher fields as opaque.
        if (packet.length < 10 || PacketIO.u16(packet, 0) != RecvOpcode.CHARLIST_REQUEST.getValue()) {
            throw new IOException("Truncated channel selection");
        }
        int channel = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN).getInt(6);
        if (channel < 0 || channel >= channelCount()) {
            throw new IOException("Unconfigured channel selection");
        }
        return new Selection(0, channel);
    }

}
