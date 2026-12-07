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

import java.awt.Point;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import jdk.nashorn.api.scripting.AbstractJSObject;
import jdk.nashorn.api.scripting.JSObject;
import scripting.AbstractScriptManager;
import server.life.MapleMonster;
import server.life.MonsterListener;

/**
 * One JS event/PQ instance. Its owner serializes all calls on the supplied worker.
 */
public final class EventInstanceManager {

    public interface Member {

        long id();

        String name();

        boolean available();

        void warp(long map, int portal) throws Exception;

        void gainExp(long exp) throws Exception;

        boolean gainItem(int itemId, int quantity) throws Exception;

        void removeAll(int itemId) throws Exception;

        void sendMessage(int type, String message) throws Exception;

        default void updateQuestInfo(long questId, String data) throws Exception { }
    }

    private static final Logger LOG = Logger.getLogger(EventInstanceManager.class.getName());
    private static final long MAX_DELAY = TimeUnit.HOURS.toMillis(1);
    private final String name;
    private final AbstractScriptManager.Kind kind;
    private final int channel;
    private final ScheduledExecutorService worker;
    private final Consumer<EventInstanceManager> cleanup;
    private final Map<Long, Member> members = new LinkedHashMap<>();
    private final Map<String, String> properties = new ConcurrentHashMap<>();
    private final Map<String, ScheduledFuture<?>> schedules = new LinkedHashMap<>();
    private final Map<Long, TrackedMonster> registeredMonsters = new ConcurrentHashMap<>();
    private final Map<Long, MapleMonster> knownMonsters = new ConcurrentHashMap<>();
    private AbstractScriptManager.Api sharedApi;
    private AbstractScriptManager script;
    private ScheduledFuture<?> timeout;
    private boolean closed, opened;

    private static final class TrackedMonster {
        final MapleMonster monster;
        final MonsterListener listener;

        TrackedMonster(MapleMonster monster, MonsterListener listener) {
            this.monster = monster;
            this.listener = listener;
        }
    }

    public EventInstanceManager(AbstractScriptManager.Kind kind, String name, List<? extends Member> party, int channel, ScheduledExecutorService worker, Consumer<EventInstanceManager> cleanup) {
        if (kind != AbstractScriptManager.Kind.EVENT) {
            throw new IllegalArgumentException("Expected event script");
        }
        this.kind = kind;
        this.name = name;
        this.channel = channel;
        this.worker = worker;
        this.cleanup = cleanup;
        for (Member member : party) {
            if (members.put(member.id(), member) != null) {
                throw new IllegalArgumentException("Duplicate event member");
            }
        }
    }

    public synchronized AbstractScriptManager.Api getEventApi() {
        if (sharedApi == null) {
            sharedApi = api();
        }
        return sharedApi;
    }

    public String getProperty(String key) {
        return properties.getOrDefault(key, "");
    }

    public void setProperty(String key, String value) {
        if (!properties.containsKey(key) && properties.size() >= 128) {
            throw new IllegalArgumentException("Too many event properties");
        }
        properties.put(key, value == null ? "" : value);
    }

    public boolean open() {
        if (opened || closed) {
            throw new IllegalStateException("Event instance has already been opened or closed");
        }
        opened = true;
        try {
            AbstractScriptManager.Api api = api();
            Map<String, AbstractScriptManager.Api> bindings = new LinkedHashMap<>();
            bindings.put("em", api);
            bindings.put("eim", api);
            script = AbstractScriptManager.open(kind, name, bindings);
            if (script == null) {
                throw new IllegalArgumentException("Unknown event script: " + name);
            }
            if (members.isEmpty() || members.values().stream().anyMatch(member -> !member.available())) {
                close("unavailable-party");
                return false;
            }
            setTimeout(TimeUnit.MINUTES.toMillis(15));
            if (!Boolean.TRUE.equals(script.call("setup"))) {
                close("setup-rejected");
                return false;
            }
            for (Member member : snapshot()) {
                callback("playerEntry", member.name());
            }
            return !closed;
        } catch (Exception failure) {
            fail(failure);
            return false;
        }
    }

