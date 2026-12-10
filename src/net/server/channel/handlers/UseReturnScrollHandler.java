// Credits: NagasakiGG
package net.server.channel.handlers;

import constants.ItemConstants;
import client.CharacterStore;
import client.MapleCharacter;
import client.MapleClient;
import client.inventory.ItemStore;
import client.inventory.MapleInventoryType;
import java.io.IOException;
import java.sql.Connection;
import java.util.Collections;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import server.MapleItemInformationProvider;
import server.maps.ClassicMaps;
import tools.DatabaseConnection;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.InventoryPackets;

/**
 * USE_RETURN_SCROLL 0x125 (MoopleDEV UseItemHandler for 203xxxx), client sender 2D5B4F0 for item IDs 2030000..2039999
 * (dispatcher 1785840): u32 tick, u16 slot, u32 item ID. The client then sets its request latch and waits, so every request
 * is answered. Item.wz spec/moveTo names the town; 999999999 is the map's own return map.
 */
public final class UseReturnScrollHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                if (!s.inField() || slea.available() != 10) {
                    c.announce(InventoryPackets.acknowledgeAction(), "local_return_scroll_malformed");
                    return false;
                }
                slea.readInt();
                int slot = Short.toUnsignedInt(slea.readShort());
                int itemId = slea.readInt();
                long town = town(c.getPlayer(), itemId);
                if (town < 0 || !consume(c, slot, itemId)) {
                    c.announce(InventoryPackets.acknowledgeAction(), "local_return_scroll_rejected");
                    return true;
                }
                c.getPlayer().changeMap(town, ClassicMaps.load(town).returnPortal());
                return true;
            }
        });
    }

    /** The map a scroll leads to from here, or -1 when the item is no return scroll, the map is missing or the character is dead. */
    private static long town(MapleCharacter chr, int itemId) throws Exception {
        int moveTo = ItemConstants.isReturnScroll(itemId) ? MapleItemInformationProvider.getInstance().getMoveTo(itemId) : 0;
        if (moveTo <= 0 || chr.reloadHp() <= 0) {
            return -1;
        }
        long town = moveTo == ClassicMaps.NO_MAP ? ClassicMaps.load(chr.getMapId()).returnMap : moveTo;
        try {
            ClassicMaps.load(town).portal(0);
            return town;
        } catch (IOException missing) {
            return -1;
        }
    }

    private static boolean consume(MapleClient c, int slot, int itemId) throws Exception {
        CharacterStore.Stored character = c.getPlayer().getRecord();
        ItemStore.Change change = DatabaseConnection.inOptionalTransaction(
                connection -> ItemStore.removeFromSlot(connection, character.id, MapleInventoryType.USE, slot, itemId, 1));
        if (change == null) {
            return false;
        }
        c.getPlayer().invalidateInventory();
        c.announce(InventoryPackets.changes(Collections.singletonList(change), true), "local_return_scroll_used");
        return true;
    }
}
