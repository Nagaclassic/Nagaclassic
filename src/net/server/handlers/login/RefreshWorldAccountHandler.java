// Credits: NagasakiGG
package net.server.handlers.login;

import client.GameMasters;
import client.MapleClient;
import java.io.IOException;
import net.AbstractMaplePacketHandler;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.LoginPackets;

/**
 * REFRESH_WORLD_ACCOUNT (Classic only): refreshes the account state after the world check.
 */
public final class RefreshWorldAccountHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            byte[] plain = packet(slea);
            int length = plain.length;
            if (!c.isWorldChecked() || length != 3 || plain[2] != 0) {
                throw new IOException("Unexpected world continuation");
            }
            c.announce(LoginPackets.worldAccount(c.getAccID(), c.getAccountName(), GameMasters.enabled(c.getAccID())), "local_account_refresh");
            return true;
        });
    }
}
