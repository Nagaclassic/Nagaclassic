// Credits: NagasakiGG
package client;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import server.MapleStatEffect;

/**
 * One skill of Skill.wz, as in MoopleDEV: metadata, prerequisites and one MapleStatEffect per level
 * (getEffect). Built only by SkillFactory; immutable, so every caster of one catalog generation sees the
 * same values.
 */
public final class Skill {

    /**
     * What the server does with a cast (SPECIAL_MOVE) of a level. Derived from WZ properties only; see
     * SkillFactory.mechanic for the rules and docs/skills-coverage.md for the evidence.
     */
    public enum Mechanic {
        /** Timed temporary stats on the caster (and the party for processtype 17). */
        BUFF,
        /** The client moves the caster itself (info/casterMove); the server only pays the cost. */
        MOVEMENT,
        /** A damage skill: sent as an attack packet, never as SPECIAL_MOVE. */
        ATTACK,
        /** Passive data (psd, info type 50/51): never cast. */
        PASSIVE,
        /** Heals the caster and the party members in lt/rb (Heal). */
        HEAL,
        /** Not implemented yet: a cast is refused without cost. */
        UNSUPPORTED
    }

    final int id;
    final int maximum;
    final int masterLevel;
    final boolean invisible;
    final int processType;
    final Map<Integer, Integer> prerequisites;
    final List<MapleStatEffect> effects;
    final Map<Integer, VitalBonus> vitals;
    final Mechanic mechanic;
    final Map<String, String> properties;
    /** Set once by SkillFactory while it builds the catalog, before it is published. */
    int parent;

    /** Passive max HP / max MP percentage of one skill level (mhpR / mmpR). */
    public static final class VitalBonus {

        final int hpPercent, mpPercent;

        VitalBonus(int hpPercent, int mpPercent) {
            this.hpPercent = hpPercent;
            this.mpPercent = mpPercent;
        }

        public int getHpPercent() {
            return hpPercent;
        }

        public int getMpPercent() {
            return mpPercent;
        }
    }

    Skill(int id, int masterLevel, boolean invisible, int processType, Map<Integer, Integer> prerequisites,
            List<MapleStatEffect> effects, Map<Integer, VitalBonus> vitals, Mechanic mechanic, Map<String, String> properties) {
        this.id = id;
        this.maximum = effects.size();
        this.masterLevel = masterLevel;
        this.invisible = invisible;
        this.processType = processType;
        this.prerequisites = Collections.unmodifiableMap(prerequisites);
        this.effects = Collections.unmodifiableList(effects);
        this.vitals = Collections.unmodifiableMap(vitals);
        this.mechanic = mechanic;
        this.properties = Collections.unmodifiableMap(properties);
    }

    public int getId() {
        return id;
    }

    /** MoopleDEV getEffect: the effect of a level 1..getMaxLevel(), or null. */
    public MapleStatEffect getEffect(int level) {
        return level < 1 || level > effects.size() ? null : effects.get(level - 1);
    }

    public int getMaxLevel() {
        return maximum;
    }

    /**
     * The skill whose learned level this one uses: itself, or for a helper definition the visible skill that names
     * it in its extraSkillInfo (3101005 belongs to 3101004).
     */
    public int getLearnedSkillId() {
        return parent == 0 ? id : parent;
    }

    /** Skill.wz masterLevel (0 when absent). */
    public int getMasterLevel() {
        return masterLevel;
    }

    /** Skill.wz invisible: a helper definition that SP cannot be spent on. */
    public boolean isInvisible() {
        return invisible;
    }

    public int getProcessType() {
        return processType;
    }

    public Mechanic getMechanic() {
        return mechanic;
    }

    /** Scalar root and info properties as written in the export (processtype, psd, info/type, ...). */
    public Map<String, String> getProperties() {
        return properties;
    }

    /** Required skill ID to minimum level. */
    public Map<Integer, Integer> getPrerequisites() {
        return prerequisites;
    }

    public Map<Integer, VitalBonus> getVitalBonuses() {
        return vitals;
    }
}
