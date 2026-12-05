// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import client.inventory.MapleInventoryType;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import server.MapleInventoryManipulator;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * Moves, merges, drops or equips an item (MoopleDEV ItemMoveHandler).
 */
public final class ItemMoveHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                if (s.isInCashShop() || slea.available() != 11) {
                    return false;
                }
                // Writer 2CDB3E3: u32 tick, u8 type, s16 source, s16 destination, s16 quantity.
                slea.skip(4);
                MapleInventoryType type = MapleInventoryType.getByType(slea.readByte());
                short src = slea.readShort();
                short dst = slea.readShort();
                short quantity = slea.readShort();
                if (type == MapleInventoryType.USE || type == MapleInventoryType.SETUP || type == MapleInventoryType.ETC) {
                    if (dst == 0) {
                        MapleInventoryManipulator.drop(c, type, src, quantity);
                    } else {
                        MapleInventoryManipulator.moveStack(c, type, src, dst);
                    }
                    return true;
                }
                if (type != MapleInventoryType.EQUIP && type != MapleInventoryType.CASH_EQUIP) {
                    return false;
                }
                // Quantity is the sentinel -1 for equipment. Cash equipment cannot be dropped: move answers with a
                // rejection, so the client's request latch is released.
                if (dst == 0 && type == MapleInventoryType.EQUIP) {
                    MapleInventoryManipulator.dropEquipment(c, src);
                    return true;
                }
                MapleInventoryManipulator.move(c, type, src, dst);
                return true;
            }
        });
    }
}
