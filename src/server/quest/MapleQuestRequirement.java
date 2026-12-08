// Credits: NagasakiGG
package server.quest;

import client.CharacterStore;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import provider.MapleData;
import provider.MapleDataTool;

/**
 * One Check.img entry of a quest stage, as in MoopleDEV. NagaClassic evaluates checks that need saved
 * quest state inside the caller's transaction.
 */
public final class MapleQuestRequirement {

    private final MapleQuestRequirementType type;
    private final MapleData data;

    MapleQuestRequirement(MapleData data) {
        this.type = MapleQuestRequirementType.getByWZName(data.getName());
        this.data = data;
    }

    public MapleQuestRequirementType getType() {
        return type;
    }

    /** Whether the character meets this check for the start (complete false) or completion stage. */
    public boolean check(Connection connection, CharacterStore.Stored character, long questId, boolean complete, boolean scriptAuthorized) throws IOException, SQLException {
        switch (type) {
            case NPC:
                // The talking NPC is checked once against Check/npc by the caller.
                return true;
            case LVMIN:
                return character.level >= value(data);
            case LVMAX:
                return character.level <= value(data);
            case JOB:
                // Exactly the listed jobs, also for a GM: the client offers the quest by the same list.
                return data.getChildren().stream().anyMatch(job -> value(job) == character.runtime.job);
            case FAME:
                return character.runtime.fame >= value(data);
            case QUEST:
                return ClassicQuests.prerequisitesMet(connection, character.id, data);
            case STARTSCRIPT:
            case ENDSCRIPT:
                return scriptAuthorized;
            case MOB:
                return complete && ClassicQuests.monstersComplete(connection, character.id, questId);
            case ITEM:
                // MoopleDEV ItemRequirement: at least count; 0 or no count means the item must be absent.
                for (MapleData item : data.getChildren()) {
                    int itemId = MapleDataTool.getValueInt(item, "id", 0);
                    if (questId == ClassicRoger.QUEST && itemId == ClassicRoger.APPLE) {
                        if (!complete || !QuestTransactions.itemRequirement(connection, character.id, questId, itemId)) {
                            return false;
                        }
                        continue;
                    }
                    int needed = MapleDataTool.getValueInt(item, "count", 0);
                    int owned = server.MapleInventoryManipulator.count(connection, character.id, itemId);
                    if (owned < needed || (needed <= 0 && owned > 0)) {
                        return false;
                    }
                }
                return true;
            case SKILL:
                // Profession skills: {id, level, levelCondition "or higher", acquire}. Other skills need
                // the job skill rules and stay unsupported.
                for (MapleData skill : data.getChildren()) {
                    int skillId = MapleDataTool.getValueInt(skill, "id", 0);
                    if (server.CraftingFactory.profession(skillId) < 0) {
                        return false;
                    }
                    int level = server.CraftingFactory.level(client.GameRuntimeStore.skillValue(connection, character.id, skillId));
                    int needed = MapleDataTool.getValueInt(skill, "level", 0);
                    boolean orHigher = "or higher".equals(MapleDataTool.getValueText(skill, "levelCondition", ""));
                    if ((MapleDataTool.getValueInt(skill, "acquire", 0) == 1 && level == 0) || (needed > 0 && (orHigher ? level < needed : level != needed))) {
                        return false;
                    }
                }
                return true;
            case START:
            case START_T:
            case END:
            case END_T:
                return inPeriod();
            case FAILSCRIPT:
            case ORDER:
            case WEEKLY_REPEAT:
            case DAY_BY_DAY:
            case INTERVAL:
            case JOB_GL:
            case NORMAL_AUTO_START:
                return true;
            case CITIZENSHIP_TOWN:
                return Citizenship.loadAccount(connection, character.accountId).isActiveTown(value(data));
            case CITIZENSHIP_GRADE: {
                Citizenship.State cit = Citizenship.loadAccount(connection, character.accountId);
                int activeTown = cit.activeTown();
                return activeTown != 0 && cit.grade(activeTown) >= value(data);
            }
            default:
                // Other scripts and conditions need their own handlers.
                return false;
        }
    }

    /** The start and end dates of an event; true for every other check. */
    boolean inPeriod() {
        java.time.LocalDateTime now = java.time.LocalDateTime.now(java.time.ZoneOffset.UTC);
        switch (type) {
            case START:
            case START_T:
                return !now.isBefore(date(data));
            case END:
            case END_T:
                // The end minute itself still counts (e.g. 202612162359 is the last minute of the event).
                return now.isBefore(date(data).plusMinutes(1));
            default:
                return true;
        }
    }

    /** An event date of Check.img, yyyyMMddHHmm in UTC. */
    static java.time.LocalDateTime date(MapleData node) {
        return java.time.LocalDateTime.parse(MapleDataTool.valueText(node).trim(), java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmm"));
    }

    static int value(MapleData node) {
        return Integer.parseInt(MapleDataTool.valueText(node));
    }
}
