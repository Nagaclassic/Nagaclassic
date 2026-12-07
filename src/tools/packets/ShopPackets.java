// Credits: NagasakiGG
package tools.packets;

import java.io.IOException;
import java.util.List;
import net.SendOpcode;
import server.MapleItemInformationProvider;
import server.MapleShopItem;
import tools.data.output.PacketWriter;

/**
 * Classic NPC shop packets verified against Localhost_v2.0.0.exe (0x055E OPEN_NPC_SHOP,
 * 0x055F CONFIRM_SHOP_TRANSACTION).
 */
public final class ShopPackets {

    public static final int BUY_OK = 0x00;
    public static final int NOT_ENOUGH_MESOS = 0x02;
    public static final int INVENTORY_FULL = 0x03;
    public static final int ERROR = 0x08;
    public static final int UNLOCK = 0x10;

    private ShopPackets() {
    }

    /** Encodes CShopDlg::OnPacket OpenShop (0x055E) for one shop's item list. */
    public static byte[] openShop(int npcId, List<MapleShopItem> items, MapleItemInformationProvider ii) throws IOException {
        PacketWriter w = new PacketWriter()
                .opcode(SendOpcode.OPEN_NPC_SHOP)
                .u32(npcId)
                .u8(0)
                .u32(0)
                .u32(0)
                .text("")
                .u32(0)
                .u16(items.size());
        for (MapleShopItem item : items) {
            writeItem(w, item, ii);
        }
        return w.bytes();
    }

    private static void writeItem(PacketWriter w, MapleShopItem item, MapleItemInformationProvider ii) throws IOException {
        int itemId = item.itemId;
        boolean rechargeable = ii.isRechargeable(itemId);
        int maxPerSlot = (itemId / 1000000 == 1 || rechargeable) ? 1 : Math.max(1, ii.getSlotMax(itemId));
        w.u32(0)
                .u32(0)
                .u32(itemId)
                .u32(0)
                .u32(0)
                .u32(0)
                .u64(InventoryPackets.PERMANENT_EXPIRATION)
                .u32(0)
                .u64(0)
                .u32(0)
                .u32(item.price)
                .u32(0)
                .u32(item.reqItem)
                .u32(item.reqItemQ)
                // Must be 1 so the Classic client allocates the price record at [rdi+0x70] for GetPrice.
                .u8(1)
                .u32(0)
                .u8(0)
                .u8(0)
                .text("")
                .u32(0)
                .text("")
                .u64(0)
                .u64(0)
                .u32(0)
                .u32(0)
                .u32(0)
                .u8(0)
                .u32(0)
                .u16(0)
                .u16(0)
                .u8(0)
                .u64(0)
                .u64(0)
                .u32(0)
                .u16(0)
                .u8(0)
                .u32(0)
                .text("")
                .u32(0)
                .u32(0)
                .text("")
                .u32(0)
                .u32(0)
                .text("")
                .u32(0)
                .u8(0)
                .text("")
                .u32(0)
                .u32(0)
                .u32(0);
        if (rechargeable) {
            w.u64(Double.doubleToRawLongBits(ii.getUnitPrice(itemId)));
        } else {
            w.u16(1);
        }
        w.u16(maxPerSlot).u8(0).u8(0);
    }

    /** Transaction result on 0x055F after a successful buy (code 0x00). */
    public static byte[] confirmBuy(int itemId) {
        return new PacketWriter()
                .opcode(SendOpcode.CONFIRM_SHOP_TRANSACTION)
                .u8(BUY_OK)
                .u8(0)
                .u32(itemId)
                .u32(0)
                .bytes();
    }

    /** Transaction result on 0x055F (0x02 mesos, 0x03 inventory full, 0x10 silent unlock). */
    public static byte[] confirm(int code) {
        return new PacketWriter()
                .opcode(SendOpcode.CONFIRM_SHOP_TRANSACTION)
                .u8(code)
                .bytes();
    }
}
