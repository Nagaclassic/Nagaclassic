// Credits: NagasakiGG
package tools.packets;

import net.SendOpcode;
import server.life.MapleNPC;
import server.quest.Citizenship;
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

    /** Police / suspicious-activity popup (0x027D @ 0x142DA6900): type 10 -> SP[6144], else SP[6143] via NPC 9010000. */
    public static byte[] policeBlock(int type) {
        return new PacketWriter().opcode(SendOpcode.POLICE_BLOCK).u8(type).bytes();
    }

    /** Accept/Decline prompt. */
    public static final int ACCEPT_DECLINE = 0x11;
    /** Police popup types (0x027D @ 0x142DA6900): SP[6143] ("Police GMMapleStory / HACK") and SP[6144] ("suspicious activity"). */
    public static final int POLICE_BLOCK_HACK = 0, POLICE_SUSPICIOUS_ACTIVITY = 10;
    /** Its button flags (dialogue parameter): 0 = BtQYes/BtQNo, quest completion = BtQCYes/BtQCNo. */
    public static final int QUEST_START = 0, QUEST_COMPLETE = 0x100;

    /** Citizenship Contract script message types (18.11 CScriptMan::OnScriptMessage 0x141F697D0). */
    public static final int CITIZENSHIP_OATH = 0x43;
    public static final int CITIZENSHIP_TRANSFER = 0x44;
    public static final int CITIZENSHIP_RENOUNCE = 0x46;
    public static final int CITIZENSHIP_GRADE_UPDATE = 0x47;
    public static final int CITIZENSHIP_CONTRACT_RESULT = 0x48;

    /**
     * Accept/Decline (18.11 script message type 0x11, handler 1F6AF90): the dialogue reads an unused u32, then
     * the text, and opens the yes/no dialogue in quest mode (CUtilDlgEx+2D4 = 1, buttons chosen in 2A777D0 by
     * the parameter: BtQYes/BtQNo, 0x10 BtQStart/BtQAfter, 0x100 BtQCYes/BtQCNo). The client answers
     * NPC_TALK_MORE u32 0, u8 0x11, u8 1 (accept) / 0 (decline) / 0xFF (closed).
     */
    public static byte[] acceptDecline(int template, String text, int flags) {
        return scriptHeader(template, ACCEPT_DECLINE, flags).u32(0).text(text).bytes();
    }

    public static byte[] number(int template, String text, long value, long minimum, long maximum) {
        return dialogue(template, 5, text).u64(value).u64(minimum).u64(maximum).bytes();
    }

    public static boolean isCitizenshipContract(int type) {
        return type == CITIZENSHIP_OATH || type == CITIZENSHIP_TRANSFER
                || type == CITIZENSHIP_RENOUNCE || type == CITIZENSHIP_GRADE_UPDATE;
    }

    /** 0x43 Citizenship Oath (18.11 0x141F70A30): u8 townId, u32 characterId. */
    public static byte[] citizenshipOath(int template, int townId, long characterId) {
        requireTown(townId);
        requireCharacterId(characterId);
        return scriptHeader(template, CITIZENSHIP_OATH, 0).u8(townId).u32(characterId).bytes();
    }

    /** 0x44 Citizenship Transfer (18.11 0x141F70D80): u8 newTownId, u8 oldTownId, u32 characterId. */
    public static byte[] citizenshipTransfer(int template, int newTownId, int oldTownId, long characterId) {
        requireTown(newTownId);
        requireTown(oldTownId);
        if (newTownId == oldTownId) {
            throw new IllegalArgumentException("Transfer destination matches current town: " + newTownId);
        }
        requireCharacterId(characterId);
        return scriptHeader(template, CITIZENSHIP_TRANSFER, 0).u8(newTownId).u8(oldTownId).u32(characterId).bytes();
    }

    /** 0x46 Citizenship Renounce (18.11 0x141F71450): u8 townId, u8 grade, u32 characterId. */
    public static byte[] citizenshipRenounce(int template, int townId, int grade, long characterId) {
        requireTown(townId);
        requireGrade(grade);
        requireCharacterId(characterId);
        return scriptHeader(template, CITIZENSHIP_RENOUNCE, 0).u8(townId).u8(grade).u32(characterId).bytes();
    }

    /** 0x47 Citizenship Grade Update (18.11 0x141F717B0, 0x1411798D0): u8 townId, u8 (newGrade - 1), u32 0, u32 characterId. */
    public static byte[] citizenshipGradeUpdate(int template, int townId, int newGrade, long characterId) {
        requireTown(townId);
        requireGrade(newGrade);
        requireCharacterId(characterId);
        return scriptHeader(template, CITIZENSHIP_GRADE_UPDATE, 0)
                .u8(townId).u8(newGrade - 1).u32(0).u32(characterId).bytes();
    }

    /** 0x48 Citizenship Contract Result (18.11 0x141F69891 -> 0x1411787C0): u8 accepted (1/0). */
    public static byte[] citizenshipContractResult(int template, boolean accepted) {
        return scriptHeader(template, CITIZENSHIP_CONTRACT_RESULT, 0).u8(accepted ? 1 : 0).bytes();
    }

    private static PacketWriter dialogue(int template, int type, String text) {
        return scriptHeader(template, type, 0).text(text);
    }

    private static PacketWriter scriptHeader(int template, int type, int flags) {
        return new PacketWriter().opcode(SendOpcode.SCRIPT_DIALOGUE)
                .u32(0).u8(0).u32(template).u8(0).u8(type).u16(flags).u8(0);
    }

    private static void requireTown(int townId) {
        if (!Citizenship.isValidTown(townId)) {
            throw new IllegalArgumentException("Invalid citizenship town: " + townId);
        }
    }

    private static void requireGrade(int grade) {
        if (grade < 1 || grade > Citizenship.MAX_GRADE) {
            throw new IllegalArgumentException("Invalid citizenship grade: " + grade);
        }
    }

    private static void requireCharacterId(long characterId) {
        if (characterId <= 0 || characterId > 0xffffffffL) {
            throw new IllegalArgumentException("Invalid character ID: " + characterId);
        }
    }
}
