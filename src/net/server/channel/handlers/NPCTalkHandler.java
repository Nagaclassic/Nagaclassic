// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import scripting.npc.NPCScriptManager;
import server.life.MapleLifeFactory;
import server.life.MapleNPC;
import server.maps.MapleMap;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * Click on an NPC (MoopleDEV NPCTalkHandler): u32 object ID, i16 x, i16 y, u32 0xFFFFFFFF. The NPC answers with the
 * first of:
 * 1. its script (shops, GM tools, custom dialogue);
 * 2. one of its String.wz/Npc.img dialogue lines (d0, d1, ...);
 * 3. a line naming the unscripted NPC.
 * Quests are not part of it: the client offers them itself with the quest bulb (QuestActionHandler).
 */
public final class NPCTalkHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            requireAvailable(slea, 12);
            long oid = Integer.toUnsignedLong(slea.readInt());
            slea.readPos();
            int context = slea.readInt();
            synchronized (s) {
                if (context != -1 || s.isInCashShop()) {
                    return true;
                }
                if (NPCScriptManager.isTalking(c)) {
                    // Repeated clicks (lag) while a dialogue is open: the client still shows the first one; a second
                    // dialogue on top of it disconnects the client (MoopleDEV ignores the click the same way).
                    return true;
                }
                MapleMap map = s.fieldLife().map();
                MapleNPC npc = map == null ? null : map.getNPCByOid(oid);
                if (npc == null) {
                    throw new IOException("Unknown NPC object on this map");
                }
                talk(c, npc);
            }
            return true;
        });
    }

    private static void talk(MapleClient c, MapleNPC npc) throws Exception {
        if (NPCScriptManager.start(c, npc.getId(), "start", false)) {
            return;
        }
        List<String> lines = MapleLifeFactory.getNPCDialogue(npc.getId());
        if (!lines.isEmpty()) {
            NPCScriptManager.speak(c, npc.getId(), lines.get(ThreadLocalRandom.current().nextInt(lines.size())));
            return;
        }
        NPCScriptManager.speak(c, npc.getId(), "I am " + npc.getName() + " and have the ID " + npc.getId() + ". Unfortunately I am not scripted yet.");
    }
}
