// Credits: NagasakiGG
package net.server.channel.handlers;

import client.KeymapStore;
import client.MapleClient;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * NagaClassic: senders 18.11 1A01A10 and 1A021B0 (06.11 1A91E09, 1A92140) send all 32 quick slot keys as u32
 * when they differ from the last saved state (analysis/keymap/README.md).
 */
public final class QuickslotChangeHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                requireAvailable(slea, KeymapStore.QUICKSLOT_COUNT * 4);
                int[] keys = new int[KeymapStore.QUICKSLOT_COUNT];
                for (int i = 0; i < keys.length; i++) {
                    keys[i] = slea.readInt();
                }
                c.getPlayer().changeQuickslots(keys);
            }
            return true;
        });
    }
}
