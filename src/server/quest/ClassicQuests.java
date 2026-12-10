// Credits: NagasakiGG
package server.quest;

import client.CharacterStore;
import client.MesoStore;
import client.ProgressionStore;
import client.SkillStore;
import client.StatStore;
import client.inventory.ItemStore;
import java.io.IOException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Random;
import net.SendOpcode;
import provider.MapleData;
import provider.MapleDataTool;
import server.MapleInventoryManipulator;
import tools.DatabaseConnection;
import tools.data.output.PacketWriter;
import tools.packets.QuestPackets;

/**
 * Persists native quest records for supported start and completion rules.
 */
public final class ClassicQuests {

    private ClassicQuests() {
    }

    /** A quest change that cannot be booked for a reason the client has a message for; nothing of it was written. */
    public static final class Refused extends SQLException {

        /** The QUEST_RESULT packet that names the reason. */
        public final byte[] answer;

        Refused(String reason, byte[] answer) {
            super(reason);
            this.answer = answer;
        }
    }

    public static final class Progress {

        public final long questId;
        private final long completedMs;
        /** EXP granted by this change (already multiplied by the EXP rate), 0 when none. */
        public final long experience;
        public final boolean refreshExperience;
        public final String data;
        /** Inventory slot changes of the item acts, for the INVENTORY_CHANGED packet. */
        public final List<ItemStore.Change> items;
        /** The character's meso after a money act, or -1 when this change had none. */
        public final long meso;
        /** The meso a money act added or took (0 without one), for the gain message. */
        public final long mesoGain;
        /** Items an item act gave (positive) or took (negative), as {itemId, count}, for the gain messages. */
        public final List<int[]> itemGains;
        /** Profession skill values a skill act changed, for SKILL_CHANGED. */
        public final Map<Integer, Integer> skills;
        /** The character's fame after a fame act, and the amount it added or took (0 without one). */
        public final int fame, fameGain;
        /** Updated citizenship contribution when a citizenshipContr act granted > 0 contribution. */
        public final Citizenship.ContributionResult citizenshipContribution;

        private Progress(long questId, long completedMs, long experience, String data) {
            this(questId, completedMs, experience, data, Collections.<ItemStore.Change>emptyList(), -1, 0, Collections.<int[]>emptyList(),
                    Collections.<Integer, Integer>emptyMap(), 0, 0, null);
        }

        private Progress(long questId, long completedMs, long experience, String data, List<ItemStore.Change> items, long meso, long mesoGain, List<int[]> itemGains,
                Map<Integer, Integer> skills, int fame, int fameGain, Citizenship.ContributionResult citizenshipContribution) {
            this.questId = questId;
            this.data = data;
            this.completedMs = completedMs;
            this.experience = experience;
            this.refreshExperience = experience != 0;
            this.items = items;
            this.meso = meso;
            this.mesoGain = mesoGain;
            this.itemGains = itemGains;
            this.skills = skills;
            this.fame = fame;
            this.fameGain = fameGain;
            this.citizenshipContribution = citizenshipContribution;
        }

        Progress withRewards(List<ItemStore.Change> changes, long meso, long mesoGain, List<int[]> itemGains, Map<Integer, Integer> skills,
                int fame, int fameGain, Citizenship.ContributionResult citizenshipContribution) {
            return new Progress(questId, completedMs, experience, data, Collections.unmodifiableList(new ArrayList<>(changes)), meso, mesoGain,
                    Collections.unmodifiableList(new ArrayList<>(itemGains)), Collections.unmodifiableMap(new LinkedHashMap<>(skills)),
                    fame, fameGain, citizenshipContribution);
        }

        public boolean completed() {
            return completedMs >= 0;
        }

        /** Completion time in epoch milliseconds, or -1 while active. */
        public long completedTime() {
            return completedMs;
        }

        public byte[] packet() {
            // CWvsContext GAME_MESSAGE 0x008B subtype 1 -> 142D6A830 (18.11).
            PacketWriter writer = new PacketWriter().opcode(SendOpcode.GAME_MESSAGE).u8(1).u32(questId);
            if (completed()) {
                return writer.u8(2).u64(constants.ClassicFormulas.toFileTime(completedMs)).bytes();
            }
            return writer.u8(1).text(data).bytes();
        }
    }

