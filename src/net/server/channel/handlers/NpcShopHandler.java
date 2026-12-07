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
