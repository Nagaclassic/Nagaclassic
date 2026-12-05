// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * Automatic ability point distribution: u32 tick, u32 pair count, then u32 stat mask and u32 count per pair.
 */
public final class AutoAssignHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                if (!s.isInCashShop()) {
                    DistributeAPHandler.assign(slea, c, true);
                }
            }
            return true;
        });
    }
}
