// Credits: NagasakiGG
package tools.packets;

import net.SendOpcode;
import tools.data.output.PacketWriter;

/**
 * QUEST_RESULT (MoopleDEV updateQuestFinish/getQuestError), the answer to a quest request: u8 result, then its fields.
 * Reader 28B1370 (18.11), 295EF30 (06.11); the texts are the client's own.
 */
public final class QuestPackets {

    /** "The quest has ended due to an unknown error." */
    public static final int FAILED = 0x0D;
    /** "You don't have enough Mesos." */
    public static final int NO_MESO = 0x0F;
    /** "You've reached your meso cap." */
    public static final int MESO_CAP = 0x10;
    /** "Unable to retrieve it due to the equipment currently being worn by the character." */
    public static final int WORN = 0x12;
    /** "Item cannot be obtained when incapacitated." (SP 5324, 18.11 28B1370 case 0x1A). */
    public static final int INCAPACITATED = 0x1A;

    private static final int SUCCESS = 0x0C, INVENTORY_FULL = 0x0E;

    private QuestPackets() {
    }

    /**
     * The client shows the quest's own "yes" lines (Say/0 while the quest is active, else Say/1), then opens the next quest
     * at the same NPC (0 for none). The last byte is an optional notice, unused here.
     */
    public static byte[] success(long questId, int npc, long nextQuest) {
        return result(SUCCESS).u32(questId).u32(npc).u32(nextQuest).u8(0).bytes();
    }

    /**
     * Names the inventory tab without room. The client looks it up in the quest's act items: the start items for a
     * quest that is not active and with startItems, otherwise the completion items.
     */
    public static byte[] inventoryFull(long questId, boolean startItems) {
        return result(INVENTORY_FULL).u32(questId).u8(startItems ? 1 : 0).bytes();
    }

    /** One of the results without fields. */
    public static byte[] error(int result) {
        return result(result).bytes();
    }

    private static PacketWriter result(int result) {
        return new PacketWriter().opcode(SendOpcode.QUEST_RESULT).u8(result);
    }
}
