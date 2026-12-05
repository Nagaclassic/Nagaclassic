// Credits: NagasakiGG
package tools.packets;

import net.SendOpcode;
import server.life.MapleNPC;
import tools.data.output.PacketWriter;

/**
 * NPC field objects, NPC control and script dialogue.
 */
public final class NpcPackets {

    private NpcPackets() {
    }

    /** MoopleDEV spawnNPC: NPC_ENTER_FIELD for a map NPC (67 bytes). */
    public static byte[] npc(MapleNPC n) {
        int x = n.getPosition().x, cy = n.getPosition().y;
        PacketWriter w = new PacketWriter().opcode(SendOpcode.NPC_ENTER_FIELD).u32(n.getMapObjectId()).u32(n.getId()).u16(x)
                                           .u16(cy).u32(0xffffffffL).u32(0xffffffffL).u8(0).u8(n.getF()).u16(n.getFh())
                                           .u16(n.getRx0()).u16(cy).u16(n.getRx1()).u16(cy).u8(1).u32(0).u32(0).u8(0).u32(0)
                                           .u64(0).u32(0).u32(0).text("").u8(0);
        byte[] b = w.bytes();
        if (b.length != 67) {
            throw new AssertionError("Native NPC length");
        }
        return b;
    }

    public static byte[] npcController(long objectId) {
        return new PacketWriter().opcode(SendOpcode.NPC_CONTROLLER).u8(1).u32(objectId).bytes();
    }

    public static byte[] say(int template, String text, boolean previous, boolean next) {
        return dialogue(template, 1, text).u8(previous ? 1 : 0).u8(next ? 1 : 0).u32(0).bytes();
    }

    public static byte[] menu(int template, String text) {
        return dialogue(template, 6, text).bytes();
    }

    /** Accept/Decline prompt. */
    public static final int ACCEPT_DECLINE = 0x11;
    /** Its button flags (dialogue parameter): 0 = BtQYes/BtQNo, quest completion = BtQCYes/BtQCNo. */
    public static final int QUEST_START = 0, QUEST_COMPLETE = 0x100;

    /**
     * Accept/Decline (18.11 script message type 0x11, handler 1F6AF90): the dialogue reads an unused u32, then
     * the text, and opens the yes/no dialogue in quest mode (CUtilDlgEx+2D4 = 1, buttons chosen in 2A777D0 by
     * the parameter: BtQYes/BtQNo, 0x10 BtQStart/BtQAfter, 0x100 BtQCYes/BtQCNo). The client answers
     * NPC_TALK_MORE u32 0, u8 0x11, u8 1 (accept) / 0 (decline) / 0xFF (closed).
     */
    public static byte[] acceptDecline(int template, String text, int flags) {
        return new PacketWriter().opcode(SendOpcode.SCRIPT_DIALOGUE).u32(0).u8(0).u32(template).u8(0).u8(ACCEPT_DECLINE).u16(flags)
                                 .u8(0).u32(0).text(text).bytes();
    }

    public static byte[] number(int template, String text, long value, long minimum, long maximum) {
        return dialogue(template, 5, text).u64(value).u64(minimum).u64(maximum).bytes();
    }

    private static PacketWriter dialogue(int template, int type, String text) {
        return new PacketWriter().opcode(SendOpcode.SCRIPT_DIALOGUE).u32(0).u8(0).u32(template).u8(0).u8(type).u16(0)
                                 .u8(0).text(text);
    }
}
