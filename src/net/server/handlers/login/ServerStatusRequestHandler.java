// Credits: NagasakiGG
package net.server.handlers.login;

import client.MapleClient;
import java.io.IOException;
import net.AbstractMaplePacketHandler;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.LoginPackets;

/**
 * SERVERSTATUS_REQUEST (Classic world check): answers with the channel status of world 0.
 */
public final class ServerStatusRequestHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            byte[] plain = packet(slea);
            int length = plain.length;
            if (length != 9) {
                throw new IOException("Unexpected world-check state/size");
            }
            long world = (plain[3] & 255L) | ((plain[4] & 255L) << 8) | ((plain[5] & 255L) << 16) | ((plain[6] & 255L) << 24);
            int internal = constants.ServerConstants.worldOfClientId(world);
            if (internal < 0) {
                throw new IOException("Requested world is not configured");
            }
            // The session keeps the internal world (characters.world); packets carry the client ID.
            c.setWorld(internal);
            c.announce(LoginPackets.channelStatus(world), "local_channel_status");
            c.setWorldChecked(true);
            return true;
        });
    }
}
