// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import java.io.IOException;
import net.AbstractMaplePacketHandler;
import scripting.npc.NPCScriptManager;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * Answer inside an NPC dialogue (MoopleDEV NPCMoreTalkHandler): u32 0, u8 dialogue type, u8 action, then the
 * selection or number of a menu or number prompt.
 */
public final class NPCMoreTalkHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            if (slea.available() < 6 || slea.readInt() != 0) {
                throw new IOException("Unexpected dialogue reply");
            }
            int lastMsg = slea.readByte() & 255;
            int action = slea.readByte() & 255;
            NPCScriptManager.action(c, lastMsg, action, slea);
            return true;
        });
    }
}
