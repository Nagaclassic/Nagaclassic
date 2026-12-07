// Credits: NagasakiGG
package server.life;

/**
 * Mob.wz stats of one monster template, as MoopleDEV's MapleMonsterStats: what the server and the packet
 * builders use (HP, MP, EXP and the initial action of the ordinary CMob family).
 */
public final class MapleMonsterStats {

    public final int id, level, initialAction, paDamage, pdDamage;
    public final long maxHp, maxMp, experience;
    /** Mob.wz info/boss; a boss takes no status (MoopleDEV applyStatus). */
    public final boolean boss;
    /** Mob.wz info/damagedByMob; true allows mob-vs-mob friendly damage (0x0301 / 0x03E8). */
    public final boolean damagedByMob;
    /** Mob.wz info/elemAttr: element letter and 1 immune, 2 strong, 3 weak (MoopleDEV ElementalEffectiveness). */
    public final String elemAttr;

    public MapleMonsterStats(int id, int level, long maxHp, long maxMp, long experience, int initialAction, boolean boss, String elemAttr) {
        this(id, level, maxHp, maxMp, experience, initialAction, boss, elemAttr, 0, 0, false);
    }

    public MapleMonsterStats(int id, int level, long maxHp, long maxMp, long experience, int initialAction,
            boolean boss, String elemAttr, int paDamage, boolean damagedByMob) {
        this(id, level, maxHp, maxMp, experience, initialAction, boss, elemAttr, paDamage, 0, damagedByMob);
    }

    public MapleMonsterStats(int id, int level, long maxHp, long maxMp, long experience, int initialAction,
            boolean boss, String elemAttr, int paDamage, int pdDamage, boolean damagedByMob) {
        this.boss = boss;
        this.damagedByMob = damagedByMob;
        this.elemAttr = elemAttr;
        this.id = id;
        this.level = level;
        this.maxHp = maxHp;
        this.maxMp = maxMp;
        this.experience = experience;
        this.initialAction = initialAction;
        this.paDamage = paDamage;
        this.pdDamage = pdDamage;
    }

    public boolean isBoss() {
        return boss;
    }

    public boolean isDamagedByMob() {
        return damagedByMob;
    }

    public int getPADamage() {
        return paDamage;
    }

    public int getPDDamage() {
        return pdDamage;
    }

    /** Whether the monster is immune to or strong against the element of a skill (Skill.wz elemAttr, lower case). */
    public boolean resists(String skillElement) {
        return elementEffectiveness(skillElement) < 1.0;
    }

    /** Elemental damage multiplier for {@code skillElement} against this monster (MeowDB Dealing Damage). */
    public double elementEffectiveness(String skillElement) {
        return constants.ClassicFormulas.elementMultiplier(skillElement, elemAttr);
    }

    public int getId() {
        return id;
    }

    /** Mob.wz info/level. */
    public int getLevel() {
        return level;
    }

    public long getHp() {
        return maxHp;
    }

    public long getMp() {
        return maxMp;
    }

    public long getExp() {
        return experience;
    }
}