    public boolean contains(long id) {
        return !closed && members.containsKey(id);
    }

    public boolean isClosed() {
        return closed;
    }

    public void action(long id, String action) {
        Member member = members.get(id);
        if (member != null && member.available()) {
            callback("playerAction", member.name(), action);
        }
    }

    public void changedMap(long id, long map) {
        Member member = members.get(id);
        if (member != null) {
            callback("changedMap", member.name(), map);
        }
    }

    public void left(long id, String reason) {
        Member member = members.remove(id);
        if (member == null || closed) {
            return;
        }
        if ("disconnected".equals(reason)) {
            callback("playerDisconnected", member.name());
        }
        callback("playerLeft", member.name(), reason);
        if (members.isEmpty()) {
            close("empty-party");
        }
    }

    public void close(String reason) {
        if (closed) {
            return;
        }
        closed = true;
        if (timeout != null) {
            timeout.cancel(false);
        }
        for (ScheduledFuture<?> scheduled : schedules.values()) {
            scheduled.cancel(false);
        }
        schedules.clear();
        for (TrackedMonster entry : registeredMonsters.values()) {
            entry.monster.removeListener(entry.listener);
        }
        registeredMonsters.clear();
        knownMonsters.clear();
        try {
            if (script != null && script.has("finished")) {
                script.call("finished", reason);
            }
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Event cleanup hook failed: " + name, failure);
        } finally {
            try {
                cleanup.accept(this);
            } finally {
                members.clear();
                properties.clear();
            }
        }
    }

