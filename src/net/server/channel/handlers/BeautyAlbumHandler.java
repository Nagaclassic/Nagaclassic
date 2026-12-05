// Credits: NagasakiGG
package net.server.channel.handlers;

import java.io.IOException;
import client.BeautyAlbumStore;
import client.CharacterStore;
import client.MapleClient;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.BeautyAlbumPackets;

/**
 * Beauty Album save, apply and delete (Classic only).
 */
public final class BeautyAlbumHandler extends AbstractMaplePacketHandler {

    private static final Logger LOG = Logger.getLogger(ClassicGameSession.class.getName());

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                int action = slea.available() > 0 ? Byte.toUnsignedInt(slea.readByte()) : 0;
                int category = 0;
                Map<Integer, Integer> looks = null;
                BeautyAlbumStore.Action change = BeautyAlbumStore.Action.fromCode(action);
                CharacterStore.Stored character = c.getPlayer().getRecord();
                if (s.inField() && change != null && slea.available() == 6) {
                    category = slea.readInt();
                    int slot = slea.readShort();
                    try {
                        looks = BeautyAlbumStore.change(character.accountId, character.id, category, slot, change);
                    } catch (SQLException failure) {
                        LOG.log(Level.WARNING, "Could not update the Beauty Album", failure);
                    }
                }
                s.getSend().packet(BeautyAlbumPackets.result(action, category, looks), "local_beauty_album_result");
                if (looks != null && change == BeautyAlbumStore.Action.APPLY) {
                    s.refreshField();
                    sendAlbum(c);
                }
                return true;
            }
        });
    }

    /** All saved looks of the character; nothing when it has none (or the table is missing). */
    public static void sendAlbum(MapleClient c) throws IOException {
        List<Map<Integer, Integer>> categories = new ArrayList<>(3);
        try {
            for (int category = 0; category < 3; category++) {
                Map<Integer, Integer> looks = BeautyAlbumStore.list(c.getPlayer().getRecord().accountId, c.getPlayer().getRecord().id, category);
                if (looks == null) return;
                categories.add(looks);
            }
        } catch (SQLException failure) {
            LOG.log(Level.WARNING, "Could not load the Beauty Album", failure);
            return;
        }
        if (categories.stream().anyMatch(looks -> !looks.isEmpty())) {
            c.announce(BeautyAlbumPackets.snapshot(categories), "local_beauty_album_snapshot");
        }
    }
}
