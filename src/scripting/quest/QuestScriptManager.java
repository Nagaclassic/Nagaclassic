/**
 * Original MoopleDEV authors:
 *
 * @author RMZero213
 */
/*
	This file is part of the OdinMS Maple Story Server
    Copyright (C) 2008 Patrick Huy <patrick.huy@frz.cc>
		       Matthias Butz <matze@odinms.de>
		       Jan Christian Meyer <vimes@odinms.de>

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as
    published by the Free Software Foundation version 3 as published by
    the Free Software Foundation. You may not use, modify or distribute
    this program under any other version of the GNU Affero General Public
    License.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
// Credits: NagasakiGG
package scripting.quest;

import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.script.ScriptException;
import client.MapleClient;
import net.server.channel.ClassicGameSession;
import scripting.npc.NPCScriptManager;
import scripting.AbstractScriptManager;
import server.quest.MapleQuest;

/**
 * Quest conversations, as MoopleDEV's QuestScriptManager, for the stages the client leaves to the server (Check/0/startscript,
 * Check/1/endscript): start/end open the quest's script (scripts/quest/&lt;id&gt;.js) or, when it has no function for the stage, the
 * quest's WZ dialogue. An instance is one opened script.
 */
public final class QuestScriptManager {

    private static final Logger LOG = Logger.getLogger(QuestScriptManager.class.getName());

    private final AbstractScriptManager script;
    private final String phase;

    private QuestScriptManager(AbstractScriptManager script, String phase) {
        this.script = script;
        this.phase = phase;
    }

    /** MoopleDEV start(c, questid, npc): false, with nothing shown, when the character cannot start the quest at this NPC. */
    public static boolean start(MapleClient c, long questId, int npc) throws Exception {
        return open(c, questId, npc, false);
    }

    /** MoopleDEV end(c, questid, npc): also for a quest in progress whose demands are not met yet; the dialogue says so. */
    public static boolean end(MapleClient c, long questId, int npc) throws Exception {
        return open(c, questId, npc, true);
    }

    private static boolean open(MapleClient c, long questId, int npc, boolean complete) throws Exception {
        ClassicGameSession session = c.getGameSession();
        MapleQuest quest = MapleQuest.getInstance(questId);
        if (quest == null || !session.inField() || !MapleQuest.isNpcNearby(c.getPlayer(), questId, npc, complete)) {
            return false;
        }
        if (complete ? !quest.canEnd(c.getPlayer(), npc) : !quest.canStart(c.getPlayer(), npc)) {
            return false;
        }
        try {
            QuestConversation dialogue = new QuestConversation(session, npc, quest, complete);
            if (!dialogue.hasScript() && !hasWindow(session, quest, npc)) {
                return false;
            }
            NPCScriptManager.begin(c, dialogue, () -> {
                dialogue.open();
                return dialogue.pending();
            });
        } catch (Exception failure) {
            // An installed but broken/rejecting JS script never falls through to WZ.
            LOG.log(Level.WARNING, "Quest conversation failed: " + questId, failure);
            NPCScriptManager.speak(c, npc, "This quest conversation is temporarily unavailable.");
        }
        return true;
    }

    /** The client starts autoStart quests by itself; without a script they show nothing unless the NPC stands here (7707 never). */
    private static boolean hasWindow(ClassicGameSession session, MapleQuest quest, int npc) throws IOException {
        return !"1".equals(quest.text("QuestInfo/disableAtNPC")) && (!quest.isAutoStart() || session.npcOnMap(npc));
    }

    /** The script of a quest stage, or null when the file or its start/end function is absent. */
    public static QuestScriptManager open(long quest, boolean complete, AbstractScriptManager.Api api) throws IOException, ScriptException {
        AbstractScriptManager script = AbstractScriptManager.open(AbstractScriptManager.Kind.QUEST, Long.toString(quest), "qm", api);
        String phase = complete ? "end" : "start";
        return script == null || !script.has(phase) ? null : new QuestScriptManager(script, phase);
    }

    public void action(int mode, int type, Number selection) throws ScriptException, NoSuchMethodException {
        script.call(phase, mode, type, selection);
    }
}
