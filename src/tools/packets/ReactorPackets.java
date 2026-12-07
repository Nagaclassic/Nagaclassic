// Credits: NagasakiGG
package tools.packets;

import net.SendOpcode;
import server.maps.MapleReactor;
import tools.data.output.PacketWriter;

/**
 * Reactor enter/state-change/leave packets verified against Localhost_v2.0.0.exe
 * (0x0485 REACTOR_ENTER_FIELD, 0x0479 REACTOR_CHANGE_STATE, 0x0486 REACTOR_LEAVE_FIELD).
 */
public final class ReactorPackets {

    private ReactorPackets() {
    }

    public static byte[] spawn(MapleReactor reactor) {
        return new PacketWriter()
                .opcode(SendOpcode.REACTOR_ENTER_FIELD)
                .u8(0)
                .u32(reactor.getObjectId())
                .u32(reactor.getId())
                .u8(reactor.getState())
                .u16(reactor.getPosition().x & 0xffff)
                .u16(reactor.getPosition().y & 0xffff)
                .u8(reactor.isFacesLeft() ? 1 : 0)
                .text(reactor.getName())
                .bytes();
    }

    public static byte[] hit(MapleReactor reactor, int frameDelay, int eventIdx) {
        return new PacketWriter()
                .opcode(SendOpcode.REACTOR_CHANGE_STATE)
                .u32(reactor.getObjectId())
                .u8(reactor.getState())
                .u16(reactor.getPosition().x & 0xffff)
                .u16(reactor.getPosition().y & 0xffff)
                .u16(frameDelay)
                .u8(eventIdx)
                .u32(0)
                .u32(0)
                .bytes();
    }

    public static byte[] destroy(MapleReactor reactor) {
        return new PacketWriter()
                .opcode(SendOpcode.REACTOR_LEAVE_FIELD)
                .u32(reactor.getObjectId())
                .bytes();
    }
}
