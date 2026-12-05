// Credits: NagasakiGG
package tools.packets;

import net.SendOpcode;
import tools.data.output.PacketWriter;

/**
 * Pet visibility packets.
 */
public final class PetPackets {

    private PetPackets() {
    }

    public static byte[] show(long owner, int itemId, long serial, String name, int x, int y, boolean restore) {
        // 2961340 reads the active and option bytes. 1F462B0 reads the visible pet record.
        return packet(owner).u8(1).u8(restore ? 1 : 0).u32(itemId).text(name).u64(serial).u16(x).u16(y).u8(0).u16(0)
                            .u32(0).u32(0).u16(0).u16(0).u8(0).u8(0).bytes();
    }

    public static byte[] hide(long owner) {
        // The first zero selects removal. Reason zero has no notification text.
        return packet(owner).u8(0).u8(0).bytes();
    }

    private static PacketWriter packet(long owner) {
        return new PacketWriter().opcode(SendOpcode.PET_VISIBILITY).u32(owner).u32(0);
    }
}
