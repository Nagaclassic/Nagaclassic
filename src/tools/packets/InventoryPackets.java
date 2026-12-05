// Credits: NagasakiGG
package tools.packets;

import client.CashShopStore;
import client.inventory.ItemStore;
import java.util.List;
import net.SendOpcode;
import server.quest.ClassicRoger;
import tools.data.output.PacketWriter;

/**
 * Inventory change packets, including the Roger quest apple.
 */
public final class InventoryPackets {

    private InventoryPackets() {
    }

    /** Future FILETIME (MoopleDEV's permanent expiry) that the client's consumable check accepts. */
    public static final long PERMANENT_EXPIRATION = constants.ClassicFormulas.PERMANENT_FILETIME;

    public static void rogerApple(PacketWriter writer) {
        writeBundle(writer, ClassicRoger.APPLE, 1);
    }

    /**
     * Typed bundle item (type 2) for USE, SETUP and ETC: 358C40 -> 35D430 -> vtable+358, proven for
     * 2010000, 2010002, 2070000, 3010000, 4000000 and 4031000 (analysis/items-drops-native-proof.md).
     * The expiry is the permanent FILETIME that the client's consumable check accepts.
     */
    public static void writeBundle(PacketWriter writer, int itemId, int quantity) {
        writer.u8(2).u32(itemId).u8(0).u64(PERMANENT_EXPIRATION).u32(0xffffffffL).u8(0);
        writeBundleTrailing(writer, quantity);
    }

    public static void writeBundleTrailing(PacketWriter writer, int quantity) {
        writer.u16(quantity).raw(new byte[13]).u16(0).u8(0).u32(0);
    }

    /**
     * INVENTORY_CHANGED operation 0 for one piece of equipment in the bag: type 1, the bag slot, then the typed
     * item (352A80 reads the type byte and decodes through the same item classes as CharacterData 358C40).
     */
    public static byte[] equipmentAdded(int slot, int itemId) throws java.io.IOException {
        return equipmentAdded(slot, itemId, 0);
    }

    /** As {@link #equipmentAdded(int, int)} with the item flag byte (inventoryequipment.locked). */
    public static byte[] equipmentAdded(int slot, int itemId, int flag) throws java.io.IOException {
        return inventoryChanges(1).u8(0).u8(1).u16(slot)
                .raw(client.inventory.ClassicEquipment.encode(client.inventory.ClassicEquipment.slotFor(itemId), itemId, flag)).bytes();
    }

    /** INVENTORY_CHANGED operation 0 for a cash item, cash equipment or pet in its bag: type, slot, typed item. */
    public static byte[] cashItemAdded(CashShopStore.BagItem item) throws java.io.IOException {
        PacketWriter packet = inventoryChanges(1).u8(0).u8(item.type).u16(item.slot);
        CashShopPackets.addCashItemInformation(packet, item.item);
        return packet.bytes();
    }

    /**
     * INVENTORY_CHANGED for bag slot changes: operation 0 add (typed item), 1 quantity, 2 move, 3 remove.
     * USE/SETUP/ETC changes never set the worn-slot flag, so no trailing byte (2E12701/2E13230).
     */
    public static byte[] changes(List<ItemStore.Change> changes, boolean exclusive) throws java.io.IOException {
        PacketWriter packet = new PacketWriter().opcode(SendOpcode.INVENTORY_CHANGED).u8(exclusive ? 1 : 0).u8(0).u32(changes.size()).u8(0);
        for (ItemStore.Change change : changes) {
            switch (change.kind) {
                case ADD:
                    packet.u8(0).u8(change.type.getType()).u16(change.slot);
                    if (change.type == client.inventory.MapleInventoryType.EQUIP) {
                        packet.raw(client.inventory.ClassicEquipment.encode(client.inventory.ClassicEquipment.slotFor(change.itemId), change.itemId));
                    } else {
                        writeBundle(packet, change.itemId, change.quantity);
                    }
                    break;
                case QUANTITY:
                    packet.u8(1).u8(change.type.getType()).u16(change.slot).u16(change.quantity);
                    break;
                case MOVE:
                    // Operation 2 (2E126F5): swaps both bag slots; no worn slot, so no trailing byte.
                    packet.u8(2).u8(change.type.getType()).u16(change.slot).u16(change.destination);
                    break;
                default:
                    packet.u8(3).u8(change.type.getType()).u16(change.slot);
                    break;
            }
        }
        return packet.bytes();
    }

    public static byte[] rogerInventory(boolean add) {
        // 2E11B00 reads two flags, a DWORD count, a flag, then action, type and slot.
        PacketWriter writer = new PacketWriter().opcode(SendOpcode.INVENTORY_CHANGED).u8(1).u8(0).u32(1).u8(0)
                                                .u8(add ? 0 : 3).u8(2).u16(ClassicRoger.SLOT);
        if (add) {
            rogerApple(writer);
        }
        return writer.bytes();
    }

    public static byte[] quantityChanged(CashShopStore.BagItem item) {
        PacketWriter packet = inventoryChanges(1);
        writeQuantityChange(packet, item);
        return packet.bytes();
    }

    public static byte[] equipmentMoved(int type, int source, int destination) {
        // Original 2E126F5 reads the destination as a signed short, then swaps both slots.
        PacketWriter packet = inventoryChanges(1).u8(2).u8(type).u16(source).u16(destination);
        // A worn position sets the post-loop field update flag and consumes one more byte.
        if (source < 0 || destination < 0) {
            packet.u8(0);
        }
        return packet.bytes();
    }

    /**
     * INVENTORY_CHANGED operation 5 for a worn item: u8 5, u8 1 (EQUIP), s16 -bodyPart, typed item. Operation 5
     * (2E133B4) reads only the typed item (352A80) and stores it in place with 333050: for type 1 and a
     * negative position from -1 to -31 into the worn slot array (3331D3..3331EF). No trailing byte (only
     * operation 2 sets that flag). Used to show a changed item flag, such as the equip bind.
     */
    public static byte[] equipmentUpdated(int bodyPart, int itemId, int flag) throws java.io.IOException {
        if (bodyPart < 1 || bodyPart > 31) {
            throw new IllegalArgumentException("Invalid body part");
        }
        return inventoryChanges(1).u8(5).u8(1).u16(-bodyPart)
                .raw(client.inventory.ClassicEquipment.encode(bodyPart, itemId, flag)).bytes();
    }

    public static byte[] acknowledgeAction() {
        return inventoryChanges(0).bytes();
    }

    private static PacketWriter inventoryChanges(int count) {
        return new PacketWriter().opcode(SendOpcode.INVENTORY_CHANGED).u8(1).u8(0).u32(count).u8(0);
    }

    public static void writeQuantityChange(PacketWriter packet, CashShopStore.BagItem item) {
        int quantity = item.item.quantity;
        packet.u8(quantity == 0 ? 3 : 1).u8(item.type).u16(item.slot);
        if (quantity != 0) {
            packet.u16(quantity);
        }
    }
}
