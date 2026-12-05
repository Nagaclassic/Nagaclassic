// Credits: NagasakiGG
package net.server.channel.handlers;


import client.MapleClient;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import scripting.npc.NPCScriptManager;
import scripting.quest.QuestScriptManager;
import server.quest.MapleQuest;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * QUEST_ACTION (MoopleDEV QuestActionHandler), sent by the client's quest bulb and dialogues (18.11 1F088B0, 1F13010, 2DAA660):
 * <ul>
 * <li>0 restore lost start items: u32 quest, u32 count, u32 item IDs.</li>
 * <li>1 start, 2 complete, after the client showed the quest's own Say lines: u32 quest, u32 NPC, i16 x, i16 y (not for every
 * kind of quest), u32 answer or index of the chosen reward (-1 none).</li>
 * <li>3 forfeit (also the client's decline): u32 quest.</li>
 * <li>4 start, 5 complete, 6 demands not met, for a stage with startscript, endscript or failscript: u32 quest, u32 NPC, i16 x,
 * i16 y. The server owns that dialogue.</li>
 * <li>7 the client showed the lines of the quest result: u32 quest, no answer.</li>
 * </ul>
 */
public final class QuestActionHandler extends AbstractMaplePacketHandler {

    /** The script names of actions 4, 5 and 6. */
    private static final String[] STAGES = { "Check/0/startscript", "Check/1/endscript", "Check/1/failscript" };

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                return questAction(s, c, slea);
            }
        });
    }

    private static boolean questAction(ClassicGameSession s, MapleClient c, SeekableLittleEndianAccessor slea) throws Exception {
        if (slea.available() == 0) {
            return false;
        }
        int action = slea.readByte() & 255;
        switch (action) {
            case 0:
                return restoreLostItems(c, slea);
            case 1:
            case 2:
                return nativeStage(s, c, slea, action == 2);
            case 3:
                return slea.available() == 4 && MapleQuest.forfeit(c.getPlayer(), Integer.toUnsignedLong(slea.readInt()));
            case 4:
            case 5:
            case 6:
                return scriptedStage(s, c, slea, action);
            case 7:
                return slea.available() == 4;
            default:
                return false;
        }
    }

    private static boolean restoreLostItems(MapleClient c, SeekableLittleEndianAccessor slea) throws Exception {
        if (slea.available() < 8) {
            return false;
        }
        long questId = Integer.toUnsignedLong(slea.readInt());
        long count = Integer.toUnsignedLong(slea.readInt());
        if (slea.available() != count * 4) {
            return false;
        }
        List<Integer> items = new ArrayList<>();
        while (slea.available() > 0) {
            items.add(slea.readInt());
        }
        return MapleQuest.restoreLostItems(c.getPlayer(), questId, items);
    }

    private static boolean nativeStage(ClassicGameSession s, MapleClient c, SeekableLittleEndianAccessor slea, boolean complete) throws Exception {
        if (slea.available() != 12 && slea.available() != 16) {
            throw new IOException("Unexpected quest action " + (complete ? 2 : 1) + " length " + slea.available());
        }
        long questId = Integer.toUnsignedLong(slea.readInt());
        int npc = slea.readInt();
        if (slea.available() == 8) {
            slea.readPos();
        }
        int selection = slea.readInt();
        requireNearby(s, c, questId, npc, complete);
        return MapleQuest.confirm(c.getPlayer(), questId, npc, complete, false, complete ? selection : -1);
    }

    private static boolean scriptedStage(ClassicGameSession s, MapleClient c, SeekableLittleEndianAccessor slea, int action) throws Exception {
        if (slea.available() != 12) {
            return false;
        }
        long questId = Integer.toUnsignedLong(slea.readInt());
        int npc = slea.readInt();
        MapleQuest quest = MapleQuest.getInstance(questId);
        // The client also sends these requests by itself, e.g. at login: they must not replace an open dialogue.
        if (quest == null || quest.text(STAGES[action - 4]).isEmpty() || NPCScriptManager.isTalking(c)) {
            return false;
        }
        requireNearby(s, c, questId, npc, action != 4);
        return action == 4 ? QuestScriptManager.start(c, questId, npc) : QuestScriptManager.end(c, questId, npc);
    }

    private static void requireNearby(ClassicGameSession s, MapleClient c, long questId, int npc, boolean complete) throws IOException {
        if (s.isInCashShop() || !MapleQuest.isNpcNearby(c.getPlayer(), questId, npc, complete)) {
            throw new IOException("Quest NPC " + npc + " is not on the current map (quest " + questId + ")");
        }
    }
}
