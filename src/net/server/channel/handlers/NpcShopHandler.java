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
// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleCharacter;
import client.MapleClient;
import net.AbstractMaplePacketHandler;
import server.MapleShop;
import server.maps.MapleMap;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.ShopPackets;

/**
 * Handles C2S NPC_SHOP_ACTION (0x00F7): 0=buy, 1=sell, 2=recharge, 3=close.
 */
public final class NpcShopHandler extends AbstractMaplePacketHandler {

    private static final int BUY = 0;
    private static final int SELL = 1;
    private static final int RECHARGE = 2;
    private static final int CLOSE = 3;

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            synchronized (c.getSessionLock()) {
                MapleCharacter chr = c.getPlayer();
                if (chr == null || chr.getMap() == null || slea.available() < 1) {
                    return false;
                }
                int mode = slea.readByte() & 0xff;
                if (mode == CLOSE) {
                    c.setShop(null);
                    return true;
                }
                MapleShop shop = c.getShop();
                MapleMap map = chr.getMap();
                if (shop == null || map == null || !map.containsNPC(shop.getNpcId())) {
                    c.setShop(null);
                    c.announce(ShopPackets.confirm(ShopPackets.UNLOCK), "local_shop_not_open");
                    return true;
                }
                switch (mode) {
                    case BUY: {
                        requireAvailable(slea, 8);
                        int slotIndex = slea.readShort() & 0xffff;
                        int itemId = slea.readInt();
                        int quantity = slea.readShort() & 0xffff;
                        shop.buy(c, slotIndex, itemId, quantity);
                        return true;
                    }
                    case SELL: {
                        requireAvailable(slea, 8);
                        int slot = slea.readShort();
                        int itemId = slea.readInt();
                        int quantity = slea.readShort() & 0xffff;
                        shop.sell(c, slot, itemId, quantity);
                        return true;
                    }
                    case RECHARGE: {
                        requireAvailable(slea, 2);
                        int slot = slea.readShort();
                        shop.recharge(c, slot);
                        return true;
                    }
                    default:
                        return false;
                }
            }
        });
    }
}
