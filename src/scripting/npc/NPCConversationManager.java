/**
 * Original MoopleDEV authors:
 *
 * @author Matze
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
package scripting.npc;

import net.server.channel.ClassicGameSession;
import net.server.channel.MapleAdminActions;
import scripting.AbstractScriptDialogue;
import scripting.AbstractScriptManager;
import scripting.PlayerScriptApi;
import scripting.quest.QuestConversationData;

/**
 * One NPC conversation, as MoopleDEV's NPCConversationManager: the script's "cm" binding (prompts, player
 * API, quest helpers, GM tools for the Maple Administrator) and its start/action callbacks.
 */
public final class NPCConversationManager extends AbstractScriptDialogue {

    private final AbstractScriptManager script;

    public NPCConversationManager(ClassicGameSession session, int npc, boolean remoteAdmin) throws Exception {
        this(session, npc, AbstractScriptManager.Kind.NPC, Integer.toString(npc), remoteAdmin);
    }

    public NPCConversationManager(ClassicGameSession session, int npc, AbstractScriptManager.Kind kind, String scriptName, boolean remoteAdmin) throws Exception {
        super(session, npc);
        AbstractScriptManager.Api api = bindPrompts(PlayerScriptApi.create(session, this::dispose));
        api.method("getNpc", args -> npc);
        api.method("getNpcName", args -> server.life.MapleLifeFactory.getNPCName(npc));
        api.method("openShop", args -> {
            int shopId = args.length == 0 ? npc : (int) AbstractScriptManager.number(args, 0, 1, Integer.MAX_VALUE);
            return session.getPlayer().openShop(shopId);
        });
        if (kind == AbstractScriptManager.Kind.NPC && npc == MapleAdminActions.NPC) {
            MapleAdminActions.bind(api, session, remoteAdmin);
        }
        if (kind == AbstractScriptManager.Kind.NPC) {
            QuestConversationData.bind(api, npc, session);
        }
        script = AbstractScriptManager.open(kind, scriptName, "cm", api);
    }

    public boolean exists() {
        return script != null;
    }

    public boolean open(String entry) throws Exception {
        script.call(entry);
        return pending();
    }

    @Override
    protected void action(int mode, int type, Number selection) throws Exception {
        if (script.has("action")) {
            script.call("action", mode, type, selection);
        }
    }
}
