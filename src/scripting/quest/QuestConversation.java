// Credits: NagasakiGG
package scripting.quest;

import net.server.channel.ClassicGameSession;
import scripting.AbstractScriptDialogue;
import scripting.AbstractScriptManager;
import scripting.PlayerScriptApi;
import server.quest.MapleQuest;
import server.quest.ClassicQuests;
import server.quest.ClassicRoger;
import tools.packets.NpcPackets;

/**
 * The server's dialogue of one quest stage: its JS conversation, or the quest's own WZ lines when there is no script for it
 * (MoopleEurope WzQuestDialogue). The "yes" lines come from the client itself after the quest result.
 */
public final class QuestConversation extends AbstractScriptDialogue {

    private final MapleQuest quest;
    private final boolean complete;
    private final QuestScriptManager script;
    private boolean committed;
    private int page;
    private java.util.List<String> lines = java.util.Collections.emptyList();
    private boolean choice, after;

    public QuestConversation(ClassicGameSession session, int npc, MapleQuest quest, boolean complete) throws Exception {
        super(session, npc);
        this.quest = quest;
        this.complete = complete;
        script = QuestScriptManager.open(quest.id, complete, createApi());
    }

    public boolean hasScript() {
        return script != null;
    }

    private AbstractScriptManager.Api createApi() {
        AbstractScriptManager.Api api = bindPrompts(PlayerScriptApi.create(session, this::dispose));
        api.method("getQuestId", args -> quest.id);
        api.method("getNpc", args -> npc);
        api.method("getQuestName", args -> quest.name());
        api.method("getQuestSummary", this::getQuestSummary);
        api.method("getQuestDialogue", this::getQuestDialogue);
        api.method("getQuestStatus", this::getQuestStatus);
        api.method("startQuest", args -> commit(false, args));
        api.method("completeQuest", args -> commit(true, args));
        api.method("forceStartQuest", args -> commit(false, args));
        api.method("forceCompleteQuest", args -> commit(true, args));
        api.method("getQuestProgress", args -> ClassicQuests.scriptProgress(session.currentCharacter().id, questId(args, 0)));
        api.method("setQuestProgress", args -> ClassicQuests.setScriptProgress(session.currentCharacter().id, questId(args, 1), AbstractScriptManager.text(args, 0)));
        api.method("tutorialAppleEaten", this::tutorialAppleEaten);
        return api;
    }

    private String getQuestSummary(Object[] args) {
        int state = (int) AbstractScriptManager.number(args, 0, 0, 2);
        return quest.summary(state);
    }

    private String getQuestDialogue(Object[] args) {
        String branch = args.length == 0 ? "" : AbstractScriptManager.text(args, 0);
        return quest.dialogue(complete, branch);
    }

    /** The optional quest ID argument; without it this conversation's quest. */
    private long questId(Object[] args, int index) {
        return args.length <= index ? quest.id : AbstractScriptManager.number(args, index, 1, 0xffffffffL);
    }

    private int getQuestStatus(Object[] args) throws Exception {
        return ClassicQuests.status(session.currentCharacter().id, questId(args, 0));
    }

    private boolean tutorialAppleEaten(Object[] args) throws Exception {
        return ClassicRoger.state(session.currentCharacter().id) == ClassicRoger.State.ATE_APPLE;
    }

    public void open() throws Exception {
        if (script != null) {
            script.action(1, 0, 0);
            return;
        }
        java.util.List<String> demand = complete ? quest.openDemand(session.getPlayer()) : null;
        if (demand != null) {
            outcome(demand);
            return;
        }
        // The stage's Say lines, one page each, else its summary; the start offers the choice on its last line.
        lines = quest.dialogueLines(complete, "");
        if (lines.isEmpty()) {
            String text = quest.summary(complete ? 2 : 0);
            lines = java.util.Collections.singletonList(text.isEmpty() ? quest.name() : text);
        }
        choice = !complete || quest.hasDialogueBranch(true, "yes") || quest.hasDialogueBranch(true, "no");
        page = 0;
        show();
    }

    /** Shows the current page: Next/Prev through the lines, the last one with the choice where there is one. */
    private void show() throws Exception {
        boolean last = page == lines.size() - 1;
        if (last && choice) {
            acceptDecline(lines.get(page), complete ? NpcPackets.QUEST_COMPLETE : NpcPackets.QUEST_START);
        } else {
            say(lines.get(page), page > 0, true);
        }
    }

    /** Pages of a no or stop branch; the conversation ends with them. */
    private void outcome(java.util.List<String> branch) throws Exception {
        lines = branch;
        page = 0;
        after = true;
        say(lines.get(0), false, lines.size() > 1);
    }

    /** Without a quest ID this conversation's own stage; with one, as in MoopleDEV, any quest of this NPC's script. */
    private boolean commit(boolean requestedComplete, Object[] args) throws Exception {
        if (args.length == 0) {
            return commit(requestedComplete);
        }
        long id = AbstractScriptManager.number(args, 0, 1, 0xffffffffL);
        return MapleQuest.commit(session.getPlayer(), id, npc, requestedComplete);
    }

    private boolean commit(boolean requestedComplete) throws Exception {
        if (requestedComplete != complete || committed) {
            return false;
        }
        committed = MapleQuest.commit(session.getPlayer(), quest.id, npc, complete);
        return committed;
    }

    private void decide(boolean accepted) throws Exception {
        java.util.List<String> refusal = accepted ? java.util.Collections.<String>emptyList() : quest.dialogueLines(complete, "no");
        if (!refusal.isEmpty()) {
            outcome(refusal);
            return;
        }
        if (accepted) {
            MapleQuest.confirm(session.getPlayer(), quest.id, npc, complete, true, -1);
        }
        dispose();
    }

    @Override
    protected void action(int mode, int type, Number selection) throws Exception {
        if (script != null) {
            script.action(mode, type, selection);
            return;
        }
        if (mode < 0) {
            dispose();
            return;
        }
        if (after) {
            if (mode == 1 && page < lines.size() - 1) {
                page++;
                say(lines.get(page), true, page < lines.size() - 1);
            } else if (mode == 0 && page > 0) {
                page--;
                say(lines.get(page), page > 0, true);
            } else {
                dispose();
            }
            return;
        }
        boolean last = page == lines.size() - 1;
        if (last && choice) {
            // The client's Accept/Decline on the quest's last line (mode 1 = accept, 0 = decline).
            decide(mode == 1);
        } else if (mode == 0 && page > 0) {
            page--;
            show();
        } else if (mode == 1 && !last) {
            page++;
            show();
        } else if (mode == 1) {
            // Completion without its own choice: finishing the last line completes the quest.
            decide(true);
        } else {
            dispose();
        }
    }
}
