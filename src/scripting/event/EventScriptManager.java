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
package scripting.event;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import net.server.channel.ClassicGameSession;
import net.server.world.MapleParty;
import server.maps.MapleMap;
import scripting.AbstractScriptManager;

/**
 * Channel adapter for JS events and party quests; callbacks share one worker.
 */
public final class EventScriptManager {

    private static final Map<Long, EventInstanceManager> ACTIVE = new ConcurrentHashMap<>();
    private static final Map<String, EventInstanceManager> CHANNEL_EVENTS = new ConcurrentHashMap<>();
    private static final ScheduledThreadPoolExecutor WORKER = worker();

    private EventScriptManager() {
    }

    private static ScheduledThreadPoolExecutor worker() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, task -> {
            Thread thread = new Thread(task, "classic-party-events");
            thread.setDaemon(true);
            return thread;
        });
        executor.setRemoveOnCancelPolicy(true);
        return executor;
    }

    public static boolean start(ClassicGameSession leader, String name) {
        return start(leader, AbstractScriptManager.Kind.EVENT, name);
    }

    public static boolean startPartyQuest(ClassicGameSession leader, String name) {
        return start(leader, AbstractScriptManager.Kind.EVENT, name);
    }

    public static boolean isEventActive(int channel, String name) {
        return CHANNEL_EVENTS.containsKey(channel + ":" + name);
    }

    public static EventInstanceManager getActiveInstance(ClassicGameSession session) {
        EventInstanceManager inst = ACTIVE.get(id(session));
        return inst != null && !inst.isClosed() ? inst : null;
    }

    private static boolean start(ClassicGameSession leader, AbstractScriptManager.Kind kind, String name) {
        String slotKey = leader.currentChannel() + ":" + name;
        if (!AbstractScriptManager.exists(kind, name) || ACTIVE.containsKey(id(leader))
                || CHANNEL_EVENTS.containsKey(slotKey) || MapleParty.eventParty(leader).isEmpty()) {
            return false;
        }
        WORKER.execute(() -> open(leader, kind, name));
        return true;
    }

    private static void open(ClassicGameSession leader, AbstractScriptManager.Kind kind, String name) {
        int channel = leader.currentChannel();
        String slotKey = channel + ":" + name;
        List<ClassicGameSession> party = MapleParty.eventParty(leader);
        if (party.isEmpty() || CHANNEL_EVENTS.containsKey(slotKey)
                || party.stream().anyMatch(member -> ACTIVE.containsKey(id(member)))) {
            return;
        }
        List<EventInstanceManager.Member> members = new ArrayList<>();
        for (ClassicGameSession session : party) {
            members.add(new EventInstanceManager.Member() {

                public long id() {
                    return EventScriptManager.id(session);
                }

                public String name() {
                    return session.currentCharacter().name;
                }

                public boolean available() {
                    return session.inField();
                }

                public void warp(long map, int portal) throws Exception {
                    session.warpInEvent(map, portal);
                }

                public void gainExp(long exp) throws Exception {
                    session.getPlayer().gainExp(exp);
                }

                public boolean gainItem(int itemId, int quantity) throws Exception {
                    return server.MapleInventoryManipulator.addById(session.getPlayer().getClient(), itemId, (short) quantity);
                }

                public void removeAll(int itemId) throws Exception {
                    server.MapleInventoryManipulator.removeAll(session.getPlayer().getClient(), itemId);
                }

                public void sendMessage(int type, String message) throws Exception {
                    session.sendSocial(tools.packets.StatPackets.chatMessage(type, message), "event_notice");
                }

                @Override
                public void updateQuestInfo(long questId, String data) throws Exception {
                    session.getPlayer().announce(server.quest.ClassicQuests.questInfoPacket(questId, data), "local_quest_info");
                }
            });
        }
        EventInstanceManager instance = new EventInstanceManager(kind, name, members, channel, WORKER, closed -> {
            CHANNEL_EVENTS.remove(slotKey, closed);
            party.forEach(member -> ACTIVE.remove(id(member), closed));
            party.forEach(EventScriptManager::refreshVisibility);
        });
        CHANNEL_EVENTS.put(slotKey, instance);
        for (ClassicGameSession member : party) {
            ACTIVE.put(id(member), instance);
        }
        party.forEach(EventScriptManager::refreshVisibility);
        instance.open();
    }

    public static boolean action(ClassicGameSession session, String action) {
        EventInstanceManager instance = ACTIVE.get(id(session));
        if (instance == null) {
            return false;
        }
        WORKER.execute(() -> instance.action(id(session), action));
        return true;
    }

    public static void changedMap(ClassicGameSession session) {
        EventInstanceManager instance = ACTIVE.get(id(session));
        if (instance == null) {
            return;
        }
        long map = session.currentCharacter().map;
        WORKER.execute(() -> instance.changedMap(id(session), map));
    }

    public static void left(ClassicGameSession session) {
        leave(session, "left");
    }

    public static void disconnected(ClassicGameSession session) {
        leave(session, "disconnected");
    }

    private static void leave(ClassicGameSession session, String reason) {
        EventInstanceManager instance = ACTIVE.get(id(session));
        if (instance == null) {
            return;
        }
        WORKER.execute(() -> {
            if (ACTIVE.remove(id(session), instance)) refreshVisibility(session);
            instance.left(id(session), reason);
        });
    }

    public static boolean sameInstance(ClassicGameSession first, ClassicGameSession second) {
        return ACTIVE.get(id(first)) == ACTIVE.get(id(second));
    }

    /** Characters in different event instances do not see each other. */
    private static void refreshVisibility(ClassicGameSession session) {
        MapleMap map = session.getPlayer().getMap();
        if (map != null) {
            map.refreshVisibility(session.getPlayer());
        }
    }

    private static long id(ClassicGameSession session) {
        return session.currentCharacter().id;
    }
}
