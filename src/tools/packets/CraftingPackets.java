// Credits: NagasakiGG
package tools.packets;

import net.SendOpcode;
import tools.data.output.PacketWriter;

/**
 * CRAFTING_RESULT (0x039B, user-local dispatch 295B640 -> 11727B0): u32 type, then u32 code for types 4
 * and 7. Type 4 answers a start (code 0: the client runs the process bar, then sends "complete"); type 7
 * answers a completion (code 0: success, the client starts the next craft of a batch); 5 resets the window.
 * Codes 1, 2, 3, 4, 6, 7 and 9 are failures with a client message (11771A0).
 */
public final class CraftingPackets {

    public static final int STARTED = 4, RESET = 5, COMPLETED = 7;
    public static final int OK = 0, FAILED = 1;

    private CraftingPackets() {
    }

    public static byte[] result(int type, int code) {
        PacketWriter w = new PacketWriter().opcode(SendOpcode.CRAFTING_RESULT).u32(type);
        if (type == STARTED || type == COMPLETED) {
            w.u32(code);
        }
        return w.bytes();
    }
}
