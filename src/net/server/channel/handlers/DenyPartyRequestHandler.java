// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import java.io.IOException;
import java.nio.ByteBuffer;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import net.server.world.MapleParty;
import tools.data.input.FlatTable;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * Answer to a party invitation (FlatBuffers table: command 0x1b/0x1c, status, u64 party ID; status 5
 * accepts, 0 only acknowledges that the dialog was queued).
 */
public final class DenyPartyRequestHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            if (s.isInCashShop()) {
                return false;
            }
            return handle(s, FlatTable.data(slea));
        });
    }

    private static boolean handle(ClassicGameSession session, ByteBuffer data) throws IOException {
        int root = FlatTable.forward(data, 0);
        int command = FlatTable.byteField(data, root, 0);
        if (command != 0x1b && command != 0x1c) {
            return false;
        }
        int status = FlatTable.byteField(data, root, 1);
        if (status == 0) {
            return true;
        }
        int idField = FlatTable.field(data, root, 2, 8);
        if (idField == 0) {
            throw new IOException("Missing party invitation ID");
        }
        MapleParty.answer(session, data.getLong(idField), status);
        return true;
    }
}
