// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import constants.ServerConstants;
import java.io.IOException;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import net.server.handlers.login.ClassicLogin;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * Channel change inside the channel server: u8 channel, u32 tick, u32 client version, 10 bytes.
 */
public final class ChangeChannelHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            requireAvailable(slea, 19);
            int channel = slea.readByte() & 255;
            slea.readInt();
            int version = slea.readInt();
            synchronized (s) {
                if (s.isInCashShop() || channel >= ClassicLogin.channelCount() || version != ServerConstants.VERSION) {
                    throw new IOException("Unexpected channel switch");
                }
                c.setShop(null);
                c.setStorage(null);
                s.changeChannel(channel);
            }
            return true;
        });
    }
}
