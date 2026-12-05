// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import server.CashShop;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * Cash Shop purchase, gift and locker actions.
 */
public final class CashOperationHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            if (s.isInCashShop()) {
                CashShop.action(c.getPlayer().getRecord(), slea, c.getSender());
            }
            return true;
        });
    }
}
