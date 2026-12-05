// Credits: NagasakiGG
package net.server.handlers;

import client.MapleClient;
import net.AbstractMaplePacketHandler;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * PONG: the client's answer to the server heartbeat. Nothing to do yet; MoopleDEV records the time.
 */
public final class KeepAliveHandler extends AbstractMaplePacketHandler {

    @Override
    public boolean validateState(MapleClient c) {
        return true;
    }

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
    }
}
