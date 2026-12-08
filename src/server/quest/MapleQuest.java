// Credits: NagasakiGG
package server.quest;

import tools.packets.StatPackets;
import tools.packets.InventoryPackets;
import tools.packets.QuestPackets;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import provider.MapleData;
import provider.MapleDataTool;
import provider.wz.MapleDataType;
import provider.MapleDataProviderFactory;

/**
 * Shared WZ quest content. Values and dialogue are read from the exported assets.
 */
public final class MapleQuest {

    private static volatile Map<Long, MapleQuest> catalog;
    public final long id;
    private final MapleData root;

    private MapleQuest(long id, MapleData root) {
        this.id = id;
        this.root = root;
    }

    /** The quest from Quest.wz/QuestData, or null when there is none (MoopleDEV creates an empty quest). */
    public static MapleQuest getInstance(long id) throws IOException {
        if (id < 1 || id > 0xffffffffL) {
            return null;
        }
        return getAll().get(id);
    }

    /** Every quest, loaded once. */
    public static Map<Long, MapleQuest> getAll() throws IOException {
        Map<Long, MapleQuest> current = catalog;
        if (current != null) {
            return current;
        }
        synchronized (MapleQuest.class) {
            if (catalog != null) {
                return catalog;
            }
            Map<Long, MapleQuest> loaded = new TreeMap<>();
            for (String fileName : MapleDataProviderFactory.listImages("Quest.wz", "QuestData")) {
                if (fileName.matches("[0-9]+\\.img")) {
                    long id = Long.parseLong(fileName.substring(0, fileName.indexOf('.')));
                    loaded.put(id, new MapleQuest(id, MapleDataProviderFactory.getImage("Quest.wz", "QuestData/" + id + ".img")));
                }
            }
            catalog = Collections.unmodifiableMap(loaded);
            return catalog;
        }
    }

    /**
     * QuestInfo/autoStart: the client offers the quest itself (the quest bulb over the character) and
     * starts it from anywhere, so its start NPC need not be on the map (MoopleDEV isNpcNearby).
     */
    public boolean isAutoStart() {
        return "1".equals(text("QuestInfo/autoStart"));
    }

    /** QuestInfo/selfStart: the character starts the quest alone, e.g. the job quests from level 30. */
    public boolean isSelfStart() {
        return "1".equals(text("QuestInfo/selfStart"));
    }

    /** Whether now is inside the start and end dates of Check/0; true without dates. */
    public boolean isInPeriod() throws IOException {
        for (MapleQuestRequirement requirement : getRequirements(false)) {
            if (!requirement.inPeriod()) {
                return false;
            }
        }
        return true;
    }

    public String name() {
        return text("QuestInfo/name");
    }

    public String summary(int state) {
        if (state < 0 || state > 2) {
            throw new IllegalArgumentException("Invalid quest state");
        }
        return text("QuestInfo/" + state);
    }

    public long npc(boolean complete) {
        MapleData stage = stage("Check", complete);
        return stage == null ? 0 : MapleDataTool.getValueInt(stage, "npc", 0);
    }

    public String script(boolean complete) {
        return text("Check/" + (complete ? "1/endscript" : "0/startscript"));
    }

    public String dialogue(boolean complete, String branch) {
        if (!branch.matches("(?:[A-Za-z0-9_-]+(?:/[A-Za-z0-9_-]+)*)?")) {
            throw new IllegalArgumentException("Invalid dialogue branch");
        }
        MapleData node = node("Say/" + (complete ? "1" : "0") + (branch.isEmpty() ? "" : "/" + branch));
        if (node == null) {
            return "";
        }
        if (node.getType() == MapleDataType.STRING) {
            return MapleDataTool.valueText(node);
        }
        StringBuilder lines = new StringBuilder();
        for (MapleData child : node.getChildren()) {
            if (child.getType() != MapleDataType.STRING) {
                continue;
            }
            if (lines.length() > 0) {
                lines.append("\r\n\r\n");
            }
            lines.append(MapleDataTool.valueText(child));
        }
        return lines.toString();
    }

