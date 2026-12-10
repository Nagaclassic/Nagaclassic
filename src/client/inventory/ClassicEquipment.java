package client.inventory;

import constants.ItemConstants;
import java.io.IOException;
import java.util.*;
import server.MapleItemInformationProvider;
import tools.data.output.PacketWriter;

/**
 * Native type1 starter equipment. Defaults follow346620; selected attributes follow the supplied
 * asset metadata and native352D50/353090 field masks. Mutable inventory state and additional item
 * classes are separate work.
 */
public final class ClassicEquipment {

    private ClassicEquipment() {
    }

    /**
     * Body parts (worn positions) of an equipment item, from the client's body part check 2A12E0 (switch
     * on itemId / 10000 at 2A135A): 100 cap 1, 101 face accessory 2, 102 eye accessory 3, 103 earrings 4,
     * 104/105 coat/longcoat 5, 106 pants 6, 107 shoes 7, 108 gloves 8, 109 shield 10, 110 cape 9, 111 rings
     * 12/13/15/16, 112 pendant 17, 113 belt 22, 114 medal 21; weapons 11. The first part is the default.
     */
    public static int[] bodyParts(int itemId) throws IOException {
        int category = ItemConstants.category(itemId);
        switch (category) {
            case 100: return new int[] { 1 };
            case 101: return new int[] { 2 };
            case 102: return new int[] { 3 };
            case 103: return new int[] { 4 };
            case 104:
            case 105: return new int[] { 5 };
            case 106: return new int[] { 6 };
            case 107: return new int[] { 7 };
            case 108: return new int[] { 8 };
            case 109: return new int[] { 10 };
            case 110: return new int[] { 9 };
            case 111: return new int[] { 12, 13, 15, 16 };
            case 112: return new int[] { 17 };
            case 113: return new int[] { 22 };
            case 114: return new int[] { 21 };
            default:
                if (category >= 130 && category <= 170 && category != 134 && category != 135) {
                    return new int[] { 11 };
                }
                throw new IOException("This equipment category is unavailable");
        }
    }

    public static int slotFor(int itemId) throws IOException {
        return bodyParts(itemId)[0];
    }

    /** Whether the item may be worn at the body part. */
    public static boolean fits(int itemId, int bodyPart) {
        try {
            for (int part : bodyParts(itemId)) {
                if (part == bodyPart) {
                    return true;
                }
            }
        } catch (IOException unsupported) {
            return false;
        }
        return false;
    }

    /** The Character.wz folder of an equipment item. */
    public static String group(int itemId) throws IOException {
        switch (ItemConstants.category(itemId)) {
            case 100: return "Cap";
            case 101:
            case 102:
            case 103:
            case 112:
            case 113:
            case 114: return "Accessory";
            case 104: return "Coat";
            case 105: return "Longcoat";
            case 106: return "Pants";
            case 107: return "Shoes";
            case 108: return "Glove";
            case 109: return "Shield";
            case 110: return "Cape";
            case 111: return "Ring";
            default:
                slotFor(itemId);
                return "Weapon";
        }
    }

    /**
     * GW_ItemSlotEquip stat mask (352D50: bit k -> u16 at item+62+8k). The bit meanings follow the
     * template copy 426337..4264E5 (item+62+8k from template+BA..) and the template loader 4088EB..408D02
     * (resource names): STR, DEX, INT, LUK, MHP, MMP, Speed, Jump, PAD, MAD, PDD, MDD, ACC, EVA, CRT, CRD,
     * WAT.
     */
    private static final String[] STATS = { "incSTR", "incDEX", "incINT", "incLUK", "incMHP", "incMMP", "incSpeed", "incJump", "incPAD", "incMAD",
            "incPDD", "incMDD", "incACC", "incEVA", "incCRT", "incCRD", "incWAT" };

    /**
     * Item attribute bit "cannot be traded" (MoopleDEV ItemConstants.UNTRADEABLE); worn equipment always has it. The
     * attribute is the u16 of extended mask bit 2 (3647A0 -> item+10A), read by GW_ItemSlotEquip::vf5 (35DCD0).
     * The client takes a worn item without this bit for not effective: 3E49A0 is true for every non-cash item
     * whose WZ info has no tradeBlock, the item is left out of the real equipment (90AE40, 91C060: its stats
     * do not count) and the equip window draws it red (22F9E70, UIWindow4.img/Equip/Equip/disabled2).
     */
    public static final int FLAG_EQUIP_BOUND = 0x08;
    /** Attribute bits the client defines here (lock, spikes, cold, untradeable); stored in inventoryequipment.locked. */
    private static final int ATTRIBUTES = 0x0f;

    /** One info value of an equipment item (incINT, incMAD, ...); 0 when absent. Items carry no own stats yet. */
    public static int getStat(int itemId, String name) throws IOException {
        return metadata(group(itemId), itemId).getOrDefault(name, 0);
    }

