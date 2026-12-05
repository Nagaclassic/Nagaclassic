// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import java.io.IOException;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * TAKE_DAMAGE (MoopleDEV TakeDamageHandler): the character was hurt. All 17 client senders fill one record and call
 * the writer 2BAB50: u32, s32 cause (-6 for a map effect at 28A0B7D), s32 damage, then 146 bytes; four of them append
 * up to three u32. The damage is the client's result after its own reductions; 0 or less is a miss.
 * The HP loss is taken here, the Magic Guard share from MP (MapleCharacter.takeDamage).
 */
public final class TakeDamageHandler extends AbstractMaplePacketHandler {

    private static final int RECORD = 158;

    /** Cause and damage of the request; IOException when it is shorter than the record or has another tail. */
    public static int[] parse(SeekableLittleEndianAccessor slea) throws IOException {
        long tail = slea.available() - RECORD;
        if (tail < 0 || tail > 12 || tail % 4 != 0) {
            throw new IOException("Unexpected damage request size");
        }
        slea.readInt();
        return new int[] { slea.readInt(), slea.readInt() };
    }

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            int[] hit = parse(slea);
            synchronized (s) {
                if (!s.inField()) return false;
                if (hit[1] > 0) s.getPlayer().takeDamage(hit[1]);
            }
            return true;
        });
    }
}
