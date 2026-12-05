// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleCharacter;
import client.MapleClient;
import server.maps.MapleMap;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * Own character movement, relayed to the field.
 */
public final class MovePlayerHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            byte[] packet = packet(slea);
            synchronized (s) {
                MapleCharacter chr = c.getPlayer();
                MapleMap map = chr.getMap();
                if (map == null) {
                    return false;
                }
                return map.movePlayer(chr, packet);
            }
        });
    }
}