    /**
     * The lines of a Say.img stage or branch in order (stage 0 = start, 1 = completion), one dialogue page
     * each, as the client's quest conversation shows them.
     */
    public List<String> dialogueLines(boolean complete, String branch) {
        if (!branch.matches("(?:[A-Za-z0-9_-]+(?:/[A-Za-z0-9_-]+)*)?")) {
            throw new IllegalArgumentException("Invalid dialogue branch");
        }
        MapleData node = node("Say/" + (complete ? "1" : "0") + (branch.isEmpty() ? "" : "/" + branch));
        List<String> lines = new ArrayList<>();
        if (node == null) {
            return lines;
        }
        if (node.getType() == MapleDataType.STRING) {
            lines.add(MapleDataTool.valueText(node));
            return lines;
        }
        java.util.TreeMap<Integer, String> numbered = new java.util.TreeMap<>();
        for (MapleData child : node.getChildren()) {
            if (child.getType() == MapleDataType.STRING && child.getName().matches("[0-9]{1,4}")) {
                numbered.put(Integer.parseInt(child.getName()), MapleDataTool.valueText(child));
            }
        }
        lines.addAll(numbered.values());
        return lines;
    }

    /** Whether a Say.img stage has its own branch (yes, no, stop). */
    public boolean hasDialogueBranch(boolean complete, String branch) {
        return node("Say/" + (complete ? "1" : "0") + "/" + branch) != null;
    }

    public String text(String path) {
        MapleData node = node(path);
        return node == null ? "" : MapleDataTool.valueText(node);
    }

    private MapleData node(String path) {
        MapleData node = root;
        for (String part : path.split("/")) {
            node = MapleDataTool.child(node, part);
            if (node == null) {
                return null;
            }
        }
        return node;
    }

    /**
     * MoopleDEV canStart(chr, npcid): the start checks of Check.img/0 (NPC, level, job, prerequisite
     * quests, event period, ...) and the quest's status; what the client's quest bulb shows. A startscript does not count.
     */
    public boolean canStart(client.MapleCharacter chr, int npcid) throws Exception {
        try (java.sql.Connection connection = tools.DatabaseConnection.getConnection()) {
            return ClassicQuests.canStart(connection, chr.getRecord(), this, npcid);
        }
    }

    /** Whether the quest is in progress and ends at this NPC; its demands may still be open. */
    public boolean canEnd(client.MapleCharacter chr, int npcid) throws Exception {
        return ClassicQuests.npcMatches(this, true, npcid) && ClassicQuests.status(chr.getRecord().id, id) == 1;
    }

    /** The "stop" lines for the first open demand of a quest in progress; null when it can be completed. */
    public List<String> openDemand(client.MapleCharacter chr) throws Exception {
        MapleQuestRequirementType missing;
        try (java.sql.Connection connection = tools.DatabaseConnection.getConnection()) {
            missing = ClassicQuests.missingForCompletion(connection, chr.getRecord(), this);
        }
        if (missing == null) {
            return null;
        }
        String own = missing == MapleQuestRequirementType.LVMIN ? "level" : missing.name().toLowerCase(java.util.Locale.ROOT);
        for (String branch : new String[] { "stop/" + own, "stop/default", "stop" }) {
            List<String> lines = dialogueLines(true, branch);
            if (!lines.isEmpty()) {
                return lines;
            }
        }
        return Collections.singletonList(summary(1).isEmpty() ? name() : summary(1));
    }

    /**
     * Whether a quest stage may be handled with this NPC: no NPC, an NPC on the current map, or the start
     * NPC of an autoStart or selfStart quest, which the client starts remotely from the quest bulb over the
     * character (MoopleDEV QuestActionHandler isNpcNearby).
     */
    public static boolean isNpcNearby(client.MapleCharacter chr, long questId, int npc, boolean complete) throws IOException {
        if (npc == 0 || chr.getClient().getGameSession().npcOnMap(npc)) {
            return true;
        }
        MapleQuest quest = complete ? null : getInstance(questId);
        return quest != null && (quest.isAutoStart() || quest.isSelfStart()) && quest.npc(false) == npc;
    }

    /**
     * Starts or completes the quest after its dialogue (MoopleDEV start/complete) and tells the client the result: after
     * success the client shows the quest's "yes" lines and opens the next quest, otherwise it names the reason.
     *
     * @param scripted the stage has a startscript or endscript and its server dialogue ran
     * @param selection index of the reward the player chose, -1 for none
     */
    public static boolean confirm(client.MapleCharacter chr, long questId, int npc, boolean complete, boolean scripted, int selection) throws Exception {
        byte[] answer = QuestPackets.error(QuestPackets.FAILED);
        try {
            if (commit(chr, questId, npc, complete, scripted, selection)) {
                return true;
            }
        } catch (ClassicQuests.Refused refused) {
            answer = refused.answer;
        }
        chr.announce(answer, "local_quest_refused");
        return false;
    }

