// Credits: NagasakiGG
package tools.packets;

import net.SendOpcode;
import server.maps.MapleMapItem;
import tools.data.output.PacketWriter;

/**
 * Drop pool packets (field dispatch 18B3684 -> 1833060). Layouts are proven against the original decoders
 * 1834450 and 183ED10; see analysis/items-drops-native-proof.md for every field.
 */
public final class DropPackets {

    /** Enter types: 1 falls from the source (kill), 2 is already lying on the map (field entry). */
    public static final int ENTER_FALL = 1, ENTER_EXISTING = 2;
    /** Leave types: 0 expired, 2 picked up by a character. */
    public static final int LEAVE_EXPIRED = 0, LEAVE_PICKED_UP = 2;

    private DropPackets() {
    }

    /** DROP_ENTER_FIELD for an item or meso drop (isMoney: info is the amount, no expiry). */
    public static byte[] enter(MapleMapItem item, int enterType) {
        if (enterType != ENTER_FALL && enterType != ENTER_EXISTING) {
            throw new IllegalArgumentException("Unsupported drop enter type " + enterType);
        }
        PacketWriter w = new PacketWriter().opcode(SendOpcode.DROP_ENTER_FIELD);
        // Drop class 0, enter type, object ID, isMoney, three motion values, itemId or meso, owner, owner type.
        w.u8(0).u8(enterType).u32(item.objectId).u8(item.isMeso() ? 1 : 0).u32(0).u32(0).u32(0)
         .u32(item.isMeso() ? item.quantity : item.itemId)
         .u32(item.ownerId).u8(item.ownerType).u16(item.x).u16(item.y);
        // Unused rectangle, source object, then the unused values up to 1835BFD.
        w.u16(0).u16(0).u16(0).u16(0).u32(item.dropperObjectId).u32(0).u64(0).u32(0).u8(0)
         .u64(0).u32(0).u64(0).u8(0).u8(0).u8(0);
        if (enterType == ENTER_FALL) {
            // 183572C: start position and delay only for enter types 0, 1 and 3.
            w.u16(item.sourceX).u16(item.sourceY).u32(0);
        }
        w.u8(0).u8(0);
        // Item drops carry the expiry (183B0E7), then the unconditional tail up to 183D98D.
        if (!item.isMeso()) {
            w.u64(InventoryPackets.PERMANENT_EXPIRATION);
        }
        w.u8(0).u8(0).u16(0).u8(0).u32(0).u8(0).u8(0).u32(0).u32(0);
        if (constants.ServerConstants.getClientBuild() >= 20261118) {
            // The 18.11 decoder 17A6E30 reads a tail after these fields (17B142A..17B15C0): a 1-byte buffer
            // (+234; 2 adds a u8-counted u32 list), two u32, a flag (+265) and a flag (+241; set adds a u32,
            // a u8 and a u8-counted u32 list). Zero here; emulated with consumed == length for all four
            // golden drop packets (analysis/opcodes-client-20261118.md).
            w.u8(0).u32(0).u32(0).u8(0).u8(0);
        }
        return w.bytes();
    }

    /** DROP_LEAVE_FIELD: expired (no further field) or picked up by a character. */
    public static byte[] leave(long objectId, int leaveType, long characterId) {
        PacketWriter w = new PacketWriter().opcode(SendOpcode.DROP_LEAVE_FIELD).u32(objectId).u8(leaveType);
        if (leaveType == LEAVE_PICKED_UP) {
            w.u32(characterId);
        } else if (leaveType != LEAVE_EXPIRED) {
            throw new IllegalArgumentException("Unsupported drop leave type " + leaveType);
        }
        return w.bytes();
    }
}
