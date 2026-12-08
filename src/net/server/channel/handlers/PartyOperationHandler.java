// Credits: NagasakiGG
package net.server.channel.handlers;

import client.CharacterStore;
import client.MapleClient;
import java.io.IOException;
import java.nio.ByteBuffer;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import net.server.world.MapleParty;
import tools.data.input.FlatTable;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * Party create/configure, invite and leave. The Classic client sends a FlatBuffers table: field 0 action,
 * field 1 tag, field 2 the payload table (title or invited name, two option flags).
 */
public final class PartyOperationHandler extends AbstractMaplePacketHandler {

    private static final int PARTY_LEAVE = 1, PARTY_INVITE = 2, PARTY_EXPEL = 4, PARTY_CONFIGURATION = 5;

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

    private static boolean handle(ClassicGameSession session, ByteBuffer data) throws Exception {
        int root = FlatTable.forward(data, 0);
        int action = FlatTable.byteField(data, root, 0);
        int tag = FlatTable.byteField(data, root, 1);
        if (tag == PARTY_CONFIGURATION && (action == 0 || action == 2)) {
            int payload = payload(data, root);
            MapleParty.Options options = new MapleParty.Options(FlatTable.text(data, payload, 0, 64), option(data, payload, 1, 1), option(data, payload, 2, 0));
            MapleParty.createOrConfigure(session, action, options);
        } else if (tag == PARTY_INVITE && action == 3) {
            String name = FlatTable.text(data, payload(data, root), 0, 12);
            CharacterStore.Stored target = name.matches("[A-Za-z0-9]{3,12}") ? CharacterStore.findByName(name) : null;
            if (target != null) {
                MapleParty.invite(session.currentCharacter(), target.id);
            }
        } else if (tag == PARTY_LEAVE && action == 1) {
            MapleParty.leave(session);
        } else if (tag == PARTY_EXPEL && action == 5) {
            // /partyexpel (0x141468DC0 -> 0x14146C200): action=5, tag=4, payload field 0 = u64 target character ID.
            long targetId = FlatTable.longField(data, payload(data, root), 0);
            if (targetId < 1 || targetId > 0xffffffffL) {
                return false;
            }
            MapleParty.expel(session, targetId);
        } else {
            return false;
        }
        return true;
    }

    private static int payload(ByteBuffer data, int root) throws IOException {
        int payload = FlatTable.field(data, root, 2, 4);
        if (payload == 0) {
            throw new IOException("Missing party request payload");
        }
        return FlatTable.forward(data, payload);
    }

    private static int option(ByteBuffer data, int payload, int index, int fallback) throws IOException {
        int offset = FlatTable.field(data, payload, index, 1);
        int option = offset == 0 ? fallback : data.get(offset) & 255;
        if (option > 1) {
            throw new IOException("Invalid party option");
        }
        return option;
    }
}
