// Credits: NagasakiGG
package tools.packets;

import client.inventory.ClassicEquipment;
import client.inventory.MapleInventoryType;
import client.inventory.StorageStore;
import java.io.IOException;
import java.util.List;
import net.SendOpcode;
import tools.data.output.PacketWriter;

/**
 * Storage window (MoopleDEV getStorage, storeStorage, takeOutStorage, mesoStorage, getStorageError). S2C STORAGE is
 * read by 2154C10: u8 result, then for an open or changed storage the body 214BD50 (analysis/storage/README.md).
 */
public final class StoragePackets {

    /** Results without a body; each shows a message and releases the window's request latch. */
    public static final int INVENTORY_FULL = 0x0A, NOT_ENOUGH_MESOS = 0x0B, ONE_OF_A_KIND = 0x0C, CANNOT_PAY_FEE = 0x10, STORAGE_FULL = 0x11;
    /** Not in the client's switch: the general error message. */
    public static final int FAILED = 0x0E;
    private static final int TAKEN_OUT = 0x09, STORED = 0x0D, ARRANGED = 0x0F, MESO = 0x13, OPEN = 0x18;

    /** CharacterData mask objects of the body (initializers 110B30..110BF0): mesos, then the tabs EQUIP, USE, SETUP, ETC. */
    private static final int MASK_BYTES = 100, MASK_MESO = 1;
    private static final MapleInventoryType[] TABS = { MapleInventoryType.EQUIP, MapleInventoryType.USE, MapleInventoryType.SETUP, MapleInventoryType.ETC };

    private StoragePackets() {
    }

    public static byte[] open(int npcId, StorageStore.Stored storage) throws IOException {
        PacketWriter packet = new PacketWriter().opcode(SendOpcode.STORAGE).u8(OPEN).u32(npcId);
        return body(packet, storage, true, TABS).bytes();
    }

    public static byte[] arranged(StorageStore.Stored storage) throws IOException {
        return body(new PacketWriter().opcode(SendOpcode.STORAGE).u8(ARRANGED), storage, true, TABS).bytes();
    }

    public static byte[] stored(StorageStore.Stored storage, MapleInventoryType type) throws IOException {
        return body(new PacketWriter().opcode(SendOpcode.STORAGE).u8(STORED), storage, false, type).bytes();
    }

    public static byte[] takenOut(StorageStore.Stored storage, MapleInventoryType type) throws IOException {
        return body(new PacketWriter().opcode(SendOpcode.STORAGE).u8(TAKEN_OUT), storage, false, type).bytes();
    }

    public static byte[] meso(StorageStore.Stored storage) throws IOException {
        return body(new PacketWriter().opcode(SendOpcode.STORAGE).u8(MESO), storage, true).bytes();
    }

    public static byte[] error(int result) {
        return new PacketWriter().opcode(SendOpcode.STORAGE).u8(result).bytes();
    }

    /** 214BD50: u8 slots, one byte per mask, u64 mesos, then per selected tab u8 count and the items; other tabs stay. */
    private static PacketWriter body(PacketWriter packet, StorageStore.Stored storage, boolean meso, MapleInventoryType... tabs) throws IOException {
        byte[] mask = new byte[MASK_BYTES];
        if (meso) {
            mask[MASK_MESO] = 1;
        }
        for (MapleInventoryType tab : tabs) {
            mask[tab.getType() + 1] = 1;
        }
        packet.u8(storage.slots).raw(mask);
        if (meso) {
            packet.u64(storage.meso);
        }
        for (MapleInventoryType tab : tabs) {
            List<StorageStore.StoredItem> items = storage.items(tab);
            packet.u8(items.size());
            for (StorageStore.StoredItem item : items) {
                if (tab == MapleInventoryType.EQUIP) {
                    packet.raw(ClassicEquipment.encode(ClassicEquipment.slotFor(item.itemId), item.itemId, item.flag));
                } else {
                    InventoryPackets.writeBundle(packet, item.itemId, item.quantity);
                }
            }
        }
        return packet;
    }
}
