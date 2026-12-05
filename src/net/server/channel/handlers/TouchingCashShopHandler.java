// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import server.CashShop;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * NX balance request inside the Cash Shop.
 */
public final class TouchingCashShopHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            requireAvailable(slea, 0);
            if (s.isInCashShop()) {
                CashShop.showCash(c);
            }
            return true;
        });
    }
}