    private AbstractScriptManager.Api api() {
        AbstractScriptManager.Api api = new AbstractScriptManager.Api();
        api.method("getName", args -> name);
        api.method("getPlayerCount", args -> members.size());
        api.method("getPlayerName", args -> snapshot().get((int) AbstractScriptManager.number(args, 0, 0, members.size() - 1))
                                                      .name());
        api.method("hasPlayer", args -> find(AbstractScriptManager.text(args, 0)) != null);
        api.method("getProperty", args -> properties.getOrDefault(key(args, 0), ""));
        api.method("setProperty", args -> {
            String key = key(args, 0);
            if (!properties.containsKey(key) && properties.size() >= 128) {
                throw new IllegalArgumentException("Too many event properties");
            }
            properties.put(key, AbstractScriptManager.text(args, 1));
            return null;
        });
        api.method("warpParty", args -> {
            long map = AbstractScriptManager.number(args, 0, 0, 999999999);
            int portal = portal(args, 1);
            for (Member member : snapshot()) {
                if (member.available()) {
                    member.warp(map, portal);
                }
            }
            return null;
        });
        api.method("warpPlayer", args -> {
            Member member = find(AbstractScriptManager.text(args, 0));
            if (member == null || !member.available()) {
                return false;
            }
            member.warp(AbstractScriptManager.number(args, 1, 0, 999999999), portal(args, 2));
            return true;
        });
        api.method("setTimeout", args -> {
            setTimeout(delay(args, 0));
            return null;
        });
        api.method("startEventTimer", args -> {
            setTimeout(delay(args, 0));
            return null;
        });
        api.method("stopEventTimer", args -> {
            if (timeout != null) {
                timeout.cancel(false);
            }
            return null;
        });
        api.method("schedule", args -> {
            schedule(key(args, 0), delay(args, 1));
            return null;
        });
        api.method("cancelSchedule", args -> {
            ScheduledFuture<?> scheduled = schedules.remove(key(args, 0));
            return scheduled != null && scheduled.cancel(false);
        });
        api.method("isDisposed", args -> closed);
        api.method("givePartyExp", args -> {
            long amount = AbstractScriptManager.number(args, 0, 0, Integer.MAX_VALUE);
            for (Member member : snapshot()) {
                if (member.available()) member.gainExp(amount);
            }
            return null;
        });
        api.method("givePartyItems", args -> {
            int itemId = (int) AbstractScriptManager.number(args, 0, 1, Integer.MAX_VALUE);
            int qty = args.length > 1 ? (int) AbstractScriptManager.number(args, 1, -Short.MAX_VALUE, Short.MAX_VALUE) : 1;
            for (Member member : snapshot()) {
                if (member.available()) member.gainItem(itemId, qty);
            }
            return null;
        });
        api.method("recordPartyDailyClear", args -> {
            long recordId = AbstractScriptManager.number(args, 0, 1, 0xffffffffL);
            long nowMs = System.currentTimeMillis();
            for (Member member : snapshot()) {
                if (member.available()) {
                    int next = server.quest.ClassicQuests.incrementDailyCount(member.id(), recordId, nowMs);
                    member.updateQuestInfo(recordId, server.quest.ClassicQuests.customData(nowMs, next));
                }
            }
            return null;
        });
        api.method("removeAllPartyItems", args -> {
            int itemId = (int) AbstractScriptManager.number(args, 0, 1, Integer.MAX_VALUE);
            for (Member member : snapshot()) {
                if (member.available()) member.removeAll(itemId);
            }
            return null;
        });
        api.method("broadcastMessage", args -> {
            int type = args.length > 1 ? (int) AbstractScriptManager.number(args, 0, 1, 40) : tools.packets.StatPackets.CHAT_SYSTEM;
            String text = AbstractScriptManager.text(args, args.length > 1 ? 1 : 0);
            for (Member member : snapshot()) {
                if (member.available()) member.sendMessage(type, text);
            }
            return null;
        });
        api.method("countPlayersInArea", args -> {
            server.maps.MapleMap m = mapAt(AbstractScriptManager.number(args, 0, 0, 999999999));
            if (m == null) return 0;
            return m.countPlayersInArea(
                    (int) AbstractScriptManager.number(args, 1, -32768, 32767),
                    (int) AbstractScriptManager.number(args, 2, -32768, 32767),
                    (int) AbstractScriptManager.number(args, 3, -32768, 32767),
                    (int) AbstractScriptManager.number(args, 4, -32768, 32767));
        });
        api.method("spawnMonster", args -> {
            server.maps.MapleMap m = mapAt(AbstractScriptManager.number(args, 0, 0, 999999999));
            if (m == null) return null;
            long oid = m.spawnTempMonster(
                    (int) AbstractScriptManager.number(args, 1, 1, Integer.MAX_VALUE),
                    (int) AbstractScriptManager.number(args, 2, -32768, 32767),
                    (int) AbstractScriptManager.number(args, 3, -32768, 32767));
            MapleMonster mob = oid <= 0 ? null : m.getMonsterObject(oid);
            if (mob == null) return null;
            knownMonsters.put(mob.getMapObjectId(), mob);
            return mobApi(mob);
        });
        api.method("findMonster", args -> {
            server.maps.MapleMap m = mapAt(AbstractScriptManager.number(args, 0, 0, 999999999));
            if (m == null) return null;
            MapleMonster mob = m.findMonsterById((int) AbstractScriptManager.number(args, 1, 1, Integer.MAX_VALUE));
            if (mob == null) return null;
            knownMonsters.put(mob.getMapObjectId(), mob);
            return mobApi(mob);
        });
        api.method("registerMonster", args -> {
            MapleMonster mob = args.length > 0 ? resolveMonster(args[0]) : null;
            if (mob != null) registerMonster(mob);
            return null;
        });
        api.method("getMonsterPosition", args -> {
            MapleMonster mob = args.length > 0 ? resolveMonster(args[0]) : null;
            Point pos = getMonsterPosition(mob);
            return pos == null ? null : positionApi(pos);
        });
        api.method("isMonsterAlive", args -> {
            MapleMonster mob = args.length > 0 ? resolveMonster(args[0]) : null;
            return isMonsterAlive(mob);
        });
        api.method("clearDrops", args -> {
            server.maps.MapleMap m = mapAt(AbstractScriptManager.number(args, 0, 0, 999999999));
            if (m != null) m.clearDrops();
            return null;
        });
        api.method("dropItem", args -> {
            server.maps.MapleMap m = mapAt(AbstractScriptManager.number(args, 0, 0, 999999999));
            if (m != null) {
                m.spawnReactorDrop(0,
                        (int) AbstractScriptManager.number(args, 1, 1, Integer.MAX_VALUE),
                        (int) AbstractScriptManager.number(args, 2, 1, Short.MAX_VALUE),
                        new java.awt.Point(
                                (int) AbstractScriptManager.number(args, 3, -32768, 32767),
                                (int) AbstractScriptManager.number(args, 4, -32768, 32767)));
            }
            return null;
        });
        api.method("getReactorState", args -> {
            server.maps.MapleMap m = mapAt(AbstractScriptManager.number(args, 0, 0, 999999999));
            return m == null ? -1 : m.getReactorState((int) AbstractScriptManager.number(args, 1, 1, Integer.MAX_VALUE));
        });
        api.method("setReactorState", args -> {
            server.maps.MapleMap m = mapAt(AbstractScriptManager.number(args, 0, 0, 999999999));
            return m == null ? 0 : m.setReactorState(
                    (int) AbstractScriptManager.number(args, 1, 1, Integer.MAX_VALUE),
                    (byte) AbstractScriptManager.number(args, 2, 0, 127));
        });
        api.method("resetReactors", args -> {
            server.maps.MapleMap m = mapAt(AbstractScriptManager.number(args, 0, 0, 999999999));
            if (m != null) m.resetReactors();
            return null;
        });
        api.method("dispose", args -> {
            close(args.length == 0 ? "disposed" : AbstractScriptManager.text(args, 0));
            return null;
        });
        return api;
    }

