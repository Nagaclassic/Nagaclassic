// Credits: NagasakiGG
package tools.test;

import client.MapleClient;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import net.MaplePacketHandler;
import net.MapleServerHandler;
import net.PacketProcessor;
import net.RecvOpcode;
import tools.data.input.ByteArrayByteStream;
import tools.data.input.GenericSeekableLittleEndianAccessor;
import tools.data.input.PacketReader;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.data.output.PacketWriter;

/**
 * Handler tables, MoopleDEV accessors and dispatch rules, recorded as golden text. Needs no database,
 * socket or data/ directory.
 */
final class DispatchCases {

    private DispatchCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("dispatch.table.login", () -> table(PacketProcessor.getProcessor(-1, -1)));
        c.put("dispatch.table.channel", () -> table(PacketProcessor.getProcessor(0, 0)));
        c.put("slea.reads", DispatchCases::reads);
        c.put("dispatch.login.rules", DispatchCases::loginRules);
        c.put("dispatch.channel.rules", DispatchCases::channelRules);
    }

    /** PONG after the channel login must be consumed silently: no reply, no rejection, handled. */
    private static byte[] channelRules() throws Exception {
        ByteArrayOutputStream sent = new ByteArrayOutputStream();
        StringBuilder events = new StringBuilder();
        MapleClient client = new MapleClient((body, reason) -> {
            sent.write(body);
            events.append("sent ").append(reason).append('\n');
        }, message -> events.append(message).append('\n'), 0, -1, 0);
        MapleServerHandler handler = new MapleServerHandler(0, 0);
        client.setLoggedIn(true);
        for (int i = 0; i < 3; i++) {
            events.append("pong handled=").append(handler.messageReceived(client, new PacketWriter().opcode(RecvOpcode.PONG).bytes())).append('\n');
        }
        events.append("unknown handled=").append(handler.messageReceived(client, new PacketWriter().u16(0x013f).u8(0).bytes())).append('\n');
        try {
            handler.messageReceived(client, new PacketWriter().opcode(RecvOpcode.PLAYER_LOGGEDIN).bytes());
            events.append("second channel login: accepted\n");
        } catch (IOException rejected) {
            events.append("second channel login: IOException\n");
        }
        events.append("still logged in=").append(client.isLoggedIn()).append('\n');
        return new PacketWriter().raw(sent.toByteArray()).raw(events.toString().getBytes(StandardCharsets.UTF_8)).bytes();
    }

    private static byte[] table(PacketProcessor processor) {
        Map<String, String> rows = new TreeMap<>();
        for (RecvOpcode opcode : RecvOpcode.values()) {
            MaplePacketHandler handler = processor.getHandler(opcode.getValue());
            if (handler != null) {
                rows.put(opcode.name(), handler.getClass().getName());
            }
        }
        StringBuilder text = new StringBuilder();
        rows.forEach((opcode, handler) -> text.append(opcode).append('=').append(handler).append('\n'));
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] reads() throws Exception {
        byte[] packet = new PacketWriter().u16(0x00e9).u8(0xfe).u16(0xbeef).u32(0x89abcdef).u64(-3L).text("Grüße").u16(-5).u16(7).bytes();
        SeekableLittleEndianAccessor slea = new GenericSeekableLittleEndianAccessor(new ByteArrayByteStream(packet));
        PacketWriter out = new PacketWriter();
        out.u16(slea.readShort()).u8(slea.readByte()).u16(slea.readShort()).u32(slea.readInt()).u64(slea.readLong());
        String text = slea.readMapleAsciiString();
        java.awt.Point position = slea.readPos();
        out.text(text).u16(position.x).u16(position.y).u32(slea.available());
        // The Moople accessor must decode strings exactly like the existing PacketReader.
        java.nio.ByteBuffer body = PacketReader.body(packet);
        body.position(17);
        if (!text.equals(PacketReader.string(body, 256))) {
            throw new AssertionError("readMapleAsciiString differs from PacketReader.string");
        }
        return out.bytes();
    }

    /** PONG, CHANGE_LANGUAGE, an unknown opcode and a state violation on the login dispatcher. */
    private static byte[] loginRules() throws Exception {
        ByteArrayOutputStream sent = new ByteArrayOutputStream();
        StringBuilder events = new StringBuilder();
        MapleClient client = new MapleClient((body, reason) -> {
            sent.write(body);
            events.append("sent ").append(reason).append('\n');
        }, message -> events.append(message).append('\n'), -1, -1, 0);
        MapleServerHandler handler = new MapleServerHandler();
        events.append("pong handled=").append(handler.messageReceived(client, new PacketWriter().opcode(RecvOpcode.PONG).bytes())).append('\n');
        events.append("language handled=").append(handler.messageReceived(client,
                new PacketWriter().opcode(RecvOpcode.CHANGE_LANGUAGE).u32(7).u32(1).u32(0).bytes())).append('\n');
        events.append("unknown handled=").append(handler.messageReceived(client, new PacketWriter().u16(0x0001).bytes())).append('\n');
        try {
            handler.messageReceived(client, new PacketWriter().opcode(RecvOpcode.SERVERSTATUS_REQUEST).u8(0).u32(0).u16(0).bytes());
            events.append("world check before login: accepted\n");
        } catch (IOException rejected) {
            events.append("world check before login: IOException\n");
        }
        client.setLoggedIn(true);
        try {
            handler.messageReceived(client, new PacketWriter().opcode(RecvOpcode.LOGIN_PASSWORD).bytes());
            events.append("second login: accepted\n");
        } catch (IOException rejected) {
            events.append("second login: IOException\n");
        }
        events.append("local select without port handled=").append(handler.messageReceived(client,
                new PacketWriter().opcode(RecvOpcode.CHAR_SELECT).u32(1).bytes())).append('\n');
        return new PacketWriter().raw(sent.toByteArray()).raw(events.toString().getBytes(StandardCharsets.UTF_8)).bytes();
    }
}
