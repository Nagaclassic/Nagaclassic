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
package server.maps;

import client.MapleCharacter;
import client.inventory.ItemStore;
import constants.ServerConstants;
import java.awt.Point;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;
import server.life.MapleLifeFactory;
import server.life.MapleMonster;
import server.life.MapleMonsterInformationProvider;
import server.life.MapleMonsterStats;
import server.life.MapleNPC;
import server.life.MonsterDropEntry;
import server.life.MonsterMovement;
import server.life.MonsterSnapshot;
import server.life.SpawnPoint;
import net.server.channel.ClassicPlayerMovement;
import scripting.event.EventScriptManager;
import tools.packets.DropPackets;
import tools.packets.FieldPackets;

/**
 * One map on one channel, as MoopleDEV's MapleMap: the characters on it and what each of them sees, its
 * monsters (spawn points, respawn, control, damage) and its drops. The map object is the lock for its
 * character set and every character's visibility of the others; monsters and drops use lifeLock.
 */
public class MapleMap {

    private final long mapid;
    private final int channel;
    private final ClassicMaps.MapData data;
    private final Set<MapleCharacter> characters = new HashSet<>();

    public MapleMap(long mapid, int channel, ClassicMaps.MapData data) {
        this.mapid = mapid;
        this.channel = channel;
        this.data = data;
    }

    public long getId() {
        return mapid;
    }

    public int getChannel() {
        return channel;
    }

    /** The Map.wz data (portals, NPCs, monster spawns). */
    public ClassicMaps.MapData getData() {
        return data;
    }

    public MaplePortal getPortal(int portalid) throws IOException {
        return new MaplePortal(data.portal(portalid));
    }

    public MaplePortal getPortal(String portalname) throws IOException {
        return new MaplePortal(data.named(portalname));
    }

    public synchronized Collection<MapleCharacter> getCharacters() {
        return new ArrayList<>(characters);
    }

    /**
     * Places the character at its spawn portal and shows it to everyone in the same event instance
     * (and them to it). An IOException while showing the others leaves the character off the map.
     */
    public void addPlayer(MapleCharacter chr) throws IOException {
        MaplePortal portal = getPortal(chr.getInitialSpawnpoint());
        synchronized (this) {
            chr.setPosition(portal.getPosition());
            chr.setFoothold(0);
            chr.setStance(FieldPackets.STANDING);
            try {
                for (MapleCharacter peer : characters) {
                    if (sameInstance(chr, peer)) show(chr, peer);
                }
            } catch (IOException failure) {
                chr.getVisiblePlayers().clear();
                throw failure;
            }
            chr.setMap(this);
            characters.add(chr);
            for (MapleCharacter peer : characters) {
                if (peer != chr) reconcile(peer, chr);
            }
        }
    }

    /** Removes the character; the others stop seeing it. */
    public void removePlayer(MapleCharacter chr) {
        synchronized (this) {
            chr.setMap(null);
            characters.remove(chr);
            for (MapleCharacter peer : characters) hide(peer, chr);
            chr.getVisiblePlayers().clear();
        }
    }

    /** Re-evaluates who sees whom after the character's event instance changed. */
    public void refreshVisibility(MapleCharacter chr) {
        synchronized (this) {
            if (chr.getMap() != this) return;
            for (MapleCharacter peer : characters) {
                if (peer == chr) continue;
                reconcile(chr, peer);
                reconcile(peer, chr);
            }
        }
    }

    /** Applies a MOVE_PLAYER request and relays it to everyone who sees the character. */
    public boolean movePlayer(MapleCharacter chr, byte[] packet) throws IOException {
        ClassicPlayerMovement.Movement movement = ClassicPlayerMovement.parse(packet);
        byte[] update = FieldPackets.playerMovement(chr.getId(), movement);
        synchronized (this) {
            if (chr.getMap() != this) return false;
            if (movement.hasPosition) {
                chr.setPosition(new java.awt.Point(movement.x, movement.y));
            }
            if (movement.hasFoothold) chr.setFoothold(movement.foothold);
            if (movement.hasStance) chr.setStance(movement.stance);
            for (MapleCharacter peer : characters) {
                if (peer.getVisiblePlayers().contains(chr) && sameInstance(peer, chr)) deliver(peer, update, "local_player_move");
            }
            return true;
        }
    }

    /** MoopleDEV broadcastMessage: to everyone on the map except the source unless repeatToSource. */
    public void broadcastMessage(MapleCharacter source, byte[] packet, boolean repeatToSource) {
        List<MapleCharacter> receivers;
        synchronized (this) {
            receivers = new ArrayList<>(characters);
        }
        for (MapleCharacter chr : receivers) {
            if (repeatToSource || chr != source) deliver(chr, packet, "broadcast");
        }
    }

    public void broadcastMessage(byte[] packet) {
        broadcastMessage(null, packet, true);
    }

    private static boolean sameInstance(MapleCharacter a, MapleCharacter b) {
        return EventScriptManager.sameInstance(a.getClient().getGameSession(), b.getClient().getGameSession());
    }

    /** viewer shows or hides peer depending on the event instance. */
    private static void reconcile(MapleCharacter viewer, MapleCharacter peer) {
        if (!sameInstance(viewer, peer)) {
            hide(viewer, peer);
            return;
        }
        try {
            show(viewer, peer);
        } catch (IOException disconnected) {
            // The receiver may close while another session enters the field.
        }
    }

