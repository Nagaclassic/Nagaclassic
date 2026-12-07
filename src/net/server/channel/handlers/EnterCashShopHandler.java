// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * Enters the Cash Shop: u32 tick, u8 0 or 1.
 */
public final class EnterCashShopHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            requireAvailable(slea, 5);
            slea.readInt();
            readBoolean(slea);
            c.setShop(null);
            c.setStorage(null);
            s.enterCashShop();
            return true;
        });
    }
}
