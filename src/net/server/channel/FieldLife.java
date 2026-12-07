// Credits: NagasakiGG
package net.server.channel;

import java.io.IOException;
import server.life.MonsterSnapshot;
import server.maps.MapleMap;
import server.maps.MapleMapItem;
import server.maps.MapleReactor;
import server.quest.ClassicQuests;
import tools.packets.DropPackets;
import tools.packets.MobPackets;
import tools.packets.ReactorPackets;
import tools.packets.StatPackets;

/**
 * A session's membership in its map's monsters and drops (MapleMap.LifeListener): turns map events into
 * packets for this client. The Classic client controls the monsters of its own view, so every session
 * on a map is a member, not only the map's broadcast target as in MoopleDEV.
 */
public final class FieldLife {
    private final ClassicGameSession session;
    private final ClassicGameSession.Send send;
    private MapleMap map;
    private long generation;

    FieldLife(ClassicGameSession session, ClassicGameSession.Send send) {
        this.session = session;
        this.send = send;
    }

    /** The map whose monsters and drops the session takes part in, or null outside a field. */
    public MapleMap map() {
        return map != null && session.inField() ? map : null;
    }

    // Entry points and listener delivery use the session monitor, never the map's life lock.
    void enter() throws IOException {
        leave();
        map = Channel.getInstance(session.currentChannel()).getMapFactory().getMap(session.currentCharacter().map);
        final long entered = generation;
        map.enterLife(session.getPlayer(), new MapleMap.LifeListener() {
            @Override public void expReward(server.life.MapleMonster.ExpReward reward) throws Exception {
                synchronized (session) {
                    if (map != null && generation == entered && session.inField()) session.monsterReward(reward);
                }
            }
            @Override public void spawn(MonsterSnapshot monster) throws IOException {
                deliver(entered, MobPackets.spawn(monster), "mob_spawn");
                // MOB_ENTER_FIELD is sent without statuses; running ones follow with their remaining time.
                for (client.status.MonsterStatusEffect effect : monster.statuses) statusApplied(monster, effect);
            }

            @Override public void statusApplied(MonsterSnapshot monster, client.status.MonsterStatusEffect effect) throws IOException {
                long left = effect.endsAt - System.currentTimeMillis();
                if (left > 0) deliver(entered, MobPackets.applyMonsterStatus(monster.objectId, effect, left), "mob_status");
            }

            @Override public void dotDamaged(MonsterSnapshot monster, long amount) throws IOException {
                deliver(entered, MobPackets.damageMonster(monster, amount), "mob_dot");
            }

            @Override public void mobDamagedByMob(MonsterSnapshot monster, long amount) throws IOException {
                deliver(entered, MobPackets.damageMonster(monster, amount), "mob_damage_mob");
            }

            @Override public void statusCancelled(MonsterSnapshot monster, client.status.MonsterStatusEffect effect) throws IOException {
                deliver(entered, MobPackets.cancelMonsterStatus(monster.objectId, effect.stati.keySet()), "mob_status_end");
            }

            @Override public void remove(MonsterSnapshot monster, long killer) throws IOException {
                deliver(entered, MobPackets.death(monster.objectId), "mob_death");
            }

            @Override public void damaged(MonsterSnapshot monster, long amount) throws IOException {
                int percent = (int) Math.ceil(100.0 * monster.hp / monster.maxHp);
                deliver(entered, MobPackets.health(monster.objectId, percent), "mob_health");
            }

            @Override public void moved(MonsterSnapshot monster) throws IOException {
                if (monster.lastMovement != null && monster.controller != session.currentCharacter().id) {
                    deliver(entered, MobPackets.movementBroadcast(monster.lastMovement), "mob_move");
                }
            }

            @Override public void controller(MonsterSnapshot monster, boolean owns) throws IOException {
                if (owns) deliver(entered, MobPackets.controller(monster), "mob_controller");
            }

            @Override public void dropEnter(MapleMapItem item, boolean falling) throws Exception {
                // MoopleDEV spawnDrop: a quest drop is shown only to characters with the quest started.
                if (item.questId > 0 && ClassicQuests.status(session.currentCharacter().id, item.questId) != 1) return;
                deliver(entered, DropPackets.enter(item, falling ? DropPackets.ENTER_FALL : DropPackets.ENTER_EXISTING), "drop_enter");
            }

            @Override public void dropLeave(MapleMapItem item, int leaveType, long characterId) throws IOException {
                deliver(entered, DropPackets.leave(item.objectId, leaveType, characterId), "drop_leave");
            }

            @Override public void reactorEnter(MapleReactor reactor) throws IOException {
                deliver(entered, ReactorPackets.spawn(reactor), "reactor_enter");
            }

            @Override public void reactorStateChanged(MapleReactor reactor, int frameDelay, int eventIdx) throws IOException {
                deliver(entered, ReactorPackets.hit(reactor, frameDelay, eventIdx), "reactor_hit");
            }

            @Override public void reactorLeave(MapleReactor reactor) throws IOException {
                deliver(entered, ReactorPackets.destroy(reactor), "reactor_leave");
            }

            @Override public void chatMessage(int type, String message) throws IOException {
                deliver(entered, StatPackets.chatMessage(type, message), "map_chat_notice");
            }
        });
    }

    void leave() {
        generation++;
        if (map != null) {
            map.leaveLife(session.currentCharacter().id);
            map = null;
        }
    }

    private void deliver(long entered, byte[] packet, String reason) throws IOException {
        synchronized (session) {
            if (map != null && generation == entered && session.inField()) send.packet(packet, reason);
        }
    }
}
