// Credits: NagasakiGG
package server.quest;

/**
 * Quest act types from Quest.wz Act.img, as in MoopleDEV. Unsupported acts are UNDEFINED, which makes
 * the quest action fail rather than silently skipping a reward.
 */
public enum MapleQuestActionType {
    UNDEFINED(null), EXP("exp"), ITEM("item"), MESO("money"), SKILL("skill"), NEXTQUEST("nextQuest"), FAME("pop"),
    CITIZENSHIP_CONTR("citizenshipContr");

    private final String wzName;

    MapleQuestActionType(String wzName) {
        this.wzName = wzName;
    }

    public static MapleQuestActionType getByWZName(String name) {
        for (MapleQuestActionType type : values()) {
            if (type.wzName != null && type.wzName.equals(name)) {
                return type;
            }
        }
        return UNDEFINED;
    }
}