    /** Result of a forfeit (decline/give up) of a started quest. */
    public static final class Forfeit {

        public final boolean forfeited;
        /** The tutorial apple of quest 1002 was still held and is gone with the quest. */
        public final boolean tutorialAppleRemoved;
        /** Start items that went with the quest (Act/0 item resignRemove), and as {itemId, count} like Progress.itemGains. */
        public final List<ItemStore.Change> items;
        public final List<int[]> itemGains;

        Forfeit(boolean forfeited, boolean tutorialAppleRemoved, Restored removed) {
            this.forfeited = forfeited;
            this.tutorialAppleRemoved = tutorialAppleRemoved;
            items = removed.items;
            itemGains = removed.gains;
        }
    }

    /** Start items given back or taken away without a change of the quest's state. */
    public static final class Restored {

        public final List<ItemStore.Change> items = new ArrayList<>();
        /** {itemId, count}, as Progress.itemGains. */
        public final List<int[]> gains = new ArrayList<>();
    }

    /**
     * Quest record ex update: GAME_MESSAGE subtype 13 (142D6B8A0 -> 142D69AF0, 18.11): u32 quest record, string value;
     * stored by 2E1ABB0 -> 32FC30 into the map that CharacterData mask 16 fills.
     */
    public static byte[] questRecordExPacket(int questRecord, String value) {
        return new PacketWriter().opcode(SendOpcode.GAME_MESSAGE).u8(13).u32(questRecord).text(value).bytes();
    }

    /** Quest record message state 0 (reset/removal) with flag 0. */
    public static byte[] forfeitPacket(long questId) {
        return new PacketWriter().opcode(SendOpcode.GAME_MESSAGE).u8(1).u32(questId).u8(0).u8(0).bytes();
    }

    public static Forfeit forfeit(long characterId, long questId) throws Exception {
        return DatabaseConnection.inTransaction(connection -> forfeit(connection, characterId, questId));
    }

