// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * CANCEL_BUFF (MoopleDEV CancelBuffHandler), the client's skill cancel request 297FDD0: u32 skill ID, u32, u8 and
 * a 124-byte temporary stat mask. The client sends it for an icon click, when a toggle is cast again and when an
 * action ends its own state. The skill ID alone names the buff; a buff that is not active is ignored.
 */
public final class CancelBuffHandler extends AbstractMaplePacketHandler {

    /** Skill ID of the request; IOException when the layout differs. */
    public static int parse(SeekableLittleEndianAccessor slea) throws java.io.IOException {
        requireAvailable(slea, 4 + 4 + 1 + 124);
        return slea.readInt();
    }

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            int source = parse(slea);
            s.getPlayer().cancelEffect(source);
            return true;
        });
    }
}
