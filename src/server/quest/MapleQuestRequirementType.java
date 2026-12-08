// Credits: NagasakiGG
package server.quest;

/**
 * Quest check types from Quest.wz Check.img, as in MoopleDEV. Types NagaClassic does not support yet are
 * UNDEFINED, which makes the requirement fail.
 */
public enum MapleQuestRequirementType {
    UNDEFINED(null), NPC("npc"), LVMIN("lvmin"), LVMAX("lvmax"), JOB("job"), QUEST("quest"),
    STARTSCRIPT("startscript"), ENDSCRIPT("endscript"), MOB("mob"), ITEM("item"), SKILL("skill"),
    /** Minimum fame. */
    FAME("pop"),
    /** The conversation while the demands are not met, part of the quest script's end(); no condition. */
    FAILSCRIPT("failscript"),
    /** Display order of the demands in the quest window (client UI 12E61B7), no condition. */
    ORDER("order"),
    /** Repeat markers; the repeat rules are applied at the start (RecurringQuests); interval is in minutes. */
    WEEKLY_REPEAT("weeklyRepeat"), DAY_BY_DAY("dayByDay"), INTERVAL("interval"),
    /** Markers without a condition: an empty node of 1001, and the client's own start of 7707. */
    JOB_GL("job_GL"), NORMAL_AUTO_START("normalAutoStart"),
    /** Event period (yyyyMMddHHmm); the _t variants carry the same values in the exported data. */
    START("start"), END("end"), START_T("start_t"), END_T("end_t"),
    CITIZENSHIP_TOWN("citizenshipTown"), CITIZENSHIP_GRADE("citizenshipGrade");

    private final String wzName;

    MapleQuestRequirementType(String wzName) {
        this.wzName = wzName;
    }

    public static MapleQuestRequirementType getByWZName(String name) {
        for (MapleQuestRequirementType type : values()) {
            if (type.wzName != null && type.wzName.equals(name)) {
                return type;
            }
        }
        return UNDEFINED;
    }
}