    /**
     * Forfeits a started (not completed) quest: its status row is deleted, which also removes its progress
     * (ON DELETE CASCADE), so the quest can be started again. Completed quests are never touched.
     * Start items marked resignRemove are taken back, as far as the character still has them.
     */
    public static Forfeit forfeit(Connection connection, long characterId, long questId) throws IOException, SQLException {
        if (isProtectedQuestRecord(questId)) {
            return new Forfeit(false, false, new Restored());
        }
        boolean apple = false;
        if (questId == ClassicRoger.QUEST) {
            ClassicRoger.lockCharacter(connection, characterId);
            apple = ClassicRoger.state(connection, characterId) == ClassicRoger.State.HAS_APPLE;
        }
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM queststatus WHERE characterid=? AND quest=? AND status=1")) {
            statement.setLong(1, characterId);
            statement.setLong(2, questId);
            boolean forfeited = statement.executeUpdate() == 1;
            Restored removed = new Restored();
            if (forfeited) {
                for (int[] item : startItems(questId, null)) {
                    int count = item[2] == 1 ? Math.min(item[1], ItemStore.count(connection, characterId, item[0])) : 0;
                    if (count > 0) {
                        removed.items.addAll(ItemStore.remove(connection, characterId, item[0], count));
                        removed.gains.add(new int[] { item[0], -count });
                    }
                }
            }
            return new Forfeit(forfeited, forfeited && apple, removed);
        }
    }

    /** The items a quest gives at its start: {itemId, count, resignRemove}; character null for every gender and job. */
    private static List<int[]> startItems(long questId, CharacterStore.Stored character) throws IOException {
        List<int[]> result = new ArrayList<>();
        MapleQuest quest = MapleQuest.getInstance(questId);
        if (quest != null) {
            for (MapleQuestAction action : quest.getActions(false)) {
                if (action.getType() == MapleQuestActionType.ITEM) {
                    result.addAll(action.getGivenItems(character));
                }
            }
        }
        return result;
    }

    /**
     * MoopleDEV restoreLostItem for the client's whole request: what is missing of the start items it names, for a quest in
     * progress. null when there is nothing to give.
     */
    public static Restored restoreLost(Connection connection, CharacterStore.Stored character, long questId, List<Integer> itemIds) throws IOException, SQLException {
        if (status(connection, character.id, questId) != 1) {
            return null;
        }
        Restored restored = new Restored();
        for (int[] item : startItems(questId, character)) {
            int missing = itemIds.contains(item[0]) ? item[1] - MapleInventoryManipulator.count(connection, character.id, item[0]) : 0;
            if (missing > 0) {
                if (character.runtime.hp <= 0) {
                    throw new Refused("Incapacitated", QuestPackets.error(QuestPackets.INCAPACITATED));
                }
                try {
                    restored.items.addAll(MapleInventoryManipulator.add(connection, character, item[0], missing));
                } catch (ItemStore.FullInventoryException full) {
                    throw new Refused(full.getMessage(), QuestPackets.inventoryFull(questId, true));
                }
                restored.gains.add(new int[] { item[0], missing });
            }
        }
        return restored.items.isEmpty() ? null : restored;
    }

    public static Progress apply(CharacterStore.Stored character, long questId, long npc, boolean complete) throws Exception {
        return DatabaseConnection.inTransaction(connection -> apply(connection, character, questId, npc, complete));
    }

    /**
     * MoopleDEV MapleQuest.canStart: whether the character may start the quest at this NPC now. The quest
     * must be startable (not active, not completed unless its period has passed), every start check must
     * pass and its start acts must be supported, as the client shows its quest bulb. A startscript is no condition.
     */
    public static boolean canStart(Connection connection, CharacterStore.Stored character, MapleQuest quest, long npc) throws IOException, SQLException {
        MapleData checks = quest.stage("Check", false);
        if (checks == null || !npcMatches(quest, false, npc)) {
            return false;
        }
        Progress current = find(connection, character.id, quest.id, 0);
        if (current != null && !(current.completed() && RecurringQuests.repeatable(quest.id, current.completedMs, System.currentTimeMillis()))) {
            return false;
        }
        for (MapleQuestAction action : quest.getActions(false)) {
            switch (action.getType()) {
                case NEXTQUEST:
                case EXP:
                case ITEM:
                case SKILL:
                case MESO:
                case FAME:
                    break;
                default:
                    return false;
            }
        }
        return requirementsMet(connection, character, quest, false, true);
    }

    /**
     * The first completion check a quest in progress does not meet, or null when it can be completed (MoopleDEV canComplete).
     * An endscript is no condition.
     */
    public static MapleQuestRequirementType missingForCompletion(Connection connection, CharacterStore.Stored character, MapleQuest quest) throws IOException, SQLException {
        for (MapleQuestRequirement requirement : quest.getRequirements(true)) {
            if (!requirement.check(connection, character, quest.id, true, true)) {
                return requirement.getType();
            }
        }
        return null;
    }

    /**
     * Whether the stage belongs to this NPC. A stage without an NPC: a selfStart quest starts anywhere, and the
     * client completes the quest at any NPC that has its lines (10309).
     */
    static boolean npcMatches(MapleQuest quest, boolean complete, long npc) {
        long required = quest.npc(complete);
        return required != 0 ? required == npc : complete ? npc != 0 : quest.isSelfStart();
    }

    /** Every Check.img entry of the stage, and for a start a free slot of its recurring group. */
    private static boolean requirementsMet(Connection connection, CharacterStore.Stored character, MapleQuest quest, boolean complete, boolean scriptAuthorized) throws IOException, SQLException {
        for (MapleQuestRequirement requirement : quest.getRequirements(complete)) {
            if (!requirement.check(connection, character, quest.id, complete, scriptAuthorized)) {
                return false;
            }
        }
        // For a start: the group's slots of this period may be taken by other group quests.
        return complete || RecurringQuests.slotFree(connection, character.id, quest.id, System.currentTimeMillis());
    }

    public static Progress apply(Connection connection, CharacterStore.Stored character, long questId, long npc, boolean complete) throws IOException, SQLException {
        return apply(connection, character, questId, npc, complete, false, -1);
    }

    /**
     * Starts or completes the quest: checks, items, meso, fame, EXP and state in the caller's transaction.
     *
     * @param scriptAuthorized the quest's script or its replacement decided; a stage with a WZ startscript or endscript needs it
     * @param selection index of the reward the player chose (Act item prop -1), -1 for none
     * @return null when a condition is not met
     * @throws Refused when meso or inventory do not allow it
     */
    static Progress apply(Connection connection, CharacterStore.Stored character, long questId, long npc, boolean complete, boolean scriptAuthorized, int selection) throws IOException, SQLException {
        MapleQuest quest = MapleQuest.getInstance(questId);
        if (quest == null) {
            return null;
        }
        if (!scriptAuthorized && !quest.script(complete).isEmpty()) {
            return null;
        }
        if (quest.stage("Check", complete) == null) {
            return null;
        }
        // A stage without an NPC can also be started by the script of another quest's NPC (e.g. 500013 after 500012).
        if (!npcMatches(quest, complete, npc) && !(scriptAuthorized && npc != 0 && quest.npc(complete) == 0)) {
            return null;
        }
        int experience = 0;
        List<MapleQuestAction.ItemEntry> items = new ArrayList<>();
        long mesoGain = 0;
        int fameGain = 0;
        MapleQuestAction.CitizenshipContribution contrAct = null;
        List<int[]> professionExp = new ArrayList<>();
        for (MapleQuestAction action : quest.getActions(complete)) {
            switch (action.getType()) {
                case NEXTQUEST:
                    break;
                case EXP:
                    experience = action.getExp();
                    if (experience <= 0) {
                        return null;
                    }
                    break;
                case ITEM:
                    List<MapleQuestAction.ItemEntry> entries = action.getItems(character, RANDOM, selection);
                    if (entries == null) {
                        return null;
                    }
                    for (MapleQuestAction.ItemEntry entry : entries) {
                        if (!MapleInventoryManipulator.isOrdinary(entry.itemId)) {
                            // No quest has a cash reward.
                            return null;
                        }
                    }
                    items.addAll(entries);
                    break;
                case SKILL:
                    List<int[]> skills = action.getProfessionExp();
                    if (skills == null) {
                        return null;
                    }
                    professionExp.addAll(skills);
                    break;
                case MESO:
                    mesoGain = action.getMeso();
                    if (mesoGain == 0) {
                        return null;
                    }
                    break;
                case FAME:
                    fameGain = action.getFame();
                    break;
                case CITIZENSHIP_CONTR:
                    contrAct = action.getCitizenshipContribution();
                    break;
                default:
                    return null;
            }
        }
        if (!requirementsMet(connection, character, quest, complete, scriptAuthorized)) {
            return null;
        }
        // IGNORE reports 0 rows for an existing record. The driver reports 1 for ON DUPLICATE KEY UPDATE without a change, so a
        // daily or weekly quest was never started again.
        String change = complete ? "UPDATE queststatus SET status=2, `time`=? WHERE characterid=? AND" + " quest=? AND status=1" : "INSERT IGNORE INTO queststatus (characterid, quest, status) VALUES (?, ?, 1)";
        boolean rewards = experience != 0 || !items.isEmpty() || mesoGain != 0 || fameGain != 0 || !professionExp.isEmpty() || contrAct != null;
        if (rewards && connection.getAutoCommit()) {
            throw new SQLException("Quest rewards require an explicit transaction");
        }
        Savepoint reward = rewards ? connection.setSavepoint() : null;
        try {
            List<ItemStore.Change> changes = new ArrayList<>();
            List<int[]> gains = new ArrayList<>();
            Map<Integer, Integer> skills = new LinkedHashMap<>();
            long meso = -1;
            int fame = 0;
            Citizenship.ContributionResult citizenshipContribution = null;
            try (PreparedStatement statement = connection.prepareStatement(change)) {
                int parameter = 1;
                if (complete) {
                    statement.setLong(parameter++, System.currentTimeMillis());
                }
                statement.setLong(parameter++, character.id);
                statement.setLong(parameter, questId);
                if (statement.executeUpdate() == 1 || (!complete && restart(connection, character.id, questId))) {
                    if (experience != 0) {
                        ProgressionStore.addExperience(connection, character.id, experience);
                    }
                    for (int[] grant : professionExp) {
                        // Learning (value 0) gives crafting level 1; then the EXP counts, capped by the character level.
                        int before = SkillStore.skillValue(connection, character.id, grant[0]);
                        int after = server.CraftingFactory.addExp(before, grant[1], character.level);
                        if (after != before) {
                            SkillStore.setSkillValue(connection, character.id, grant[0], after);
                            skills.put(grant[0], after);
                        }
                    }
                    if (mesoGain != 0) {
                        // MoopleDEV MesoAction.check: a cost needs enough meso; a gain must not overflow.
                        meso = MesoStore.gainMeso(connection, character.id, mesoGain);
                        if (meso < 0) {
                            throw new Refused("Meso", QuestPackets.error(mesoGain < 0 ? QuestPackets.NO_MESO : QuestPackets.MESO_CAP));
                        }
                    }
                    if (fameGain != 0) {
                        fame = StatStore.gainFame(connection, character.id, fameGain);
                    }
                    if (contrAct != null) {
                        Citizenship.State citState = Citizenship.loadAccount(connection, character.accountId);
                        int activeGrade = citState.isActiveTown(contrAct.town) ? citState.grade(contrAct.town) : 0;
                        int amount = Math.max(0, contrAct.amount(activeGrade));
                        if (amount > 0) {
                            citizenshipContribution = Citizenship.addContribution(
                                    connection, character.id, character.accountId, contrAct.town, amount, System.currentTimeMillis());
                        }
                    }
                    // MoopleDEV ItemAction: take the negative counts first, then give. Nothing of this quest
                    // change stays when the character lacks an item or has no room.
                    for (MapleQuestAction.ItemEntry entry : items) {
                        if (entry.count < 0) {
                            List<ItemStore.Change> taken = MapleInventoryManipulator.remove(connection, character.id, entry.itemId, -entry.count);
                            if (taken == null) {
                                // Worn equipment counts for the check, but is not taken off.
                                boolean worn = MapleInventoryManipulator.count(connection, character.id, entry.itemId) >= -entry.count;
                                throw new Refused("Item " + entry.itemId, QuestPackets.error(worn ? QuestPackets.WORN : QuestPackets.FAILED));
                            }
                            changes.addAll(taken);
                            gains.add(new int[] { entry.itemId, entry.count });
                        }
                    }
                    for (MapleQuestAction.ItemEntry entry : items) {
                        if (entry.count > 0) {
                            if (character.runtime.hp <= 0) {
                                throw new Refused("Incapacitated", QuestPackets.error(QuestPackets.INCAPACITATED));
                            }
                            try {
                                changes.addAll(MapleInventoryManipulator.add(connection, character, entry.itemId, entry.count));
                                gains.add(new int[] { entry.itemId, entry.count });
                            } catch (ItemStore.FullInventoryException full) {
                                throw new Refused(full.getMessage(), QuestPackets.inventoryFull(questId, !complete));
                            }
                        }
                    }
                }
            }
            Progress progress = find(connection, character.id, questId, experience);
            if (reward != null) {
                connection.releaseSavepoint(reward);
            }
            return progress == null ? null : progress.withRewards(changes, meso, meso >= 0 ? mesoGain : 0, gains, skills, fame, fameGain, citizenshipContribution);
        } catch (IOException | SQLException | RuntimeException failure) {
            if (reward != null) {
                try {
                    connection.rollback(reward);
                } catch (SQLException rollback) {
                    failure.addSuppressed(rollback);
                }
                try {
                    connection.releaseSavepoint(reward);
                } catch (SQLException release) {
                    failure.addSuppressed(release);
                }
            }
            throw failure;
        }
    }

    private static final Random RANDOM = new SecureRandom();

    /**
     * Starts a completed daily or weekly quest again once its period has passed (RecurringQuests): the
     * record becomes active with a new start and no monster progress.
     */
    private static boolean restart(Connection connection, long characterId, long questId) throws IOException, SQLException {
        Progress current = find(connection, characterId, questId, 0);
        if (current == null || !current.completed() || !RecurringQuests.repeatable(questId, current.completedMs, System.currentTimeMillis())) {
            return false;
        }
        try (PreparedStatement clear = connection.prepareStatement("DELETE r FROM questprogress r JOIN queststatus q ON q.queststatusid=r.queststatusid WHERE q.characterid=? AND q.quest=? AND q.status=2 AND r.progressid<>" + SCRIPT_PROGRESS)) {
            clear.setLong(1, characterId);
            clear.setLong(2, questId);
            clear.executeUpdate();
        }
        try (PreparedStatement update = connection.prepareStatement("UPDATE queststatus SET status=1, `time`=0, started=CURRENT_TIMESTAMP(3) WHERE characterid=? AND quest=? AND status=2")) {
            update.setLong(1, characterId);
            update.setLong(2, questId);
            return update.executeUpdate() == 1;
        }
    }

    /**
     * The status the start paths use: 0 (startable) also for a completed daily or weekly quest whose
     * period has passed, else as {@link #status}.
     */
    public static int startStatus(long characterId, long questId) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection()) {
            Progress current = find(connection, characterId, questId, 0);
            if (current == null) {
                return 0;
            }
            if (current.completed()) {
                return RecurringQuests.repeatable(questId, current.completedMs, System.currentTimeMillis()) ? 0 : 2;
            }
            return 1;
        }
    }

    /** questprogress ID of a quest script's own value; kill counts use the monster ID. It survives a daily restart. */
    private static final int SCRIPT_PROGRESS = 0;

    /** MoopleDEV getProgress(0) for a quest script: the value it stored for this started or completed quest, or "". */
    public static String scriptProgress(long characterId, long questId) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection();
            PreparedStatement query = connection.prepareStatement("SELECT r.progress FROM questprogress r JOIN queststatus q ON q.queststatusid=r.queststatusid"
                + " WHERE q.characterid=? AND q.quest=? AND r.progressid=" + SCRIPT_PROGRESS)) {
            query.setLong(1, characterId);
            query.setLong(2, questId);
            try (ResultSet row = query.executeQuery()) {
                return row.next() ? row.getString(1) : "";
            }
        }
    }

    /** MoopleDEV setProgress(0, value); false when the character never started the quest. */
    public static boolean setScriptProgress(long characterId, long questId, String value) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection();
            PreparedStatement update = connection.prepareStatement("INSERT INTO questprogress(queststatusid,progressid,progress)"
                + " SELECT queststatusid," + SCRIPT_PROGRESS + ",? FROM queststatus WHERE characterid=? AND quest=? ON DUPLICATE KEY UPDATE progress=VALUES(progress)")) {
            update.setString(1, value);
            update.setLong(2, characterId);
            update.setLong(3, questId);
            return update.executeUpdate() > 0;
        }
    }

    /** Protected Quest-Info-Record (customData) ID for HPQ daily clears; absent from Quest.wz. */
    public static final long HPQ_DAILY_QUEST_ID = 99001L;

    /** Server-only Quest-Info-Record IDs that clients must never create, start, complete, forfeit, or overwrite. */
    public static boolean isProtectedQuestRecord(long questId) {
        return questId == HPQ_DAILY_QUEST_ID || questId == Citizenship.RECORD_ID;
    }

    /** Formats UTC calendar date + count as Nexon/MoopleDEV customData, e.g. "date=20261207;count=2". */
    public static String customData(long nowMs, int count) {
        return "date=" + utcDate(nowMs) + ";count=" + Math.max(0, count);
    }

    private static String utcDate(long nowMs) {
        return Instant.ofEpochMilli(nowMs).atOffset(ZoneOffset.UTC).toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE);
    }

    public static byte[] questInfoPacket(long questId, String customData) {
        return new Progress(questId, -1, 0, customData == null ? "" : customData).packet();
    }

    /** Daily counter stored as customData in active Quest-Info-Record (status=1, progressid=0). */
    public static int dailyCount(long characterId, long questId, long nowMs) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return dailyCount(connection, characterId, questId, nowMs);
        }
    }

    static int dailyCount(Connection connection, long characterId, long questId, long nowMs) throws SQLException {
        String today = utcDate(nowMs);
        try (PreparedStatement query = connection.prepareStatement("SELECT r.progress FROM questprogress r JOIN queststatus q ON q.queststatusid=r.queststatusid"
                + " WHERE q.characterid=? AND q.quest=? AND q.status=1 AND r.progressid=" + SCRIPT_PROGRESS)) {
            query.setLong(1, characterId);
            query.setLong(2, questId);
            try (ResultSet row = query.executeQuery()) {
                if (!row.next()) {
                    return 0;
                }
                return parseDailyCount(row.getString(1), today);
            }
        }
    }

    private static int parseDailyCount(String raw, String today) {
        if (raw == null || raw.isEmpty()) {
            return 0;
        }
        String storedDate = null;
        int count = 0;
        for (String part : raw.split(";")) {
            if (part.startsWith("date=")) {
                storedDate = part.substring("date=".length());
            } else if (part.startsWith("count=")) {
                try {
                    count = Integer.parseInt(part.substring("count=".length()));
                } catch (NumberFormatException ignored) {
                    return 0;
                }
            }
        }
        return today.equals(storedDate) && count > 0 ? count : 0;
    }

    /** Increments today's daily Quest-Info-Record counter (status=1, progressid=0) and returns the new count. */
    public static int incrementDailyCount(long characterId, long questId, long nowMs) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return incrementDailyCount(connection, characterId, questId, nowMs);
        }
    }

    static int incrementDailyCount(Connection connection, long characterId, long questId, long nowMs) throws SQLException {
        int next = dailyCount(connection, characterId, questId, nowMs) + 1;
        String value = customData(nowMs, next);
        try (PreparedStatement ensureStatus = connection.prepareStatement(
                "INSERT INTO queststatus(characterid,quest,status,`time`,forfeited) VALUES (?,?,1,0,0) ON DUPLICATE KEY UPDATE status=1")) {
            ensureStatus.setLong(1, characterId);
            ensureStatus.setLong(2, questId);
            ensureStatus.executeUpdate();
        }
        try (PreparedStatement update = connection.prepareStatement("INSERT INTO questprogress(queststatusid,progressid,progress)"
                + " SELECT queststatusid," + SCRIPT_PROGRESS + ",? FROM queststatus WHERE characterid=? AND quest=? ON DUPLICATE KEY UPDATE progress=VALUES(progress)")) {
            update.setString(1, value);
            update.setLong(2, characterId);
            update.setLong(3, questId);
            update.executeUpdate();
        }
        return next;
    }

    public static List<Progress> records(long characterId) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return records(connection, characterId);
        }
    }

    public static List<Progress> records(Connection connection, long characterId) throws SQLException {
        List<Progress> quests = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("SELECT quest, CASE WHEN status=2 THEN `time` ELSE NULL END, queststatusid FROM" + " queststatus WHERE characterid=? AND status IN (1,2) AND quest<>" + Citizenship.RECORD_ID + " ORDER BY" + " quest")) {
            statement.setLong(1, characterId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    quests.add(read(rows, 0));
                }
            }
        }
        return quests;
    }

    static boolean prerequisitesMet(Connection connection, long characterId, MapleData check) throws SQLException {
        for (MapleData entry : check.getChildren()) {
            int questId = MapleDataTool.getValueInt(entry, "id", 0);
            int required = MapleDataTool.getValueInt(entry, "state", -1);
            if (questId <= 0 || required < 0 || required > 2) {
                return false;
            }
            if (status(connection, characterId, questId) != required) {
                return false;
            }
        }
        return true;
    }

    public static int status(long characterId, long questId) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return status(connection, characterId, questId);
        }
    }

    static int status(Connection connection, long characterId, long questId) throws SQLException {
        Progress progress = find(connection, characterId, questId, 0);
        return progress == null ? 0 : progress.completed() ? 2 : 1;
    }

    private static Progress find(Connection connection, long characterId, long questId, long experience) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT quest, CASE WHEN status=2 THEN `time` ELSE NULL END, queststatusid FROM" + " queststatus WHERE characterid=? AND quest=? AND status IN (1,2)")) {
            statement.setLong(1, characterId);
            statement.setLong(2, questId);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? read(row, experience) : null;
            }
        }
    }

    private static Progress read(ResultSet row, long experience) throws SQLException {
        long questId = row.getLong(1);
        long completedMs = row.getLong(2);
        boolean completed = !row.wasNull();
        String data = "";
        if (!completed) {
            Connection connection = row.getStatement().getConnection();
            long statusId = row.getLong(3);
            data = isProtectedQuestRecord(questId) ? scriptProgressByStatus(connection, statusId) : monsterData(connection, statusId, questId);
        }
        return new Progress(questId, completed ? completedMs : -1, experience, data);
    }

    private static String scriptProgressByStatus(Connection connection, long statusId) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("SELECT progress FROM questprogress WHERE queststatusid=? AND progressid=" + SCRIPT_PROGRESS)) {
            query.setLong(1, statusId);
            try (ResultSet row = query.executeQuery()) {
                return row.next() ? row.getString(1) : "";
            }
        }
    }

    /** Counts only monsters explicitly required by active WZ quests. Caller owns the transaction. */
    public static List<Progress> monsterKilled(Connection connection, long characterId, int templateId) throws SQLException {
        if (connection.getAutoCommit() || templateId <= 0) {
            throw new IllegalArgumentException("Monster quest progress requires a transaction and template ID");
        }
        Map<Long, Long> active = new LinkedHashMap<>();
        try (PreparedStatement query = connection.prepareStatement("SELECT queststatusid,quest FROM queststatus WHERE characterid=? AND status=1 ORDER BY queststatusid FOR UPDATE")) {
            query.setLong(1, characterId);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) active.put(rows.getLong(1), rows.getLong(2));
            }
        }
        List<Progress> changed = new ArrayList<>();
        for (Map.Entry<Long, Long> quest : active.entrySet()) {
            Map<Integer, Integer> required = monsterRequirements(quest.getValue());
            Integer maximum = required.get(templateId);
            if (maximum == null) continue;
            int count = monsterCount(connection, quest.getKey(), templateId);
            if (count >= maximum) continue;
            try (PreparedStatement update = connection.prepareStatement("INSERT INTO questprogress(queststatusid,progressid,progress) VALUES (?,?,?) ON DUPLICATE KEY UPDATE progress=VALUES(progress)")) {
                update.setLong(1, quest.getKey());
                update.setInt(2, templateId);
                update.setString(3, String.valueOf(count + 1));
                update.executeUpdate();
            }
            changed.add(new Progress(quest.getValue(), -1, 0, monsterData(connection, quest.getKey(), quest.getValue())));
        }
        return changed;
    }

    private static Map<Integer, Integer> monsterRequirements(long questId) throws SQLException {
        Map<Integer, Integer> requirements = new LinkedHashMap<>();
        try {
            MapleQuest quest = MapleQuest.getInstance(questId);
            MapleData checks = quest == null ? null : quest.stage("Check", true);
            MapleData monsters = checks == null ? null : MapleDataTool.child(checks, "mob");
            if (monsters == null) return requirements;
            for (MapleData monster : monsters.getChildren()) {
                int id = MapleDataTool.getValueInt(monster, "id", 0);
                int count = MapleDataTool.getValueInt(monster, "count", 0);
                if (id <= 0 || count < 1 || count > 999 || requirements.put(id, count) != null) {
                    throw new SQLException("Unsupported WZ monster quest requirement");
                }
            }
        } catch (IOException | IllegalArgumentException invalid) {
            throw new SQLException("Cannot load WZ monster quest requirements", invalid);
        }
        return requirements;
    }

    private static int monsterCount(Connection connection, long statusId, int templateId) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("SELECT progress FROM questprogress WHERE queststatusid=? AND progressid=?")) {
            query.setLong(1, statusId);
            query.setInt(2, templateId);
            try (ResultSet row = query.executeQuery()) {
                if (!row.next()) return 0;
                try {
                    int count = Integer.parseInt(row.getString(1));
                    if (count >= 0 && count <= 999) return count;
                } catch (NumberFormatException invalid) {
                    throw new SQLException("Invalid persisted monster quest count", invalid);
                }
                throw new SQLException("Monster quest count outside supported range");
            }
        }
    }

    private static String monsterData(Connection connection, long statusId, long questId) throws SQLException {
        StringBuilder data = new StringBuilder();
        for (Map.Entry<Integer, Integer> monster : monsterRequirements(questId).entrySet()) {
            int count = Math.min(monsterCount(connection, statusId, monster.getKey()), monster.getValue());
            data.append(String.format(Locale.ROOT, "%03d", count));
        }
        return data.toString();
    }

    static boolean monstersComplete(Connection connection, long characterId, long questId) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("SELECT queststatusid FROM queststatus WHERE characterid=? AND quest=? AND status=1 FOR UPDATE")) {
            query.setLong(1, characterId);
            query.setLong(2, questId);
            try (ResultSet row = query.executeQuery()) {
                if (!row.next()) return false;
                long statusId = row.getLong(1);
                for (Map.Entry<Integer, Integer> monster : monsterRequirements(questId).entrySet()) {
                    if (monsterCount(connection, statusId, monster.getKey()) < monster.getValue()) return false;
                }
                return true;
            }
        }
    }

}