    private static void show(MapleCharacter viewer, MapleCharacter peer) throws IOException {
        if (!viewer.getVisiblePlayers().contains(peer)) {
            java.awt.Point position = peer.getPosition();
            viewer.announce(FieldPackets.enter(peer.getRecord(), position.x, position.y,
                    peer.getFoothold(), peer.getStance()), "local_player_enter");
            viewer.getVisiblePlayers().add(peer);
            // The enter packet carries no temporary stats (FieldPackets.NO_TEMPORARY_STATS): the peer's active
            // buffs follow as GIVE_FOREIGN_BUFF with their remaining time (MoopleDEV sends them inside spawnPlayer).
            for (byte[] buff : peer.getForeignBuffs()) viewer.announce(buff, "local_player_enter_buff");
        }
    }

    private static void hide(MapleCharacter viewer, MapleCharacter peer) {
        if (viewer.getVisiblePlayers().remove(peer)) {
            deliver(viewer, FieldPackets.leave(peer.getId()), "local_player_leave");
        }
    }

    private static void deliver(MapleCharacter receiver, byte[] packet, String reason) {
        try {
            receiver.announce(packet, reason);
        } catch (IOException disconnected) {
            // The receiver's connection owns its teardown.
        }
    }

    // ---- Monsters and drops (MoopleDEV MapleMap: spawn points, respawn, damage, drops, pickup) ----
    //
    // NagaClassic: the Classic client controls the monsters of its own view, so each session takes part
    // as a LifeListener and receives events in order on the delivery threads. Monster and drop state has
    // its own lock (lifeLock); it never calls a session or the network while holding it.

