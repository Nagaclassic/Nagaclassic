// Credits: NagasakiGG
package server.quest;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import provider.MapleData;
import provider.MapleDataProviderFactory;
import provider.MapleDataTool;

/**
 * Daily and weekly quests: Check {@code weeklyRepeat}/{@code dayByDay} and the groups of
 * Quest.wz/RecurringQuestGroup.img, with the client's rules (docs/crafting-plan.md, "Weekly master quest"):
 * <ul>
 * <li>A period starts at 00:00 UTC (daily) or Monday 00:00 UTC (weekly). Its value is the day number since
 * 1601-01-01 (FILETIME / one day, 973830) of that start (795A30). A completed repeatable quest can start
 * again once a new period began after its completion (784533).</li>
 * <li>A group quest is offered only while the quest record ex {@code qrID} holds {@code <qrKey>_Rst=} the
 * current period and lists the quest under {@code <qrKey>=} ("|"-separated, 783AE0). The server lists every
 * group quest until {@code selectCount} of them were started or completed this period, then only those.</li>
 * <li>{@code doNotRepeat} quests of a group never repeat (784487).</li>
 * </ul>
 */
public final class RecurringQuests {

    private static final long DAY_MS = 86_400_000L;
    /** Days from 1601-01-01 (FILETIME epoch, a Monday) to 1970-01-01. */
    private static final long FILETIME_EPOCH_DAYS = 134_774L;
    private static volatile Map<Integer, Group> groups;

    private RecurringQuests() {
    }

    /** One RecurringQuestGroup.img entry. */
    public static final class Group {

        public final int index;
        public final boolean weekly;
        public final int questRecord;
        public final String key;
        public final int selectCount;
        public final List<Integer> quests;
        public final Set<Integer> doNotRepeat;

        Group(int index, boolean weekly, int questRecord, String key, int selectCount, List<Integer> quests, Set<Integer> doNotRepeat) {
            this.index = index;
            this.weekly = weekly;
            this.questRecord = questRecord;
            this.key = key;
            this.selectCount = selectCount;
            this.quests = quests;
            this.doNotRepeat = doNotRepeat;
        }
    }

    /** Groups by index, loaded once; empty when the image is absent. */
    public static Map<Integer, Group> getGroups() throws IOException {
        Map<Integer, Group> current = groups;
        if (current != null) {
            return current;
        }
        synchronized (RecurringQuests.class) {
            if (groups != null) {
                return groups;
            }
            Map<Integer, Group> loaded = new LinkedHashMap<>();
            if (MapleDataProviderFactory.hasImage("Quest.wz", "RecurringQuestGroup.img")) {
                for (MapleData entry : MapleDataProviderFactory.getImage("Quest.wz", "RecurringQuestGroup.img").getChildren()) {
                    String type = MapleDataTool.getValueText(entry, "type", "");
                    int record = MapleDataTool.getValueInt(entry, "qrID", 0);
                    String key = MapleDataTool.getValueText(entry, "qrKey", "");
                    int select = MapleDataTool.getValueInt(entry, "selectCount", 0);
                    if (!("weekly".equals(type) || "daily".equals(type)) || record <= 0 || key.isEmpty() || select <= 0) {
                        continue;
                    }
                    int index = Integer.parseInt(entry.getName());
                    loaded.put(index, new Group(index, "weekly".equals(type), record, key, select, ids(entry, "list"), new LinkedHashSet<>(ids(entry, "doNotRepeat"))));
                }
            }
            groups = Collections.unmodifiableMap(loaded);
            return groups;
        }
    }

    private static List<Integer> ids(MapleData entry, String name) {
        List<Integer> result = new ArrayList<>();
        MapleData list = MapleDataTool.child(entry, name);
        if (list != null) {
            for (MapleData id : list.getChildren()) {
                result.add(Integer.parseInt(MapleDataTool.valueText(id)));
            }
        }
        return Collections.unmodifiableList(result);
    }

    /** The group a quest belongs to, or null. */
    public static Group groupOf(long questId) throws IOException {
        for (Group group : getGroups().values()) {
            if (group.quests.contains((int) questId)) {
                return group;
            }
        }
        return null;
    }

    /** Day number since 1601-01-01 UTC of the period start containing nowMs (795A30). */
    public static int period(boolean weekly, long nowMs) {
        long day = Math.floorDiv(nowMs, DAY_MS) + FILETIME_EPOCH_DAYS;
        return (int) (weekly ? day - day % 7 : day);
    }

    /** Start of the period containing nowMs, in epoch milliseconds. */
    public static long periodStart(boolean weekly, long nowMs) {
        return (period(weekly, nowMs) - FILETIME_EPOCH_DAYS) * DAY_MS;
    }