    /** MoopleDEV forceStart/forceComplete of a script: as confirm, but the script itself answers a refusal. */
    public static boolean commit(client.MapleCharacter chr, long questId, int npc, boolean complete) throws Exception {
        try {
            return commit(chr, questId, npc, complete, true, -1);
        } catch (ClassicQuests.Refused refused) {
            return false;
        }
    }

    private static boolean commit(client.MapleCharacter chr, long questId, int npc, boolean complete, boolean scriptAuthorized, int selection) throws Exception {
        if (ClassicQuests.isProtectedQuestRecord(questId)) {
            return false;
        }
        net.server.channel.ClassicGameSession session = chr.getClient().getGameSession();
        synchronized (session) {
            if (session.isInCashShop() || !isNpcNearby(chr, questId, npc, complete)) {
                return false;
            }
            int status = ClassicQuests.startStatus(chr.getRecord().id, questId);
            if (complete ? status != 1 : status != 0) {
                return false;
            }
            if (!apply(chr, questId, npc, complete, scriptAuthorized, selection)) {
                return false;
            }
            chr.announce(QuestPackets.success(questId, npc, complete ? nextQuest(chr, questId, npc) : 0), "local_quest_result");
            return true;
        }
    }

    /** Act/1/nextQuest when the character can start it right here, else 0: the client opens it without a check of its own. */
    private static long nextQuest(client.MapleCharacter chr, long questId, int npc) throws Exception {
        MapleData act = getInstance(questId).stage("Act", true);
        MapleQuest next = getInstance(act == null ? 0 : MapleDataTool.getValueInt(act, "nextQuest", 0));
        return next != null && next.canStart(chr, npc) ? next.id : 0;
    }

    private static boolean apply(client.MapleCharacter chr, long questId, long npc, boolean complete, boolean scriptAuthorized, int selection) throws Exception {
        if (!complete) {
            QuestTransactions.Start start = QuestTransactions.start(chr.getRecord(), questId, npc, scriptAuthorized);
            if (start == null) {
                return false;
            }
            if (start.tutorialAppleGranted) {
                chr.reloadRecord();
                chr.announce(StatPackets.currentHp(start.tutorialHp), "local_roger_tutorial_hp");
                chr.announce(InventoryPackets.rogerInventory(true), "local_roger_apple_grant");
            }
            server.MapleInventoryManipulator.announceChanges(chr.getClient(), start.progress.items);
            sendRewardMessages(chr, start.progress);
            chr.announce(start.progress.packet(), "local_quest_started");
            RecurringQuests.sendRecords(chr, questId);
            return true;
        }
        int previousLevel = chr.getRecord().runtime.level;
        ClassicQuests.Progress quest = QuestTransactions.complete(chr.getRecord(), questId, npc, scriptAuthorized, selection);
        if (quest == null) {
            return false;
        }
        if (questId == ClassicRoger.QUEST && quest.completed()) {
            chr.announce(StatPackets.currentHp(chr.reloadHp()), "local_roger_complete_hp");
        }
        if (quest.refreshExperience) {
            chr.reloadRecord();
            chr.announce(StatPackets.experienceProgress(chr.getRecord().runtime, chr.getRecord().runtime.level > previousLevel), "local_quest_experience");
            // MoopleDEV gainExp(exp, show=true): the EXP gain notice, as for monster EXP.
            chr.announce(StatPackets.experienceGained(quest.experience), "local_quest_experience_notice");
        }
        server.MapleInventoryManipulator.announceChanges(chr.getClient(), quest.items);
        sendRewardMessages(chr, quest);
        chr.announce(quest.packet(), quest.completed() ? "local_quest_completed" : "local_quest_started");
        RecurringQuests.sendRecords(chr, questId);
        return true;
    }

    private static void sendItemMessages(client.MapleCharacter chr, List<int[]> gains) throws IOException {
        for (int[] gain : gains) {
            chr.announce(StatPackets.itemGained(gain[0], gain[1]), "local_quest_item_notice");
        }
    }