    /** Whether a flag of the item's info node (tradeBlock, only, quest, accountSharable) is set. */
    public static boolean hasInfoFlag(int itemId, String name) throws IOException {
        Map<String, String> info = MapleItemInformationProvider.getInstance().getEquipInfoValues(group(itemId), itemId);
        String value = info == null ? null : info.get(name);
        return value != null && !value.trim().isEmpty() && !"0".equals(value.trim());
    }

    /** Encodes the item; slot is a body part it fits, the WZ folder follows the item ID. */
    public static byte[] encode(int slot, int itemId) throws IOException {
        return encode(slot, itemId, 0);
    }

    /** As {@link #encode(int, int)} with the item attribute (inventoryequipment.locked). */
    public static byte[] encode(int slot, int itemId, int flag) throws IOException {
        if (flag < 0 || flag > 255) {
            throw new IllegalArgumentException("Invalid item flag");
        }
        if (itemId < 1) {
            throw new IllegalArgumentException("Invalid starter item ID");
        }
        if (!fits(itemId, slot)) {
            throw new IllegalArgumentException("Equipment does not fit the body part");
        }
        Map<String, Integer> info = metadata(group(itemId), itemId);
        int tuc = info.getOrDefault("tuc", 0);
        String[] names = STATS;
        int mask = 0, count = 0;
        for (int i = 0; i < names.length; i++) {
            if (names[i] != null) {
                int v = info.getOrDefault(names[i], 0);
                if (v < 0 || v > 32767) {
                    throw new IOException("Equipment attribute exceeds native range");
                }
                if (v != 0) {
                    mask |= 1 << i;
                    count++;
                }
            }
        }
        if (tuc < 0 || tuc > 255) {
            throw new IOException("Starter equipment metadata exceeds native ranges");
        }
        if (info.getOrDefault("cash", 0) != 0) {
            throw new IOException("Cash equipment requires a separate native layout");
        }
        // Expiry: the client treats an item as permanent only if its expiry is not before 2079-01-01
        // (31A2C2..31A2D5: CompareFileTime(item+40, 2079) < 0 -> time-limited). The constructor default
        // 1900-01-01 (346620) made every equipment a time-limited item: red background, number at the icon.
        PacketWriter w = new PacketWriter().u8(1).u32(itemId).u8(0).u64(tools.packets.InventoryPackets.PERMANENT_EXPIRATION).u32(0xffffffffL).u8(0)
                                           .u32(mask);
        for (int i = 0; i < names.length; i++) {
            if ((mask & (1 << i)) != 0) {
                w.u16(info.get(names[i]));
            }
        }
        // Extended mask: bit 0 remaining upgrade count, bit 2 attribute.
        int attribute = flag & ATTRIBUTES;
        w.u32(attribute == 0 ? 1 : 5).u8(tuc);
        if (attribute != 0) {
            w.u16(attribute);
        }
        // Empty fixed owner name.
        for (int i = 0; i < 13; i++) {
            w.u8(0);
        }
        // Two potential state bytes (item+3B3, item+3BB): none.
        w.u8(0).u8(0);
        for (int i = 0; i < 7; i++) {
            w.u16(0);
        }
        // Mandatory extra ID field when the item has no serial.
        w.u64(0);
        w.u64(0).u64(0);
        // 31ADD0.
        for (int i = 0; i < 4; i++) {
            w.u32(0);
        }
        // 31B060, optional DWORD absent.
        w.u64(0).u32(0).u8(0);
        w.u32(0);
        for (int i = 0; i < 3; i++) {
            w.u16(0);
        }
        // Secondary stats/optional block absent.
        w.u8(0).u8(0).u32(0).u8(0);
        byte[] bytes = w.bytes();
        int expected = 127 + 2 * count + (attribute == 0 ? 0 : 2);
        if (bytes.length != expected) {
            throw new AssertionError("Native starter equipment length");
        }
        return bytes;
    }

    private static Map<String, Integer> metadata(String group, int itemId) throws IOException {
        Map<String, String> info = MapleItemInformationProvider.getInstance().getEquipInfoValues(group, itemId);
        if (info == null) {
            throw new IOException("Starter item info is missing");
        }
        try {
            Map<String, Integer> values = new HashMap<String, Integer>();
            for (Map.Entry<String, String> e : info.entrySet()) {
                String name = e.getKey();
                if (Arrays.asList(STATS).contains(name) || name.equals("tuc") || name.equals("cash")) {
                    values.put(name, Integer.parseInt(e.getValue().trim()));
                }
            }
            return values;
        } catch (NumberFormatException malformed) {
            throw new IOException("Invalid starter item metadata", malformed);
        }
    }
}
