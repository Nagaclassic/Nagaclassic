// Credits: NagasakiGG
package tools.packets;

import client.ClassicCharacterRecord;
import client.CharacterStore;
import java.util.List;
import net.SendOpcode;
import tools.data.output.PacketWriter;

/**
 * Mini room packets (MoopleDEV MaplePacketCreator getTradeStart, tradeInvite, getTradeChat, getTradePartnerAdd,
 * getTradeResult, getTradeItemAdd, getTradeMesoSet, getTradeConfirmation). S2C PLAYER_INTERACTION starts with a
 * u32 action; the client dispatch is 18.11 1C349C0 (06.11 1CC8B60). Every reader is listed in
 * docs/miniroom-native-proof.md.
 */
public final class MiniRoomPackets {

    private MiniRoomPackets() {
    }

    /** Actions shared by both directions (C2S 0x180 and S2C PLAYER_INTERACTION). */
    public static final int CREATE = 0, VISIT = 3, ENTER_RESULT = 4, INVITE = 5, INVITE_RESULT = 6, CHAT = 8,
            AVATAR = 0xB, EXIT = 0xC, ROOM = 0x10;

    /** Room types of the enter result (1C35550: 1 trading room 2141DA0, 3 shop 1E8C890, 4 shop 1C0BA70). */
    public static final int TRADE = 1;

    /** Chat sub-type 0 is a user line; sub-type 1 (1C3699D) is a numbered system line (u8 template, string). */
    private static final int USER_CHAT = 0;

    /** Trading room operations inside ROOM (2145A00): item, meso, the partner confirmed. */
    public static final int TRADE_ITEM = 0, TRADE_MESO = 1, TRADE_CONFIRM = 2;

    /** End of the user list in the enter result (1C364B2: a negative slot stops the loop). */
    private static final int NO_MORE_USERS = 0xFF;

    private static PacketWriter action(int action) {
        return new PacketWriter().opcode(SendOpcode.PLAYER_INTERACTION).u32(action);
    }

    /** One room user (base 1C34A80 / 1C364C0): u8 slot, AvatarLook (1C39B20 -> 34E5E0), u32 ID, name, u16 job. */
    private static void user(PacketWriter out, int slot, CharacterStore.Stored character) {
        out.u8(slot).raw(ClassicCharacterRecord.avatarLook(character)).u32(character.id).text(character.name)
           .u16(character.runtime.job);
    }

    /**
     * Invitation (1C35760): u32 room type, u32 inviter ID, inviter name, one u32 the client skips, u32 room serial
     * that the answer (VISIT or INVITE_RESULT) carries back.
     */
    public static byte[] invite(int type, CharacterStore.Stored inviter, int serial) {
        return action(INVITE).u32(type).u32(inviter.id).text(inviter.name).u32(0).u32(serial).bytes();
    }

    /** Invite result (1C359B0): u32 result; results 2, 3, 4, 7, 9, 11, 15 also carry the other character's name. */
    public static byte[] inviteResult(int result, String name) {
        PacketWriter out = action(INVITE_RESULT).u32(result);
        switch (result) {
            case 2: case 3: case 4: case 7: case 9: case 11: case 15:
                out.text(name);
                break;
            default:
                break;
        }
        return out.bytes();
    }

    /**
     * Successful enter result (1C34F60 -> 1C35550 -> 1C36350): u32 0, u32 room type, u32 room value, u8 max users,
     * u8 own slot, then the users until slot 0xFF. The trading room has no own part (vtable slot 50 is 1C36930).
     */
    public static byte[] enterResult(int type, int maxUsers, int ownSlot, List<CharacterStore.Stored> users) {
        PacketWriter out = action(ENTER_RESULT).u32(0).u32(type).u32(0).u8(maxUsers).u8(ownSlot);
        for (int slot = 0; slot < users.size(); slot++) {
            if (users.get(slot) != null) {
                user(out, slot, users.get(slot));
            }
        }
        return out.u8(NO_MORE_USERS).bytes();
    }

    /** Failed enter result (1C34F60): u32 error code 6..0x26, u32 room type. */
    public static byte[] enterFailed(int code, int type) {
        return action(ENTER_RESULT).u32(code).u32(type).bytes();
    }

    /** A user joined (1C34A44); the trading room reads nothing more (2145B70). */
    public static byte[] visitor(int slot, CharacterStore.Stored character) {
        PacketWriter out = action(VISIT);
        user(out, slot, character);
        return out.bytes();
    }

    /**
     * User chat (1C36950, sub-type 0 at 1C36BD0): u8 slot, name, text, u32 speaker ID (checked against the
     * blacklist, 2D137D0), u32, the empty item link block that field chat also carries (962C20 -> 9689F0, the same
     * bytes as FieldPackets.chat), u8 0.
     */
    public static byte[] chat(int slot, CharacterStore.Stored speaker, String text) {
        PacketWriter out = action(CHAT).u32(USER_CHAT).u8(slot).text(speaker.name).text(text).u32(speaker.id).u32(0);
        FieldPackets.writeEmptyItemLink(out);
        return out.u8(0).bytes();
    }

    /**
     * A user left (1C365C0): u8 slot, u32 reason; the room's OnLeave (trading room 2145B90) shows the reason only
     * when the slot is the receiver's own, otherwise it closes the dialog.
     */
    public static byte[] exit(int slot, int reason) {
        return action(EXIT).u8(slot).u32(reason).bytes();
    }

    /** Trading room: an item put on the table (2145F40): u8 user slot, u8 table slot 1..9, item (364190). */
    public static byte[] tradeItem(int userSlot, int tableSlot, byte[] item) {
        return action(ROOM).u32(TRADE_ITEM).u8(userSlot).u8(tableSlot).raw(item).bytes();
    }

    /** Trading room: the mesos one user offers (2145B06): u8 user slot, u64 mesos. */
    public static byte[] tradeMeso(int userSlot, long meso) {
        return action(ROOM).u32(TRADE_MESO).u8(userSlot).u64(meso).bytes();
    }

    /** Trading room: the partner confirmed (2145AF9 -> 2146180, which answers with the item check). */
    public static byte[] tradeConfirm() {
        return action(ROOM).u32(TRADE_CONFIRM).bytes();
    }
}