    /** Stat updates and the MoopleDEV gain messages of a quest's money, fame, item and skill acts. */
    private static void sendRewardMessages(client.MapleCharacter chr, ClassicQuests.Progress quest) throws Exception {
        if (quest.meso >= 0) {
            chr.announce(StatPackets.meso(quest.meso, false), "local_quest_meso");
            chr.announce(StatPackets.mesoReward(quest.mesoGain), "local_quest_meso_notice");
        }
        if (quest.fameGain != 0) {
            chr.reloadRecord();
            chr.announce(StatPackets.fame(quest.fame), "local_quest_fame");
            chr.announce(StatPackets.fameGained(quest.fameGain), "local_quest_fame_notice");
        }
        sendItemMessages(chr, quest.itemGains);
        if (!quest.skills.isEmpty()) {
            // A newly learned profession makes the client create and refresh its crafting journal (2E189C0).
            chr.announce(StatPackets.skillUpdates(quest.skills), "local_quest_profession");
        }
        if (quest.citizenshipContribution != null && quest.citizenshipContribution.gained > 0) {
            chr.announce(ClassicQuests.questRecordExPacket(
                    (int) Citizenship.RECORD_ID, quest.citizenshipContribution.state.format()), "local_quest_record_ex");
            chr.announce(StatPackets.citizenshipContributionGain(
                    quest.citizenshipContribution.town, quest.citizenshipContribution.gained), "local_citizenship_contr");
        }
    }

    /** MoopleDEV forfeit: gives up a started quest (also the client's "decline"); a completed or unknown quest is left alone. */
    public static boolean forfeit(client.MapleCharacter chr, long questId) throws Exception {
        net.server.channel.ClassicGameSession session = chr.getClient().getGameSession();
        synchronized (session) {
            if (session.isInCashShop()) {
                return false;
            }
            ClassicQuests.Forfeit result = ClassicQuests.forfeit(chr.getRecord().id, questId);
            if (result.forfeited) {
                chr.announce(ClassicQuests.forfeitPacket(questId), "local_quest_forfeited");
                if (result.tutorialAppleRemoved) {
                    chr.announce(InventoryPackets.rogerInventory(false), "local_roger_apple_forfeited");
                }
                server.MapleInventoryManipulator.announceChanges(chr.getClient(), result.items);
                sendItemMessages(chr, result.itemGains);
            }
            return true;
        }
    }

    /**
     * MoopleDEV restoreLostItem: the client showed the quest's "lost" lines and asks for the start items the character no
     * longer has. The NPC is not part of the request, so one of the quest's NPCs must be on the map.
     */
    public static boolean restoreLostItems(client.MapleCharacter chr, long questId, List<Integer> itemIds) throws Exception {
        net.server.channel.ClassicGameSession session = chr.getClient().getGameSession();
        MapleQuest quest = getInstance(questId);
        synchronized (session) {
            if (quest == null || session.isInCashShop() || !session.npcOnMap((int) quest.npc(true)) && !session.npcOnMap((int) quest.npc(false))) {
                return false;
            }
            ClassicQuests.Restored restored;
            try {
                restored = tools.DatabaseConnection.inTransaction(
                        connection -> ClassicQuests.restoreLost(connection, chr.getRecord(), questId, itemIds));
            } catch (ClassicQuests.Refused refused) {
                chr.announce(refused.answer, "local_quest_refused");
                return true;
            }
            if (restored == null) {
                return false;
            }
            server.MapleInventoryManipulator.announceChanges(chr.getClient(), restored.items);
            sendItemMessages(chr, restored.gains);
            return true;
        }
    }

    /** Check.img entries of the start (false) or completion (true) stage, in WZ order. */
    public java.util.List<MapleQuestRequirement> getRequirements(boolean complete) {
        java.util.List<MapleQuestRequirement> result = new ArrayList<>();
        MapleData stage = stage("Check", complete);
        if (stage != null) {
            for (MapleData entry : stage.getChildren()) {
                result.add(new MapleQuestRequirement(entry));
            }
        }
        return result;
    }

    /** Act.img entries of the start (false) or completion (true) stage, in WZ order. */
    public java.util.List<MapleQuestAction> getActions(boolean complete) {
        java.util.List<MapleQuestAction> result = new ArrayList<>();
        MapleData stage = stage("Act", complete);
        if (stage != null) {
            for (MapleData entry : stage.getChildren()) {
                result.add(new MapleQuestAction(entry));
            }
        }
        return result;
    }

    MapleData stage(String group, boolean complete) {
        return node(group + "/" + (complete ? "1" : "0"));
    }
}
