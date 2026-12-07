// Credits: NagasakiGG
package server.life;

/** An immutable view of a MapleMonster for listeners and packet builders. */
public final class MonsterSnapshot {

    public final long objectId, hp, maxHp, maxMp, experience, controller;
    public final int template, x, y, foothold, direction, initialAction;
    public final boolean damagedByMob;
    public final MonsterMovement lastMovement;
    public final java.util.List<client.status.MonsterStatusEffect> statuses;
    public final java.util.List<MapleMonster.AttackerEntry> attackers;

    public MonsterSnapshot(MapleMonster monster) {
        this(monster, 0, 0, 0);
    }

    public MonsterSnapshot(MapleMonster monster, long finalAttacker, int partyId, long finalDamage) {
        MapleMonsterStats stats = monster.getStats();
        objectId = monster.getMapObjectId();
        template = stats.id;
        initialAction = stats.initialAction;
        damagedByMob = stats.damagedByMob;
        hp = monster.getHp();
        maxHp = stats.maxHp;
        maxMp = stats.maxMp;
        experience = stats.experience;
        controller = monster.getController();
        x = monster.getPosition().x;
        y = monster.getPosition().y;
        foothold = monster.getFoothold();
        direction = monster.getDirection();
        lastMovement = monster.getLastMovement();
        statuses = monster.getStatuses();
        attackers = finalDamage > 0 ? monster.getAttackers(finalAttacker, partyId, finalDamage) : java.util.Collections.emptyList();
    }
}
