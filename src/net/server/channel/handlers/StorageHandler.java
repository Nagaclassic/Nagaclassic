// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import server.MapleStorage;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.StoragePackets;

/**
 * Requests of the open storage window (MoopleDEV StorageHandler): u8 mode, then per mode the fields below
 * (18.11 writers 2153000, 21535E0, 2153D50, 2153DD0, 214A360; analysis/storage/README.md).
 */
public final class StorageHandler extends AbstractMaplePacketHandler {

    private static final int TAKE_OUT = 4, STORE = 5, ARRANGE = 6, MESO = 7, CLOSE = 8;

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                if (s.isInCashShop() || slea.available() < 1) {
                    return false;
                }
                int mode = slea.readByte() & 0xff;
                MapleStorage storage = c.getStorage();
                if (mode == CLOSE) {
                    c.setStorage(null);
                    return true;
                }
                if (storage == null || !s.inField() || !s.npcOnMap(storage.getNpcId())) {
                    c.setStorage(null);
                    c.announce(StoragePackets.error(StoragePackets.FAILED), "local_storage_not_open");
                    return true;
                }
                switch (mode) {
                    case TAKE_OUT: {
                        requireAvailable(slea, 4);
                        int type = slea.readByte() & 0xff;
                        int index = slea.readByte() & 0xff;
                        storage.takeOut(type, index, slea.readShort() & 0xffff);
                        return true;
                    }
                    case STORE: {
                        requireAvailable(slea, 8);
                        int slot = slea.readShort();
                        int itemId = slea.readInt();
                        storage.store(slot, itemId, slea.readShort() & 0xffff);
                        return true;
                    }
                    case ARRANGE:
                        storage.arrange();
                        return true;
                    case MESO:
                        requireAvailable(slea, 8);
                        storage.meso(slea.readLong());
                        return true;
                    default:
                        return false;
                }
            }
        });
    }
}
