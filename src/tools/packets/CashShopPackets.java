// Credits: NagasakiGG
package tools.packets;

import constants.ItemConstants;
import client.CashShopStore;
import client.CharacterStore;
import constants.ServerConstants;
import java.io.IOException;
import net.SendOpcode;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import server.CashShop;
import tools.data.output.PacketWriter;

/**
 * Cash Shop entry, balance and locker transfer results.
 */
public final class CashShopPackets {

    private CashShopPackets() {
    }

    private static final int WITHDRAWN = 0x19, DEPOSITED = 0x1b;

    public static byte[] cashEntry(CharacterStore.Stored c) throws Exception {
        PacketWriter w = new PacketWriter().opcode(SendOpcode.SET_CASH_SHOP)
                                           .u64(constants.ClassicFormulas.toFileTime(System.currentTimeMillis()));
        return w.raw(FieldEntryPackets.fullData(c)).raw(entryTail()).bytes();
    }

    /**
     * The Cash Shop stage's own data after CharacterData (18.11 constructor E05010), all lists empty: 3 u8, then the
     * catalog changes u16, u16, u32 (2D56370). The client of 18.11.2026 also reads u32, u32, u32, u16 (E1D360) and u16
     * (E070F0); without them it reads past the end of the packet and crashes when the shop opens.
     */
    static byte[] entryTail() {
        PacketWriter w = new PacketWriter().u8(0).u8(0).u8(0).u16(0).u16(0).u32(0);
        if (ServerConstants.getClientBuild() >= 20261118) {
            w.u32(0).u32(0).u32(0).u16(0).u16(0);
        }
        return w.bytes();
    }

    public static byte[] cashBalances(int nx) {
        return new PacketWriter().opcode(SendOpcode.CASH_BALANCE).u32(nx).u32(0).u32(0).bytes();
    }

    public static byte[] withdrawalResult(CashShopStore.BagItem item) throws IOException {
        PacketWriter packet = operation(WITHDRAWN).u8(1).u16(item.slot);
        addCashItemInformation(packet, item.item);
        return packet.u32(0).u8(0).bytes();
    }

    public static byte[] depositResult(CashShopStore.Item item) throws IOException {
        PacketWriter packet = operation(DEPOSITED).u8(0);
        addCashItemInfo(packet, item);
        return packet.bytes();
    }

    /** MoopleDEV showCashInventory: the account's locker (CASH_SHOP_RESULT 0x04). */
    public static byte[] showCashInventory(List<CashShopStore.Item> items) throws IOException {
        PacketWriter packet = operation(0x04).u8(0).u16(items.size());
        for (CashShopStore.Item item : items) {
            addCashItemInfo(packet, item);
        }
        return packet.u16(0).u16(0).u16(0).u16(0).bytes();
    }

    /** One locker entry: cash serial, owner, SN, sender, expiry, then the embedded typed item. */
    public static void addCashItemInfo(PacketWriter packet, CashShopStore.Item item) throws IOException {
        byte[] sender = Arrays.copyOf(item.sender.getBytes(StandardCharsets.UTF_8), 13);
        // The locker draws the embedded typed item selected by the last flag.
        packet.u64(item.id).u32(item.accountId).u32(0).u32(item.itemId).u32(item.serial).u16(item.quantity).raw(sender)
              .u64(CashShop.expiry(item.expiresMs)).u32(0).u64(0).u32(0).u32(0).u8(0).u8(0).u8(0).u8(1);
        addCashItemInformation(packet, item);
    }

    /** MoopleDEV addCashItemInformation: a cash item as typed item (equipment, bundle or pet). */
    public static void addCashItemInformation(PacketWriter packet, CashShopStore.Item item) throws IOException {
        int category = ItemConstants.category(item.itemId);
        int type = category == 500 ? 3 : ItemConstants.isEquip(item.itemId) ? 1 : 2;
        long time = CashShop.expiry(item.expiresMs);
        // Native 352AF0 common header with a cash serial.
        packet.u8(type).u32(item.itemId).u8(1).u64(item.id).u64(time).u32(0xffffffffL).u8(0);
        if (type == 3) {
            byte[] name = CashShop.petName(item.itemId).getBytes(StandardCharsets.UTF_8);
            // 31D790 treats the ordinary permanent sentinel as a dead pet.
            packet.raw(Arrays.copyOf(name, 13)).u8(1).u16(0).u8(100).u64(CashShop.expiry(item.petLifeMs)).u16(0).u16(0).u32(0)
                  .u16(0).u8(0).u32(0xffffffffL).u16(100).u16(0).u32(0);
        } else if (type == 1) {
            // 353650 has no attributes or upgrade data for a fresh cosmetic.
            // Cash serials omit the extra ID in the noncash record.
            packet.raw(new byte[99]);
            if (category == 166) {
                packet.u16(0).u32(0).u32(0).text("").u32(0).u64(0).u32(0);
            }
        } else {
            InventoryPackets.writeBundleTrailing(packet, item.quantity);
        }
    }

    public static PacketWriter operation(int type) {
        return new PacketWriter().opcode(SendOpcode.CASH_SHOP_RESULT).u8(type);
    }
}
