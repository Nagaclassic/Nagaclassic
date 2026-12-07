// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleCharacter;
import client.MapleClient;
import net.AbstractMaplePacketHandler;
import server.maps.MapleMap;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * Handles C2S REACTOR_HIT (0x032D): u32 oid, u32 action, u16 delay, u32 0.
 */
public final class ReactorHitHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            synchronized (c.getSessionLock()) {
                MapleCharacter chr = c.getPlayer();
                MapleMap map = chr == null ? null : chr.getMap();
                if (chr == null || slea.available() < 14) {
                    return false;
                }
                if (map == null) {
                    return true;
                }
                long oid = slea.readInt() & 0xffffffffL;
                int action = slea.readInt();
                int delay = slea.readShort() & 0xffff;
                map.hitReactor(chr, oid, action, delay);
                return true;
            }
        });
    }
}
