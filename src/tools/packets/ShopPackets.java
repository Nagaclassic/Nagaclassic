/*
This file is part of the OdinMS Maple Story Server
Copyright (C) 2008 Patrick Huy <patrick.huy@frz.cc>
Matthias Butz <matze@odinms.de>
Jan Christian Meyer <vimes@odinms.de>

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as
published by the Free Software Foundation version 3 as published by
the Free Software Foundation. You may not use, modify or distribute
this program under any other version of the GNU Affero General Public
License.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU Affero General Public License for more details.

You should have received a copy of the GNU Affero General Public License
along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
package tools.packets;

import constants.ItemConstants;
import java.io.IOException;
import java.util.List;
import net.SendOpcode;
import server.MapleItemInformationProvider;
import server.MapleShopItem;
import tools.data.output.PacketWriter;

/**
 * Classic NPC shop packets for MSCW 3.0.0 (0x0553 OPEN_NPC_SHOP, 0x0554 CONFIRM_SHOP_TRANSACTION).
 */
public final class ShopPackets {

    public static final int BUY_OK = 0x00;
    public static final int NOT_ENOUGH_MESOS = 0x02;
    public static final int INVENTORY_FULL = 0x03;
    public static final int ERROR = 0x08;
    public static final int UNLOCK = 0x10;
    public static final int CITIZENSHIP_REQUIRED = 0x27;
    public static final int CITIZENSHIP_GRADE_REQUIRED = 0x28;

    private ShopPackets() {
    }

    /** Encodes CShopDlg::OnPacket OpenShop (0x0553) for one shop's item list. */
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
        int maxPerSlot = (ItemConstants.isEquip(itemId) || rechargeable) ? 1 : Math.max(1, ii.getSlotMax(itemId));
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
                // The client drops rows whose sale end (item + 0xA4) precedes its current time.
                .u64(InventoryPackets.PERMANENT_EXPIRATION)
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
                .u32(item.citizenshipDiscount)
                .u32(item.citizenshipTown)
                .u32(item.citizenshipGrade);
        if (rechargeable) {
            w.u64(Double.doubleToRawLongBits(ii.getUnitPrice(itemId)));
        } else {
            w.u16(1);
        }
        w.u16(maxPerSlot).u8(0).u8(0);
    }

    /** Transaction result on 0x0554 after a successful buy (code 0x00). */
    public static byte[] confirmBuy(int itemId) {
        return new PacketWriter()
                .opcode(SendOpcode.CONFIRM_SHOP_TRANSACTION)
                .u8(BUY_OK)
                .u8(0)
                .u32(itemId)
                .u32(0)
                .bytes();
    }

    /**
     * Transaction result on 0x0554 (0x02 mesos, 0x03 inventory full, 0x08 error + u32, 0x10 silent unlock).
     * Localhost_v2.0.0.exe 0x1FA0B10 (Decode1 0x773BF0, Decode4 0x773D30): code 0x08 reads a u32 value (0 for NPC shops).
     */
    public static byte[] confirm(int code) {
        PacketWriter w = new PacketWriter()
                .opcode(SendOpcode.CONFIRM_SHOP_TRANSACTION)
                .u8(code);
        if (code == ERROR) {
            w.u32(0);
        }
        return w.bytes();
    }

    /** 0x0554 code 0x27 (18.11 0x141FA0B10:752): u32 townId; "[Temp][Todo] %s citizenship required." */
    public static byte[] citizenshipRequired(int townId) {
        return new PacketWriter()
                .opcode(SendOpcode.CONFIRM_SHOP_TRANSACTION)
                .u8(CITIZENSHIP_REQUIRED)
                .u32(townId)
                .bytes();
    }

    /** 0x0554 code 0x28 (18.11 0x141FA0B10:776): u32 townId, u32 grade; "%s Citizenship grade %d or higher required." */
    public static byte[] citizenshipGradeRequired(int townId, int grade) {
        return new PacketWriter()
                .opcode(SendOpcode.CONFIRM_SHOP_TRANSACTION)
                .u8(CITIZENSHIP_GRADE_REQUIRED)
                .u32(townId)
                .u32(grade)
                .bytes();
    }
}