    /**
     * The repeat period of a quest: weekly (TRUE), daily (FALSE) or none (null). The group's type wins over
     * the quest's own Check; doNotRepeat quests never repeat.
     */
    public static Boolean repeat(long questId) throws IOException {
        Group group = groupOf(questId);
        if (group != null) {
            return group.doNotRepeat.contains((int) questId) ? null : group.weekly;
        }
        MapleQuest quest = MapleQuest.getInstance(questId);
        MapleData check = quest == null ? null : quest.stage("Check", false);
        if (check == null) {
            return null;
        }
        if (MapleDataTool.getValueInt(check, "weeklyRepeat", 0) == 1) {
            return Boolean.TRUE;
        }
        return MapleDataTool.getValueInt(check, "dayByDay", 0) == 1 ? Boolean.FALSE : null;
    }

    /** Whether a quest completed at completedMs can start again at nowMs: a new period, or Check/0/interval minutes later. */
    public static boolean repeatable(long questId, long completedMs, long nowMs) throws IOException {
        Boolean weekly = repeat(questId);
        if (weekly != null) {
            return completedMs < periodStart(weekly, nowMs);
        }
        MapleQuest quest = groupOf(questId) == null ? MapleQuest.getInstance(questId) : null;
        MapleData check = quest == null ? null : quest.stage("Check", false);
        int interval = check == null ? -1 : MapleDataTool.getValueInt(check, "interval", -1);
        return interval >= 0 && completedMs + interval * 60_000L <= nowMs;
    }

    /** Group quests (other than questId) started, or completed in the current period. */
    static List<Integer> used(Connection connection, long characterId, Group group, long exceptQuest, long nowMs) throws SQLException {
        List<Integer> used = new ArrayList<>();
        long start = periodStart(group.weekly, nowMs);
        try (PreparedStatement query = connection.prepareStatement("SELECT quest, status, `time` FROM queststatus WHERE characterid=? AND status IN (1,2) ORDER BY quest")) {
            query.setLong(1, characterId);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    int quest = (int) rows.getLong(1);
                    if (quest != exceptQuest && group.quests.contains(quest) && (rows.getInt(2) == 1 || rows.getLong(3) >= start)) {
                        used.add(quest);
                    }
                }
            }
        }
        return used;
    }

    /** Whether the group still has a free slot this period for questId. */
    static boolean slotFree(Connection connection, long characterId, long questId, long nowMs) throws IOException, SQLException {
        Group group = groupOf(questId);
        return group == null || used(connection, characterId, group, questId, nowMs).size() < group.selectCount;
    }

    /** The quest record ex value of a group: {@code <key>_Rst=<period>;<key>=<id>|<id>...}. */
    public static String record(Group group, List<Integer> used, long nowMs) {
        List<Integer> offered = used.size() >= group.selectCount ? used : group.quests;
        StringBuilder value = new StringBuilder(group.key).append("_Rst=").append(period(group.weekly, nowMs)).append(';').append(group.key).append('=');
        for (int i = 0; i < offered.size(); i++) {
            value.append(i == 0 ? "" : "|").append(offered.get(i));
        }
        return value.toString();
    }

    /**
     * Quest record ex values (qrID -> value) for the groups the server can serve: every start check of every
     * group quest is a supported type.
     */
    public static Map<Integer, String> records(Connection connection, long characterId, long nowMs) throws IOException, SQLException {
        Map<Integer, String> records = new LinkedHashMap<>();
        for (Group group : getGroups().values()) {
            if (supported(group)) {
                records.put(group.questRecord, record(group, used(connection, characterId, group, 0, nowMs), nowMs));
            }
        }
        return records;
    }

    private static boolean supported(Group group) throws IOException {
        for (int id : group.quests) {
            MapleQuest quest = MapleQuest.getInstance(id);
            if (quest == null) {
                return false;
            }
            for (MapleQuestRequirement requirement : quest.getRequirements(false)) {
                if (requirement.getType() == MapleQuestRequirementType.UNDEFINED) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Sends the quest record ex updates of the recurring quest groups: only the group of questId, or all groups
     * when questId is 0 (new period).
     */
    public static void sendRecords(client.MapleCharacter chr, long questId) throws Exception {
        Group group = questId == 0 ? null : groupOf(questId);
        if (questId != 0 && group == null) {
            return;
        }
        long now = System.currentTimeMillis();
        Map<Integer, String> records;
        try (Connection connection = tools.DatabaseConnection.getConnection()) {
            records = records(connection, chr.getRecord().id, now);
        }
        for (Map.Entry<Integer, String> record : records.entrySet()) {
            if (group == null || group.questRecord == record.getKey()) {
                chr.announce(ClassicQuests.questRecordExPacket(record.getKey(), record.getValue()), "local_quest_record_ex");
            }
        }
        chr.setRecurringQuestDay(period(false, now));
    }
}