    private static final Logger LOG = Logger.getLogger(MapleMap.class.getName());
    private static final AtomicLong OBJECT_IDS = new AtomicLong(0x400000);
    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "monster-respawn"); thread.setDaemon(true); return thread;
    });
    private static final ExecutorService DELIVERY = Executors.newFixedThreadPool(2, r -> {
        Thread thread = new Thread(r, "monster-events"); thread.setDaemon(true); return thread;
    });
    private static final Random RANDOM = new java.security.SecureRandom();

    /** What a character's session sees of the map's monsters and drops. */
    public interface LifeListener {
        void spawn(MonsterSnapshot monster) throws Exception;
        void remove(MonsterSnapshot monster, long killer) throws Exception;
        void controller(MonsterSnapshot monster, boolean owns) throws Exception;
        default void damaged(MonsterSnapshot monster, long amount) throws Exception { }
        default void moved(MonsterSnapshot monster) throws Exception { }
        default void statusApplied(MonsterSnapshot monster, client.status.MonsterStatusEffect effect) throws Exception { }
        /** Damage the monster took without a hit; damaged was called before. */
        default void dotDamaged(MonsterSnapshot monster, long amount) throws Exception { }
        /** Mob-vs-mob friendly damage (0x03E8). */
        default void mobDamagedByMob(MonsterSnapshot monster, long amount) throws Exception { }
        default void statusCancelled(MonsterSnapshot monster, client.status.MonsterStatusEffect effect) throws Exception { }
        default void expReward(MapleMonster.ExpReward reward) throws Exception { }
        /** A drop appears: falling from its source (kill) or already lying there (field entry). */
        default void dropEnter(MapleMapItem item, boolean falling) throws Exception { }
        default void dropLeave(MapleMapItem item, int leaveType, long characterId) throws Exception { }
        default void reactorEnter(MapleReactor reactor) throws Exception { }
        default void reactorStateChanged(MapleReactor reactor, int frameDelay, int eventIdx) throws Exception { }
        default void reactorLeave(MapleReactor reactor) throws Exception { }
        default void chatMessage(int type, String message) throws Exception { }
    }

    /** Pickup outcome; only TAKEN removes the drop. */
    public enum Pickup { TAKEN, GONE, NOT_YOURS, REFUSED }

    /** Database work for a pickup (inventory insert), run while the drop is still reserved. */
    public interface Loot {
        /** Returns false when the character cannot take the item (full inventory, inactive quest). */
        boolean take(MapleMapItem item) throws Exception;
    }

    /** Only database work is permitted here: no listener, session or network calls. */
    public interface KillReward {
        void grant(MonsterSnapshot monster) throws Exception;
    }

    public static final class DamageResult {
        public final boolean accepted, killed;
        public final long appliedDamage, remainingHp, experience, maxHp;
        public final int mobLevel;
        public final String elemAttr;
        private DamageResult(boolean accepted, boolean killed, long applied, long hp, long exp, long maxHp, int mobLevel, String elemAttr) {
            this.maxHp = maxHp;
            this.accepted = accepted; this.killed = killed; appliedDamage = applied;
            remainingHp = hp; experience = exp;
            this.mobLevel = mobLevel;
            this.elemAttr = elemAttr == null ? "" : elemAttr;
        }
    }

    private static final class Membership {
        final long characterId;
        final LifeListener listener;
        final MapleCharacter character;
        volatile boolean active = true;
        Membership(long characterId, MapleCharacter character, LifeListener listener) {
            this.characterId = characterId; this.character = character; this.listener = listener;
        }
    }

    private interface Event { void deliver(LifeListener listener) throws Exception; }

    private static final class Delivery {
        final Membership member;
        final Event event;
        final MapleMonster moving;
        final long controllerEpoch;
        Delivery(Membership member, Event event, MapleMonster moving, long controllerEpoch) {
            this.member = member; this.event = event; this.moving = moving; this.controllerEpoch = controllerEpoch;
        }
    }

    private final Object lifeLock = new Object();
    private final Map<Long, MapleMonster> monsters = new LinkedHashMap<>();
    private final Map<Long, Membership> members = new LinkedHashMap<>();
    private final Map<Long, MapleMapItem> items = new LinkedHashMap<>();
    private final Map<Long, MapleNPC> npcs = new LinkedHashMap<>();
    private final Map<Long, MapleReactor> reactors = new LinkedHashMap<>();
    private final ArrayDeque<Delivery> events = new ArrayDeque<>();
    private boolean delivering, lifeLoaded;
    private long respawnMillis;

    /** Map object IDs for monsters and drops share one counter, so they never collide on a map. */
    private static long nextObjectId() {
        long id = OBJECT_IDS.getAndIncrement();
        while (id % 178 == 0) id = OBJECT_IDS.getAndIncrement();
        if (id > 0xffffffffL) throw new IllegalStateException("Map object IDs exhausted");
        return id;
    }

    /** Loads the Map.wz spawn points on first use (MoopleDEV MapleMapFactory adds them while loading). */
    private void loadLife() throws IOException {
        if (lifeLoaded) return;
        long configured;
        try { configured = Long.parseLong(ServerConstants.getProperties().getProperty("monster.respawn.interval.ms", Long.toString(ServerConstants.MONSTER_RESPAWN_INTERVAL_MS)).trim()); }
        catch (NumberFormatException malformed) { throw new IOException("Invalid monster.respawn.interval.ms", malformed); }
        respawnMillis = data.createMobInterval > 0 ? data.createMobInterval : configured;
        if (respawnMillis <= 0) throw new IOException("Monster respawn interval must be positive");
        for (ClassicMaps.Mob life : data.mobs) {
            MapleMonsterStats stats = MapleLifeFactory.getSupportedMonsterStats(life.template);
            if (stats != null) {
                MapleMonster monster = new SpawnPoint(life, stats).getMonster(nextObjectId());
                monsters.put(monster.getMapObjectId(), monster);
            }
        }
        for (ClassicMaps.Npc life : data.npcs) {
            MapleNPC npc = new MapleNPC(nextObjectId(), life);
            npcs.put(npc.getMapObjectId(), npc);
        }
        for (ClassicMaps.Reactor spawn : data.reactors) {
            MapleReactor reactor = new MapleReactor(nextObjectId(), spawn, MapleReactorFactory.getStats(spawn.id));
            reactors.put(reactor.getObjectId(), reactor);
        }
        lifeLoaded = true;
    }

    /** The map's NPCs in Map.wz order (MoopleDEV: spawned while the map loads). */
    public List<MapleNPC> getNPCs() throws IOException {
        synchronized (lifeLock) {
            loadLife();
            return Collections.unmodifiableList(new ArrayList<>(npcs.values()));
        }
    }

    public MapleNPC getNPCByOid(long objectId) throws IOException {
        synchronized (lifeLock) {
            loadLife();
            return npcs.get(objectId);
        }
    }

    /** Whether an NPC of this template stands on the map (MoopleDEV containsNPC). */
    public boolean containsNPC(int npcId) throws IOException {
        synchronized (lifeLock) {
            loadLife();
            for (MapleNPC npc : npcs.values()) {
                if (npc.getId() == npcId) return true;
            }
            return false;
        }
    }

    /** A session starts seeing (and controlling its share of) the monsters and drops. */
    public void enterLife(long characterId, LifeListener listener) throws IOException {
        enterLife(characterId, null, listener);
    }

    public void enterLife(MapleCharacter character, LifeListener listener) throws IOException {
        enterLife(character.getId(), character, listener);
    }

    private void enterLife(long characterId, MapleCharacter character, LifeListener listener) throws IOException {
        if (characterId <= 0 || listener == null) throw new IllegalArgumentException("Invalid map member");
        synchronized (lifeLock) {
            loadLife();
            Membership prior = members.remove(characterId);
            if (prior != null) prior.active = false;
            Membership member = new Membership(characterId, character, listener);
            members.put(characterId, member);
            for (MapleMonster monster : monsters.values()) {
                if (monster.getController() == 0 || (prior != null && monster.getController() == characterId)) {
                    monster.setController(characterId);
                }
                MonsterSnapshot snapshot = new MonsterSnapshot(monster);
                enqueue(member, l -> l.spawn(snapshot));
                if (monster.getController() == characterId) enqueue(member, l -> l.controller(snapshot, true));
            }
            for (MapleMapItem item : items.values()) enqueue(member, l -> l.dropEnter(item, false));
            for (MapleReactor reactor : reactors.values()) {
                if (reactor.isAlive()) enqueue(member, l -> l.reactorEnter(reactor));
            }
        }
    }

    /** The session stops seeing the map; its monsters go to another member (MoopleDEV updateMonsterController). */
    public void leaveLife(long characterId) {
        synchronized (lifeLock) {
            Membership member = members.remove(characterId);
            if (member == null) return;
            member.active = false;
            long replacement = members.isEmpty() ? 0 : members.keySet().iterator().next();
            for (MapleMonster monster : monsters.values()) {
                if (monster.getController() != characterId) continue;
                monster.setController(replacement);
                if (replacement != 0) {
                    MonsterSnapshot snapshot = new MonsterSnapshot(monster);
                    enqueue(members.get(replacement), l -> l.controller(snapshot, true));
                }
            }
        }
    }

    public List<MonsterSnapshot> getMonsters() {
        synchronized (lifeLock) {
            List<MonsterSnapshot> result = new ArrayList<>();
            for (MapleMonster monster : monsters.values()) result.add(new MonsterSnapshot(monster));
            return Collections.unmodifiableList(result);
        }
    }

    public MonsterSnapshot getMonsterByOid(long objectId) {
        synchronized (lifeLock) {
            MapleMonster monster = monsters.get(objectId);
            return monster == null ? null : new MonsterSnapshot(monster);
        }
    }

    /** Live monster on this map for server-side listeners (EventInstanceManager). */
    public MapleMonster getMonsterObject(long objectId) {
        synchronized (lifeLock) {
            return monsters.get(objectId);
        }
    }

    /** First living monster matching templateId on this map, or null. */
    public MapleMonster findMonsterById(int templateId) {
        synchronized (lifeLock) {
            for (MapleMonster monster : monsters.values()) {
                if (monster.getId() == templateId && monster.getHp() > 0) {
                    return monster;
                }
            }
            return null;
        }
    }

    /** Mob.wz stats of a living monster, or null. */
    public server.life.MapleMonsterStats getMonsterStats(long objectId) {
        synchronized (lifeLock) {
            MapleMonster monster = monsters.get(objectId);
            return monster == null ? null : monster.getStats();
        }
    }

    public boolean isMonsterController(long characterId, long objectId) {
        synchronized (lifeLock) {
            MapleMonster monster = monsters.get(objectId);
            return members.containsKey(characterId) && monster != null && monster.getController() == characterId;
        }
    }

    /** Ordinary combat: counted solo/party damage, followed by one atomic reward for all eligible recipients. */
    public DamageResult damageMonster(long characterId, long objectId, long amount) throws Exception {
        return damageMonster(characterId, objectId, amount, monster -> {
            Map<Long, Long> shares = experienceShares(monster, System.nanoTime());
            Map<Long, MapleMonster.ExpReward> rewards = MapleMonster.giveExpToParty(monster.template, shares);
            for (Map.Entry<Long, MapleMonster.ExpReward> reward : rewards.entrySet()) {
                Membership member = members.get(reward.getKey());
                if (member != null) enqueue(member, listener -> listener.expReward(reward.getValue()));
            }
        });
    }

    /** Life lock held. Only immutable/volatile character state is read; never lock another session here. */
    private Map<Long, Long> experienceShares(MonsterSnapshot monster, long now) {
        Map<Long, Long> shares = new java.util.TreeMap<>();
        Map<Long, Integer> partyIds = net.server.world.MapleParty.partyIds(members.keySet());
        for (MapleMonster.AttackerEntry entry : monster.attackers) {
            Set<Long> ids = new HashSet<>(entry.damage.keySet());
            if (entry.partyId > 0) {
                for (Map.Entry<Long, Integer> member : partyIds.entrySet()) {
                    if (member.getValue() == entry.partyId) ids.add(member.getKey());
                }
            }
            List<server.life.MapleMonster.PartyExperience.Member> participants = new ArrayList<>();
            for (long id : ids) {
                Membership member = members.get(id);
                MapleCharacter chr = member == null ? null : member.character;
                boolean sameParty = entry.partyId == 0 ? id == entry.soloCharacterId
                        : partyIds.getOrDefault(id, 0) == entry.partyId;
                boolean eligible = chr != null && member.active && chr.getMap() == this && sameParty && chr.isExpActive(now);
                participants.add(new server.life.MapleMonster.PartyExperience.Member(id, entry.partyId, chr == null ? 1 : chr.getLevel(),
                        entry.damage.getOrDefault(id, 0L), eligible));
            }
            for (Map.Entry<Long, server.life.MapleMonster.PartyExperience.Share> reward :
                    server.life.MapleMonster.PartyExperience.allocate(monster.experience, monster.maxHp, participants).entrySet()) {
                shares.merge(reward.getKey(), reward.getValue().total, Math::addExact);
            }
        }
        return shares;
    }

    /**
     * MoopleDEV damageMonster/killMonster: the reward runs before the kill is published; a killed monster
     * drops (dropFromMonster) and respawns from its spawn point.
     */
    public DamageResult damageMonster(long characterId, long objectId, long amount, KillReward reward) throws Exception {
        synchronized (lifeLock) {
            MapleMonster monster = monsters.get(objectId);
            if (!members.containsKey(characterId) || monster == null || amount <= 0)
                return new DamageResult(false, false, 0, monster == null ? 0 : monster.getHp(), 0, monster == null ? 0 : monster.getMaxHp(),
                        monster == null ? 0 : monster.getStats().level, monster == null ? "" : monster.getStats().elemAttr);
            boolean killed = Math.min(amount, monster.getHp()) == monster.getHp();
            int partyId = net.server.world.MapleParty.partyIds(Collections.singleton(characterId)).get(characterId);
            if (killed && reward != null) reward.grant(new MonsterSnapshot(monster, characterId, partyId, Math.min(amount, monster.getHp())));
            long applied = monster.damage(characterId, partyId, amount);
            MonsterSnapshot snapshot = new MonsterSnapshot(monster);
            broadcast(l -> l.damaged(snapshot, applied));
            if (killed) {
                monsters.remove(objectId);
                broadcast(l -> l.remove(snapshot, characterId));
                dropFromMonster(monster, characterId);
                SpawnPoint spawn = monster.getSpawn();
                if (spawn.respawns()) {
                    TIMER.schedule(() -> respawn(spawn), constants.ClassicFormulas.respawnDelay(System.currentTimeMillis(),
                            spawn.respawnDelay(respawnMillis)), TimeUnit.MILLISECONDS);
                }
            }
            return new DamageResult(true, killed, applied, monster.getHp(), killed ? monster.getStats().experience : 0, monster.getMaxHp(),
                    monster.getStats().level, monster.getStats().elemAttr);
        }
    }

    /**
     * MoopleDEV killAllMonsters (GM /killall): kills every monster that is on the map now, each like a kill by the character
     * (damageMonster: reward, drops, respawn). The lock is released between monsters.
     */
    public int killAllMonsters(long characterId, KillReward reward) throws Exception {
        int killed = 0;
        for (MonsterSnapshot monster : getMonsters()) {
            if (damageMonster(characterId, monster.objectId, Long.MAX_VALUE, reward).killed) killed++;
        }
        return killed;
    }

    /** MoopleDEV MapleMonster.applyStatus: gives a living monster the statuses until effect.endsAt and tells everyone. */
    public boolean applyMonsterStatus(long characterId, long objectId, String element, client.status.MonsterStatusEffect effect) {
        synchronized (lifeLock) {
            MapleMonster monster = monsters.get(objectId);
            if (!members.containsKey(characterId) || monster == null || monster.getStats().resists(element) || !monster.applyStatus(effect)) return false;
            MonsterSnapshot snapshot = new MonsterSnapshot(monster);
            broadcast(l -> l.statusApplied(snapshot, effect));
            TIMER.schedule(() -> {
                synchronized (lifeLock) {
                    if (monsters.get(objectId) != monster || !monster.cancelStatus(effect)) return;
                    MonsterSnapshot after = new MonsterSnapshot(monster);
                    broadcast(l -> l.statusCancelled(after, effect));
                }
            }, Math.max(0, effect.endsAt - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
            return true;
        }
    }

    /**
     * MoopleDEV MapleMonster.DamageTask: ticks of damage over time that leave at least 1 HP, so they never kill. As every
     * status it does not work on a boss. Immunity blocks it; resistance has already scaled its damage.
     */
    public void applyMonsterDot(long characterId, long objectId, String element, int skillId, long damage, int intervalMs, int ticks) {
        synchronized (lifeLock) {
            MapleMonster monster = monsters.get(objectId);
            if (!members.containsKey(characterId) || monster == null || monster.getHp() <= 1 || monster.getStats().isBoss()
                    || monster.getStats().elementEffectiveness(element) <= 0.0) return;
            Object token = new Object();
            monster.setDot(skillId, token);
            int partyId = net.server.world.MapleParty.partyIds(Collections.singleton(characterId)).get(characterId);
            scheduleDot(monster, characterId, partyId, skillId, token, damage, intervalMs, ticks);
        }
    }

    private void scheduleDot(MapleMonster monster, long characterId, int partyId, int skillId, Object token, long damage, int intervalMs, int ticks) {
        if (ticks <= 0) return;
        TIMER.schedule(() -> {
            synchronized (lifeLock) {
                if (monsters.get(monster.getMapObjectId()) != monster || !monster.hasDot(skillId, token)) return;
                long applied = monster.damage(characterId, partyId, Math.min(damage, monster.getHp() - 1));
                if (applied > 0) {
                    MonsterSnapshot snapshot = new MonsterSnapshot(monster);
                    broadcast(l -> l.damaged(snapshot, applied));
                    broadcast(l -> l.dotDamaged(snapshot, applied));
                }
                scheduleDot(monster, characterId, partyId, skillId, token, damage, intervalMs, ticks - 1);
            }
        }, intervalMs, TimeUnit.MILLISECONDS);
    }

    /** MOB_DAMAGE_MOB_FRIENDLY (0x0301): attacker controlled by characterId damages a damagedByMob target. */
    public boolean damageFriendlyMob(long characterId, long attackerOid, long targetOid) {
        return damageFriendlyMob(characterId, attackerOid, targetOid, System.currentTimeMillis(), Math.random());
    }

    public boolean damageFriendlyMob(long characterId, long attackerOid, long targetOid, long nowMs) {
        return damageFriendlyMob(characterId, attackerOid, targetOid, nowMs, Math.random());
    }

    public boolean damageFriendlyMob(long characterId, long attackerOid, long targetOid, long nowMs, double u01) {
        synchronized (lifeLock) {
            if (!members.containsKey(characterId) || attackerOid == targetOid) {
                return false;
            }
            MapleMonster attacker = monsters.get(attackerOid);
            MapleMonster target = monsters.get(targetOid);
            if (attacker == null || target == null || attacker.getHp() <= 0 || target.getHp() <= 0) {
                return false;
            }
            if (attacker.getController() != characterId) {
                return false;
            }
            if (attacker.getStats().isDamagedByMob() || !target.getStats().isDamagedByMob()) {
                return false;
            }
            if (!target.tryConsumeMobDamageCooldown(nowMs, 1500L)) {
                return false;
            }
            double roll = Math.max(0.0, Math.min(1.0, u01));
            // Source: ClassicFormulas (player damage taken), applied to mob target
            long rawDamage = constants.ClassicFormulas.damageTaken(
                    attacker.getStats().getPADamage(),
                    100,
                    roll,
                    target.getStats().getPDDamage(),
                    target.getStats().getLevel());
            long applied = target.damage(0, 0, rawDamage);
            if (applied <= 0) {
                return false;
            }
            MonsterSnapshot snapshot = new MonsterSnapshot(target);
            broadcast(l -> l.mobDamagedByMob(snapshot, applied));
            if (target.getHp() <= 0) {
                monsters.remove(targetOid);
                broadcast(l -> l.remove(snapshot, 0));
            }
            return true;
        }
    }

    /** MOVE_LIFE: applies only the current controller's fully decoded movement context. */
    public boolean moveMonster(long characterId, MonsterMovement movement) {
        if (movement == null) return false;
        synchronized (lifeLock) {
            MapleMonster monster = monsters.get(movement.objectId);
            if (!members.containsKey(characterId) || monster == null || monster.getController() != characterId) return false;
            if (movement.hasPosition && (movement.x < Short.MIN_VALUE || movement.x > Short.MAX_VALUE
                    || movement.y < Short.MIN_VALUE || movement.y > Short.MAX_VALUE)) return false;
            if (movement.foothold < -1 || movement.foothold > 65535 || movement.direction < -1 || movement.direction > 1) return false;
            if (movement.hasPosition) monster.setPosition(new Point(movement.x, movement.y));
            if (movement.foothold >= 0) monster.setFoothold(movement.foothold);
            if (movement.direction >= 0) monster.setDirection(movement.direction);
            monster.setLastMovement(movement);
            MonsterSnapshot snapshot = new MonsterSnapshot(monster);
            for (Membership member : members.values()) {
                if (member.characterId != monster.getController()) {
                    enqueue(member, listener -> listener.moved(snapshot), monster, monster.getControllerEpoch());
                }
            }
            return true;
        }
    }

    /**
     * MoopleDEV dropFromMonster: each drop_data row rolls chance * drop rate out of 1,000,000; drops spread
     * 25 px apart around the monster. Mesos (ClassicFormulas.mesoDropAmount times the meso rate), USE/SETUP/ETC items and
     * equipment of the categories the server can encode (ClassicEquipment); the items of running events
     * (EventDrops) instead of global drops.
     */
    private void dropFromMonster(MapleMonster monster, long killerId) {
        List<MonsterDropEntry> entries;
        try {
            entries = new ArrayList<>(MapleMonsterInformationProvider.getInstance().retrieveDrop(monster.getId()));
            entries.addAll(server.life.EventDrops.forLevel(monster.getStats().getLevel()));
        } catch (java.sql.SQLException | IOException failure) {
            LOG.log(Level.WARNING, "Cannot load drops of monster " + monster.getId(), failure);
            return;
        }
        Collections.shuffle(entries, RANDOM);
        long now = System.currentTimeMillis();
        Point position = monster.getPosition();
        int d = 1;
        for (MonsterDropEntry entry : entries) {
            if (RANDOM.nextInt(999999) >= (long) entry.chance * ServerConstants.DROP_RATE) continue;
            if (entry.itemId != 0 && ItemStore.typeOf(entry.itemId) == null && !droppableEquipment(entry.itemId)) continue;
            int quantity;
            if (entry.itemId == 0) {
                // The drop list decides whether mesos drop; the pile follows the monster level, times the meso rate.
                long mesos = constants.ClassicFormulas.mesoDropAmount(monster.getStats().getLevel(), 90 + RANDOM.nextInt(21))
                        * (long) ServerConstants.MESO_RATE;
                if (mesos <= 0 || mesos > Integer.MAX_VALUE) continue;
                quantity = (int) mesos;
            } else {
                quantity = entry.maximum > entry.minimum ? entry.minimum + RANDOM.nextInt(entry.maximum - entry.minimum + 1) : entry.minimum;
            }
            int x = position.x + (d % 2 == 0 ? 25 * (d + 1) / 2 : -(25 * (d / 2)));
            MapleMapItem item = new MapleMapItem(nextObjectId(), entry.itemId, quantity, killerId, MapleMapItem.OWNER,
                    entry.questId, x, position.y, monster.getMapObjectId(), position.x, position.y, now);
            items.put(item.objectId, item);
            broadcast(l -> l.dropEnter(item, true));
            TIMER.schedule(() -> expire(item), MapleMapItem.EXPIRY_MILLIS, TimeUnit.MILLISECONDS);
            d++;
        }
    }

    /**
     * MoopleDEV spawnItemDrop for an item a character dropped (ffaDrop, playerDrop): it falls from the
     * character and lies free for all until it expires, unless a drop-triggered reactor consumes it.
     */
    public void spawnPlayerDrop(long characterId, long characterObjectId, int itemId, int quantity, Point position) {
        if (itemId == 0 || quantity <= 0) throw new IllegalArgumentException("Invalid player drop");
        long now = System.currentTimeMillis();
        MapleReactor triggered = null;
        MapleCharacter triggerActor = null;
        synchronized (lifeLock) {
            for (MapleReactor reactor : reactors.values()) {
                if (!reactor.isAlive()) continue;
                List<MapleReactorStats.StateEvent> evs = reactor.getStats().eventsFor(reactor.getState());
                for (int i = 0; i < evs.size(); i++) {
                    MapleReactorStats.StateEvent ev = evs.get(i);
                    if (ev.matchesDrop(reactor.getPosition(), itemId, quantity, position)) {
                        reactor.setState(ev.nextState);
                        int eventIdx = i;
                        broadcast(l -> l.reactorStateChanged(reactor, 0, eventIdx));
                        if (!reactor.getStats().hasEvents(ev.nextState)) {
                            triggered = reactor;
                            Membership m = members.get(characterId);
                            triggerActor = m == null ? null : m.character;
                        }
                        break;
                    }
                }
                if (triggered != null) break;
            }
            if (triggered == null) {
                MapleMapItem item = new MapleMapItem(nextObjectId(), itemId, quantity, characterId, MapleMapItem.FREE_FOR_ALL,
                        0, position.x, position.y, characterObjectId, position.x, position.y, now);
                items.put(item.objectId, item);
                broadcast(l -> l.dropEnter(item, true));
                TIMER.schedule(() -> expire(item), MapleMapItem.EXPIRY_MILLIS, TimeUnit.MILLISECONDS);
            }
        }
        if (triggered != null && triggerActor != null) {
            scripting.reactor.ReactorScriptManager.act(triggerActor.getClient(), this, triggered);
        }
    }

    /** Handles C2S REACTOR_HIT (type 0), running reactor script + optional respawn when reaching a terminal state. */
    public void hitReactor(MapleCharacter player, long objectId, int action, int delay) {
        MapleReactor finished = null;
        synchronized (lifeLock) {
            if (!members.containsKey(player.getId())) return;
            MapleReactor reactor = reactors.get(objectId);
            if (reactor == null || !reactor.isAlive()) return;
            List<MapleReactorStats.StateEvent> evs = reactor.getStats().eventsFor(reactor.getState());
            for (int i = 0; i < evs.size(); i++) {
                MapleReactorStats.StateEvent ev = evs.get(i);
                if (ev.type == MapleReactorStats.TYPE_HIT) {
                    reactor.setState(ev.nextState);
                    int eventIdx = i;
                    broadcast(l -> l.reactorStateChanged(reactor, delay, eventIdx));
                    if (!reactor.getStats().hasEvents(ev.nextState)) {
                        finished = reactor;
                        if (reactor.getDelaySeconds() >= 0) {
                            TIMER.schedule(() -> destroyAndScheduleRespawn(reactor), 600, TimeUnit.MILLISECONDS);
                        }
                    }
                    break;
                }
            }
        }
        if (finished != null) {
            scripting.reactor.ReactorScriptManager.act(player.getClient(), this, finished);
        }
    }

    private void destroyAndScheduleRespawn(MapleReactor reactor) {
        synchronized (lifeLock) {
            if (!reactor.isAlive()) return;
            reactor.setAlive(false);
            broadcast(l -> l.reactorLeave(reactor));
            int respawnSec = reactor.getDelaySeconds();
            if (respawnSec > 0) {
                TIMER.schedule(() -> {
                    synchronized (lifeLock) {
                        reactor.setState((byte) 0);
                        reactor.setAlive(true);
                        broadcast(l -> l.reactorEnter(reactor));
                    }
                }, respawnSec * 1000L, TimeUnit.MILLISECONDS);
            }
        }
    }

    /** Drops one free-for-all item at position (used by reactor scripts and PQ generators). */
    public void spawnReactorDrop(long ownerId, int itemId, int quantity, Point position) {
        if (itemId <= 0 || quantity <= 0) return;
        long now = System.currentTimeMillis();
        synchronized (lifeLock) {
            MapleMapItem item = new MapleMapItem(nextObjectId(), itemId, quantity, ownerId, MapleMapItem.FREE_FOR_ALL,
                    0, position.x, position.y, 0, position.x, position.y, now);
            items.put(item.objectId, item);
            broadcast(l -> l.dropEnter(item, true));
            TIMER.schedule(() -> expire(item), MapleMapItem.EXPIRY_MILLIS, TimeUnit.MILLISECONDS);
        }
    }

    /** Spawns a temporary (non-respawning) monster at (x, y) and assigns a controller. */
    public long spawnTempMonster(int templateId, int x, int y) {
        try {
            MapleMonsterStats stats = MapleLifeFactory.getSupportedMonsterStats(templateId);
            if (stats == null) return 0;
            synchronized (lifeLock) {
                loadLife();
                SpawnPoint sp = new SpawnPoint(new ClassicMaps.Mob(templateId, x, y, 0, 0, -1), stats);
                MapleMonster monster = sp.getMonster(nextObjectId());
                if (!members.isEmpty()) monster.setController(members.keySet().iterator().next());
                monsters.put(monster.getMapObjectId(), monster);
                MonsterSnapshot snapshot = new MonsterSnapshot(monster);
                broadcast(l -> l.spawn(snapshot));
                if (monster.getController() != 0) {
                    enqueue(members.get(monster.getController()), l -> l.controller(snapshot, true));
                }
                return monster.getMapObjectId();
            }
        } catch (IOException failure) {
            LOG.log(Level.WARNING, "Failed spawning monster " + templateId + " on map " + mapid, failure);
            return 0;
        }
    }

    /** Clears all drops currently lying on the map. */
    public void clearDrops() {
        synchronized (lifeLock) {
            for (MapleMapItem item : new ArrayList<>(items.values())) {
                items.remove(item.objectId);
                broadcast(l -> l.dropLeave(item, DropPackets.LEAVE_EXPIRED, 0));
            }
        }
    }

    /** Returns the current state of the first reactor matching reactorId, or -1 if absent. */
    public int getReactorState(int reactorId) {
        synchronized (lifeLock) {
            for (MapleReactor reactor : reactors.values()) {
                if (reactor.getId() == reactorId) return reactor.getState() & 0xff;
            }
            return -1;
        }
    }

    /** Sets the state of all reactors matching reactorId and broadcasts the transition. */
    public int setReactorState(int reactorId, byte state) {
        int updated = 0;
        synchronized (lifeLock) {
            for (MapleReactor reactor : reactors.values()) {
                if (reactor.getId() != reactorId) continue;
                reactor.setAlive(true);
                reactor.setState(state);
                broadcast(l -> l.reactorStateChanged(reactor, 0, 0));
                updated++;
            }
        }
        return updated;
    }

    /** Resets every reactor on the map to state 0 and respawns destroyed ones. */
    public void resetReactors() {
        synchronized (lifeLock) {
            for (MapleReactor reactor : reactors.values()) {
                boolean wasAlive = reactor.isAlive();
                reactor.setState((byte) 0);
                reactor.setAlive(true);
                if (!wasAlive) {
                    broadcast(l -> l.reactorEnter(reactor));
                } else {
                    broadcast(l -> l.reactorStateChanged(reactor, 0, 0));
                }
            }
        }
    }

    /** Broadcasts a chat-log notice to every session currently in this map's life view. */
    public void broadcastMessage(int type, String message) {
        synchronized (lifeLock) {
            broadcast(l -> l.chatMessage(type, message));
        }
    }

    /** Counts characters currently on this map whose position falls inside the given rectangle. */
    public synchronized int countPlayersInArea(int x1, int y1, int x2, int y2) {
        int count = 0;
        for (MapleCharacter chr : characters) {
            Point p = chr.getPosition();
            if (p.x >= x1 && p.x <= x2 && p.y >= y1 && p.y <= y2) count++;
        }
        return count;
    }

    /** Equipment the client can receive: a supported slot whose Character.wz item exists and is not cash. */
    private static boolean droppableEquipment(int itemId) {
        if (itemId / 1000000 != 1) return false;
        try {
            client.inventory.ClassicEquipment.encode(client.inventory.ClassicEquipment.slotFor(itemId), itemId);
            return true;
        } catch (IOException | RuntimeException unsupported) {
            return false;
        }
    }

    /** MoopleDEV ExpireMapItemJob. */
    private void expire(MapleMapItem item) {
        synchronized (lifeLock) {
            if (items.remove(item.objectId, item)) {
                broadcast(l -> l.dropLeave(item, DropPackets.LEAVE_EXPIRED, 0));
            }
        }
    }

    /**
     * MoopleDEV pickItemDrop: the drop stays reserved while loot runs its database work; it is removed
     * and announced only when the character took it.
     */
    public Pickup pickItemDrop(long characterId, long objectId, Loot loot) throws Exception {
        synchronized (lifeLock) {
            MapleMapItem item = items.get(objectId);
            if (!members.containsKey(characterId) || item == null) return Pickup.GONE;
            if (!item.canLoot(characterId, System.currentTimeMillis())) return Pickup.NOT_YOURS;
            if (!loot.take(item)) return Pickup.REFUSED;
            items.remove(objectId);
            broadcast(l -> l.dropLeave(item, DropPackets.LEAVE_PICKED_UP, characterId));
            return Pickup.TAKEN;
        }
    }

    /** MoopleDEV SpawnPoint respawn: a fresh monster, controlled by the first member. */
    private void respawn(SpawnPoint spawn) {
        synchronized (lifeLock) {
            MapleMonster monster = spawn.getMonster(nextObjectId());
            if (!members.isEmpty()) monster.setController(members.keySet().iterator().next());
            monsters.put(monster.getMapObjectId(), monster);
            MonsterSnapshot snapshot = new MonsterSnapshot(monster);
            broadcast(l -> l.spawn(snapshot));
            if (monster.getController() != 0) enqueue(members.get(monster.getController()), l -> l.controller(snapshot, true));
        }
    }

    private void broadcast(Event event) {
        for (Membership member : members.values()) enqueue(member, event);
    }

    /** Called with lifeLock held; the worker always releases it before callbacks. */
    private void enqueue(Membership member, Event event) {
        enqueue(member, event, null, 0);
    }

    private void enqueue(Membership member, Event event, MapleMonster moving, long controllerEpoch) {
        events.add(new Delivery(member, event, moving, controllerEpoch));
        if (!delivering) { delivering = true; DELIVERY.execute(this::deliver); }
    }

    private void deliver() {
        while (true) {
            Delivery delivery;
            synchronized (lifeLock) {
                delivery = events.poll();
                if (delivery == null) { delivering = false; return; }
                if (delivery.moving != null && (monsters.get(delivery.moving.getMapObjectId()) != delivery.moving
                        || delivery.moving.getControllerEpoch() != delivery.controllerEpoch)) continue;
            }
            if (!delivery.member.active) continue;
            try { delivery.event.deliver(delivery.member.listener); }
            catch (Exception failure) { LOG.log(Level.WARNING, "Monster listener failed", failure); }
        }
    }

    @Override
    public String toString() {
        return "MapleMap " + mapid + " channel " + channel;
    }
}