    /** Registers a monster with this event so its death invokes {@code monsterKilled(eim, mob)}. */
    public void registerMonster(MapleMonster monster) {
        if (monster == null || closed) {
            return;
        }
        knownMonsters.put(monster.getMapObjectId(), monster);
        MonsterListener listener = new MonsterListener() {
            @Override
            public void monsterKilled(MapleMonster killed, long killerId) {
                worker.execute(() -> handleMonsterKilled(killed));
            }
        };
        if (registeredMonsters.putIfAbsent(monster.getMapObjectId(), new TrackedMonster(monster, listener)) == null) {
            monster.addListener(listener);
        }
    }

    /** Current position of a monster, or null if unavailable. */
    public Point getMonsterPosition(MapleMonster monster) {
        return monster == null ? null : monster.getPosition();
    }

    /** Whether the monster exists and still has positive HP. */
    public boolean isMonsterAlive(MapleMonster monster) {
        return monster != null && monster.getHp() > 0;
    }

    private void handleMonsterKilled(MapleMonster killed) {
        TrackedMonster tracked = registeredMonsters.remove(killed.getMapObjectId());
        if (tracked != null) {
            killed.removeListener(tracked.listener);
        }
        if (!closed && script != null && script.has("monsterKilled")) {
            callback("monsterKilled", getEventApi(), mobApi(killed));
        }
    }

    private MapleMonster resolveMonster(Object arg) {
        if (arg instanceof MapleMonster) {
            return (MapleMonster) arg;
        }
        long oid = 0;
        if (arg instanceof Number) {
            oid = ((Number) arg).longValue();
        } else if (arg instanceof JSObject) {
            Object member = ((JSObject) arg).getMember("getObjectId");
            if (member instanceof JSObject && ((JSObject) member).isFunction()) {
                Object value = ((JSObject) member).call(arg);
                if (value instanceof Number) oid = ((Number) value).longValue();
            } else if (member instanceof Number) {
                oid = ((Number) member).longValue();
            }
        }
        if (oid <= 0) {
            return null;
        }
        MapleMonster mob = knownMonsters.get(oid);
        if (mob != null) {
            return mob;
        }
        TrackedMonster tracked = registeredMonsters.get(oid);
        return tracked == null ? null : tracked.monster;
    }

