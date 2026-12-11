// Credits: NagasakiGG
package scripting.quest;

import java.io.IOException;
import net.server.channel.ClassicGameSession;
import scripting.AbstractScriptManager;
import server.quest.MapleQuest;
import server.quest.ClassicQuests;

/**
 * WZ-backed content API shared by custom NPCs and the generic quest conversation.
 */
public final class QuestConversationData {

    private QuestConversationData() {
    }

    public static void bind(AbstractScriptManager.Api api, int npc, ClassicGameSession session) {
        api.method("getQuestName", args -> data(args).name());
        api.method("getQuestSummary", QuestConversationData::summary);
        api.method("getQuestDialogue", QuestConversationData::dialogue);
        api.method("isQuestInPeriod", args -> data(args).isInPeriod());
        api.method("getQuestStatus", args -> status(session, args));
        api.method("startQuest", args -> QuestScriptManager.start(session.getPlayer().getClient(), data(args).id, npc));
        api.method("completeQuest", args -> QuestScriptManager.end(session.getPlayer().getClient(), data(args).id, npc));
        // MoopleDEV forceStartQuest: starts it at once, without its conversation; the WZ checks still count.
        api.method("forceStartQuest", args -> MapleQuest.commit(session.getPlayer(), data(args).id, npc, false));
    }

    private static String summary(Object[] args) throws IOException {
        int state = (int) AbstractScriptManager.number(args, 1, 0, 2);
        return data(args).summary(state);
    }

    private static String dialogue(Object[] args) throws IOException {
        boolean complete = AbstractScriptManager.number(args, 1, 0, 1) == 1;
        String branch = args.length > 2 ? AbstractScriptManager.text(args, 2) : "";
        return data(args).dialogue(complete, branch);
    }

    private static int status(ClassicGameSession session, Object[] args) throws Exception {
        long id = AbstractScriptManager.number(args, 0, 1, 0xffffffffL);
        return ClassicQuests.status(session.currentCharacter().id, id);
    }

    private static MapleQuest data(Object[] args) throws IOException {
        MapleQuest quest = MapleQuest.getInstance(AbstractScriptManager.number(args, 0, 1, 0xffffffffL));
        if (quest == null) {
            throw new IllegalArgumentException("Unknown WZ quest");
        }
        return quest;
    }
}