    private AbstractScriptManager.Api mobApi(MapleMonster monster) {
        return new AbstractScriptManager.Api()
                .method("getObjectId", a -> (double) monster.getMapObjectId())
                .method("getId", a -> monster.getId())
                .method("getHp", a -> (double) monster.getHp())
                .method("getMaxHp", a -> (double) monster.getMaxHp())
                .method("getX", a -> monster.getPosition().x)
                .method("getY", a -> monster.getPosition().y)
                .method("getPosition", a -> positionApi(monster.getPosition()));
    }

    private static AbstractJSObject positionApi(Point pos) {
        AbstractScriptManager.Api methods = new AbstractScriptManager.Api()
                .method("getX", a -> pos.x)
                .method("getY", a -> pos.y);
        return new AbstractJSObject() {
            @Override
            public boolean hasMember(String name) {
                return "x".equals(name) || "y".equals(name) || methods.hasMember(name);
            }

            @Override
            public Object getMember(String name) {
                if ("x".equals(name)) return pos.x;
                if ("y".equals(name)) return pos.y;
                return methods.getMember(name);
            }
        };
    }

    private server.maps.MapleMap mapAt(long mapId) throws Exception {
        net.server.channel.Channel ch = net.server.channel.Channel.getInstance(channel);
        return ch == null ? null : ch.getMapFactory().getMap(mapId);
    }

    private void setTimeout(long millis) {
        requireOpen();
        if (timeout != null) {
            timeout.cancel(false);
        }
        timeout = worker.schedule(() -> {
            callback("scheduledTimeout");
            close("timeout");
        }, millis, TimeUnit.MILLISECONDS);
    }

    private void schedule(String hook, long millis) {
        requireOpen();
        if (!script.has(hook)) {
            throw new IllegalArgumentException("Missing scheduled callback: " + hook);
        }
        if (!schedules.containsKey(hook) && schedules.size() >= 32) {
            throw new IllegalArgumentException("Too many event schedules");
        }
        ScheduledFuture<?> previous = schedules.remove(hook);
        if (previous != null) {
            previous.cancel(false);
        }
        schedules.put(hook, worker.schedule(() -> {
            schedules.remove(hook);
            callback(hook);
        }, millis, TimeUnit.MILLISECONDS));
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("Event is closed");
        }
    }

    private static long delay(Object[] args, int index) {
        return AbstractScriptManager.number(args, index, 1, MAX_DELAY);
    }

    private static int portal(Object[] args, int index) {
        return args.length <= index ? 0 : (int) AbstractScriptManager.number(args, index, 0, 255);
    }

    private static String key(Object[] args, int index) {
        String key = AbstractScriptManager.text(args, index);
        if (!key.matches("[A-Za-z_][A-Za-z0-9_-]{0,63}")) {
            throw new IllegalArgumentException("Invalid event key");
        }
        return key;
    }

    private List<Member> snapshot() {
        return new ArrayList<>(members.values());
    }

    private Member find(String name) {
        for (Member member : members.values()) {
            if (member.name().equals(name)) {
                return member;
            }
        }
        return null;
    }

    private void callback(String hook, Object... args) {
        if (closed || script == null || !script.has(hook)) {
            return;
        }
        try {
            script.call(hook, args);
        } catch (Exception failure) {
            fail(failure);
        }
    }

    private void fail(Exception failure) {
        LOG.log(Level.WARNING, "Party event failed: " + name, failure);
        close("script-error");
    }
}
