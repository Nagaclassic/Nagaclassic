// Credits: NagasakiGG
package tools.test;

import static tools.test.Reflect.t;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Quest start, completion, failed requirement and forfeit through the real quest code, with the JDBC
 * fixture (FakeJdbc) instead of a database and the WZ fixtures instead of data/.
 */
final class QuestDbCases {

    private static final String QUESTS = "server.quest.ClassicQuests";

    private QuestDbCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("quest.db.start", () -> WzCases.withFixtures(() -> apply(1000L, 2100L, false,
                new FakeJdbc().updates("INSERT IGNORE INTO queststatus", 1)
                              .rows("SELECT quest, CASE", new Object[] { 1000L, null, 5L })
                              .rows("FROM questprogress", new Object[] { 2L }))));
        c.put("quest.db.complete", () -> WzCases.withFixtures(() -> apply(1003L, 2101L, true,
                new FakeJdbc().updates("UPDATE queststatus SET status=2", 1)
                              .rows("SELECT quest, CASE", new Object[] { 1003L, 1700000000000L, 6L }))));
        c.put("quest.db.requirementFails", () -> WzCases.withFixtures(() -> apply(1001L, 9999L, false, new FakeJdbc())));
        c.put("quest.db.forfeit", () -> forfeit(1000L, new FakeJdbc().updates("DELETE FROM queststatus", 1)));
        c.put("quest.db.forfeitRogerWithApple", () -> forfeit(1002L, new FakeJdbc().updates("DELETE FROM queststatus", 1)
                .rows("SELECT id FROM characters", new Object[] { 42L })
                .rows("SELECT r.progress", new Object[] { "0" })));
        c.put("quest.db.forfeitNotActive", () -> forfeit(1000L, new FakeJdbc().updates("DELETE FROM queststatus", 0)));
        c.put("quest.db.jobRequirement", () -> WzCases.withFixtures(QuestDbCases::jobRequirement));
        c.put("quest.db.secondJob", () -> WzCases.withFixtures(QuestDbCases::secondJob));
        c.put("quest.db.rewards", () -> WzCases.withFixtures(QuestDbCases::rewards));
        c.put("quest.resultPackets", QuestDbCases::resultPackets);
        c.put("quest.resultPackets.classic", QuestDbCases::resultPacketsClassic);
        c.put("quest.db.jobEx", QuestDbCases::jobEx);
        c.put("quest.db.errorPaths", () -> WzCases.withFixtures(QuestDbCases::errorPaths));
        c.put("quest.dialogue.pages", () -> WzCases.withFixtures(QuestDbCases::dialoguePages));
    }

    /** Say.img pages of fixture 1000: start lines, yes/no branches, completion stop branch. */
    private static byte[] dialoguePages() throws Exception {
        Object quest = Reflect.call("server.quest.MapleQuest", "getInstance", t(long.class), 1000L);
        java.lang.reflect.Method lines = quest.getClass().getMethod("dialogueLines", boolean.class, String.class);
        java.lang.reflect.Method branch = quest.getClass().getMethod("hasDialogueBranch", boolean.class, String.class);
        StringBuilder out = new StringBuilder();
        for (Object[] page : new Object[][] { { false, "" }, { false, "yes" }, { false, "no" }, { true, "" }, { true, "stop/npc" } }) {
            out.append(page[0]).append('/').append(page[1]).append('=').append(lines.invoke(quest, page[0], page[1])).append('\n');
        }
        out.append("completeChoice=").append(branch.invoke(quest, true, "yes")).append(',').append(branch.invoke(quest, true, "no")).append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Fixture 1001 starts only for job 200, also for a GM character and for the GM jobs. */
    private static byte[] jobRequirement() throws Exception {
        Object quest = Reflect.call("server.quest.MapleQuest", "getInstance", t(long.class), 1001L);
        StringBuilder out = new StringBuilder();
        for (Object requirement : (java.util.List<?>) quest.getClass().getMethod("getRequirements", boolean.class).invoke(quest, false)) {
            if (!"JOB".equals(String.valueOf(requirement.getClass().getMethod("getType").invoke(requirement)))) {
                continue;
            }
            for (int job : new int[] { 100, 200, 210, 800, 900 }) {
                for (boolean gm : new boolean[] { false, true }) {
                    Object passed = requirement.getClass().getMethod("check", Connection.class, Reflect.type("client.CharacterStore$Stored"), long.class, boolean.class, boolean.class)
                            .invoke(requirement, new FakeJdbc().connection(), character(job, 0, gm), 1001L, false, false);
                    out.append(job).append(gm ? " gm=" : " player=").append(passed).append('\n');
                }
            }
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static Object character(int job, int fame, boolean gm) throws Exception {
        return Reflect.make("client.CharacterStore$Stored", t(long.class, long.class, String.class, int.class, long.class, int.class, int.class, int.class, int.class,
                Map.class, Map.class, Reflect.type("client.GameRuntimeStore$Snapshot"), boolean.class, int.class),
                42L, 9L, "Walker", 33, 100000000L, 0, 1, 20000, 30000, new java.util.TreeMap<>(), new java.util.TreeMap<>(),
                PacketCases.snapshot(job, 300, 400, 50, 60, fame), gm, 0);
    }

    /** The Magician's way to the second job (reduced 20100 to 20103): which request books which stage. */
    private static byte[] secondJob() throws Exception {
        StringBuilder out = new StringBuilder();
        for (int job : new int[] { 200, 800 }) {
            out.append("job ").append(job).append(": 20100 ").append(canStart(20100, 313, job, quests()))
               .append(", 20101 ").append(canStart(20101, 313, job, quests(20100))).append(", 20102 ").append(canStart(20102, 319, job, quests(20101)))
               .append(", 20103 ").append(canStart(20103, 319, job, quests(20102))).append('\n');
        }
        out.append("20101 before 20100: ").append(canStart(20101, 313, 200, quests())).append('\n');
        // The selfStart request names NPC 313 from anywhere; the map is not part of the checks.
        stage(out, "20100 start, action 1", 20100, 313, false, false, quests());
        stage(out, "20100 end, action 2", 20100, 313, true, false, quests());
        stage(out, "20101 start, action 1", 20101, 313, false, false, quests(20100));
        stage(out, "20101 end, action 2", 20101, 319, true, false, quests(20100));
        stage(out, "20102 start, action 1", 20102, 319, false, false, quests(20101));
        stage(out, "20102 start, action 4", 20102, 319, false, true, quests(20101));
        stage(out, "20102 end, action 2", 20102, 319, true, false, quests(20101));
        stage(out, "20102 end, action 5", 20102, 319, true, true, quests(20101));
        stage(out, "20103 start, action 1", 20103, 319, false, false, quests(20102));
        stage(out, "20103 end, action 2", 20103, 313, true, false, quests(20102));
        stage(out, "20103 end, action 5", 20103, 313, true, true, quests(20102));
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Completed quests, 30 pieces of every item, room in the bag. */
    private static FakeJdbc quests(long... completed) {
        FakeJdbc db = new FakeJdbc().rows("COALESCE(SUM(quantity)", new Object[] { 30L })
                .rows("SELECT level,exp FROM characters", new Object[] { 33L, 0L }).rows("SELECT id FROM characters", new Object[] { 42L })
                .updates("INSERT IGNORE INTO queststatus", 1).updates("UPDATE queststatus SET status=2", 1).updates("UPDATE characters", 1)
                .updates("INSERT INTO inventory", 1).updates("UPDATE inventoryitems", 1).updates("DELETE FROM inventoryitems", 1);
        for (long quest : completed) {
            db.rowsFor("SELECT quest, CASE", quest, new Object[] { quest, 1700000000000L, quest });
        }
        return db;
    }

    private static Object canStart(long quest, long npc, int job, FakeJdbc db) throws Exception {
        return Reflect.call(QUESTS, "canStart", t(Connection.class, Reflect.type("client.CharacterStore$Stored"), Reflect.type("server.quest.MapleQuest"), long.class),
                db.connection(), character(job, 0, false), Reflect.call("server.quest.MapleQuest", "getInstance", t(long.class), quest), npc);
    }

    private static void stage(StringBuilder out, String name, long quest, long npc, boolean complete, boolean scripted, FakeJdbc db) throws Exception {
        db.rowsFor("SELECT quest, CASE", quest, new Object[] { quest, complete ? 1700000000000L : null, quest });
        db.rows("SELECT inventoryitemid,inventorytype", new Object[] { 7L, 4L, 1L, quest == 20101 ? 4031014L : 4031019L, 30L });
        out.append(name).append(": ").append(result(character(200, 0, false), quest, npc, complete, scripted, -1, db)).append('\n');
    }

    private static String result(Object character, long quest, long npc, boolean complete, boolean scripted, int selection, FakeJdbc db) throws Exception {
        try {
            server.quest.ClassicQuests.Progress progress = (server.quest.ClassicQuests.Progress) Reflect.call(QUESTS, "apply",
                    t(Connection.class, Reflect.type("client.CharacterStore$Stored"), long.class, long.class, boolean.class, boolean.class, int.class),
                    db.connection(), character, quest, npc, complete, scripted, selection);
            if (progress == null) {
                return "refused";
            }
            StringBuilder gains = new StringBuilder();
            progress.itemGains.forEach(gain -> gains.append(' ').append(gain[0]).append('x').append(gain[1]));
            return (progress.completed() ? "completed" : "started") + " exp=" + progress.experience + " fame=" + progress.fameGain + "->" + progress.fame
                    + " items:" + gains + " " + progress.items;
        } catch (Exception failure) {
            Throwable cause = failure instanceof java.lang.reflect.InvocationTargetException ? failure.getCause() : failure;
            if (cause instanceof server.quest.ClassicQuests.Refused) {
                return "answer " + tools.PacketIO.hex(((server.quest.ClassicQuests.Refused) cause).answer);
            }
            throw failure;
        }
    }

    /** Fixture 8000: fame, interval, an NPC-less completion, worn and bag equipment, and a reward of the player's choice. */
    private static byte[] rewards() throws Exception {
        StringBuilder out = new StringBuilder();
        for (int fame : new int[] { 9, 10 }) {
            out.append("start with fame ").append(fame).append(": ").append(result(character(100, fame, false), 8000, 2110, false, false, -1, reward(null, 3, 0))).append('\n');
        }
        // The Magician-only entry is not in the Warrior's list, so 1 is the earring for one and the potions for the other.
        for (int job : new int[] { 100, 200, 900 }) {
            for (int selection = -1; selection < 4; selection++) {
                out.append("job ").append(job).append(" choice ").append(selection).append(": ")
                   .append(result(character(job, 10, false), 8000, 9999, true, false, selection, reward(1700000000000L, 3, 0))).append('\n');
            }
        }
        out.append("worn: ").append(result(character(100, 10, false), 8000, 9999, true, false, 0, reward(1700000000000L, -4, 0))).append('\n');
        out.append("no npc: ").append(result(character(100, 10, false), 8000, 0, true, false, 0, reward(1700000000000L, 3, 0))).append('\n');
        for (long minutes : new long[] { 29, 30 }) {
            out.append("again after ").append(minutes).append(": ").append(Reflect.call("server.quest.RecurringQuests", "repeatable",
                    t(long.class, long.class, long.class), 8000L, 1700000000000L, 1700000000000L + minutes * 60_000L)).append('\n');
        }
        server.quest.ClassicQuests.Forfeit forfeit = (server.quest.ClassicQuests.Forfeit) Reflect.call(QUESTS, "forfeit", t(Connection.class, long.class, long.class),
                reward(null, 3, 1).updates("DELETE FROM queststatus", 1).connection(), 42L, 8000L);
        out.append("given up: ").append(forfeit.items).append('\n');
        for (Long completed : new Long[] { null, 1700000000000L }) {
            server.quest.ClassicQuests.Restored restored = (server.quest.ClassicQuests.Restored) Reflect.call(QUESTS, "restoreLost",
                    t(Connection.class, Reflect.type("client.CharacterStore$Stored"), long.class, java.util.List.class),
                    reward(completed, 3, 1).connection(), character(100, 10, false), 8000L, java.util.Arrays.asList(4031138, 4000000));
            out.append(completed == null ? "lost: " : "lost, completed: ").append(restored == null ? null : restored.items).append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Quest 8000 in the given state, the earring at a position, and some of the start item 4031138. */
    private static FakeJdbc reward(Long completed, int position, int startItems) {
        FakeJdbc db = quests().rowsFor("SELECT quest, CASE", 8000, new Object[] { 8000L, completed, 8L })
                .rows("LEFT JOIN inventoryequipment", new Object[] { 5L, 1032000L, 4L, (long) position, 1L })
                .rowsFor("COALESCE(SUM(quantity)", 4031138, new Object[] { startItems })
                .rows("SELECT fame FROM characters", new Object[] { 13L });
        return startItems == 0 ? db : db.rows("SELECT inventoryitemid,inventorytype", new Object[] { 7L, 4L, 1L, 4031138L, startItems });
    }

    private static byte[] resultPackets() throws Exception {
        String packets = "tools.packets.QuestPackets";
        return String.join("\n", tools.PacketIO.hex(Reflect.bytes(packets, "success", t(long.class, int.class, long.class), 20100L, 313, 20101L)),
                tools.PacketIO.hex(Reflect.bytes(packets, "inventoryFull", t(long.class, boolean.class), 20101L, true)),
                tools.PacketIO.hex(Reflect.bytes(packets, "error", t(int.class), 0x0F)),
                tools.PacketIO.hex(Reflect.bytes("tools.packets.StatPackets", "fame", t(int.class), 13)),
                tools.PacketIO.hex(Reflect.bytes("tools.packets.StatPackets", "fameGained", t(int.class), -3)),
                "login fame=" + java.nio.ByteBuffer.wrap(loginRecord(13)).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(85)).getBytes(StandardCharsets.UTF_8);
    }

    /** Verified 18.11 QUEST_RESULT (0x02DC) and GAME_MESSAGE (0x008B) quest record packets. */
    private static byte[] resultPacketsClassic() throws Exception {
        String packets = "tools.packets.QuestPackets";
        Object completed = Reflect.make("server.quest.ClassicQuests$Progress", t(long.class, long.class, long.class, String.class),
                20100L, 1700000000000L, 0L, "");
        return String.join("\n",
                tools.PacketIO.hex(Reflect.bytes(packets, "success", t(long.class, int.class, long.class), 20100L, 313, 20101L)),
                tools.PacketIO.hex(Reflect.bytes(packets, "error", t(int.class), 0x0D)),
                tools.PacketIO.hex(Reflect.bytes(packets, "inventoryFull", t(long.class, boolean.class), 1001L, true)),
                tools.PacketIO.hex(Reflect.bytes(packets, "inventoryFull", t(long.class, boolean.class), 1001L, false)),
                tools.PacketIO.hex(Reflect.bytes(packets, "error", t(int.class), 0x0F)),
                tools.PacketIO.hex(Reflect.bytes(packets, "error", t(int.class), 0x10)),
                tools.PacketIO.hex(Reflect.bytes(packets, "error", t(int.class), 0x12)),
                tools.PacketIO.hex(Reflect.bytes(packets, "error", t(int.class), 0x1A)),
                tools.PacketIO.hex(Reflect.bytes(QUESTS, "questInfoPacket", t(long.class, String.class), 20100L, "005")),
                tools.PacketIO.hex((byte[]) completed.getClass().getMethod("packet").invoke(completed)),
                tools.PacketIO.hex(Reflect.bytes(QUESTS, "forfeitPacket", t(long.class), 20100L)),
                tools.PacketIO.hex(Reflect.bytes(QUESTS, "questRecordExPacket", t(int.class, String.class), 10000, "k=v")))
                .getBytes(StandardCharsets.UTF_8);
    }

    /** 64-bit job | (jobEx << 32) reward filtering matching 18.11 0x1428B1370 (including quest 10308 masks). */
    private static byte[] jobEx() throws Exception {
        long mageShoes = Integer.toUnsignedLong(4198404) | (Integer.toUnsignedLong(1) << 32);
        long bowShoes = Integer.toUnsignedLong(8200) | (Integer.toUnsignedLong(2) << 32);
        long highBit31 = Integer.toUnsignedLong(0x80000000);
        StringBuilder out = new StringBuilder();
        for (long mask : new long[] { mageShoes, bowShoes, highBit31 }) {
            out.append(mask).append(':');
            for (int job : new int[] { 0, 100, 200, 300, 900, 3100, 3200, 3300 }) {
                boolean matched = (Boolean) Reflect.call("server.quest.MapleQuestAction", "jobMatches", t(long.class, int.class), mask, job);
                out.append(' ').append(job).append('=').append(matched);
            }
            out.append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Start full-inventory flag (startItems=1) and incapacitated (0x1A) quest refusals. */
    private static byte[] errorPaths() throws Exception {
        StringBuilder out = new StringBuilder();
        Object[][] fullEtc = new Object[client.inventory.ItemStore.CAPACITY][];
        for (int i = 0; i < fullEtc.length; i++) {
            fullEtc[i] = new Object[] { 100L + i, 4L, (long) (i + 1), 4000000L, 1L };
        }
        FakeJdbc startFullDb = quests().rows("SELECT inventoryitemid,inventorytype", fullEtc)
                .rows("COALESCE(SUM(quantity)", new Object[] { 0L });
        out.append("startFull=").append(result(character(100, 10, false), 8000, 2110, false, false, -1, startFullDb)).append('\n');

        Object deadChar = Reflect.make("client.CharacterStore$Stored", t(long.class, long.class, String.class, int.class, long.class, int.class, int.class, int.class, int.class,
                Map.class, Map.class, Reflect.type("client.GameRuntimeStore$Snapshot"), boolean.class, int.class),
                42L, 9L, "Walker", 33, 100000000L, 0, 1, 20000, 30000, new java.util.TreeMap<>(), new java.util.TreeMap<>(),
                PacketCases.snapshot(100, 0, 400, 50, 60, 10), false, 0);
        FakeJdbc completeDeadDb = quests().rowsFor("SELECT quest, CASE", 1000, new Object[] { 1000L, null, 5L })
                .rows("SELECT queststatusid FROM queststatus", new Object[] { 5L })
                .rowsFor("SELECT progress FROM questprogress", 100100, new Object[] { "3" })
                .rows("SELECT progress FROM questprogress", new Object[] { "3" });
        out.append("completeDead=").append(result(deadChar, 1000, 2100, true, false, -1, completeDeadDb)).append('\n');

        String restoreDead;
        try {
            Reflect.call(QUESTS, "restoreLost", t(Connection.class, Reflect.type("client.CharacterStore$Stored"), long.class, java.util.List.class),
                    reward(null, 3, 0).connection(), deadChar, 8000L, java.util.Arrays.asList(4031138));
            restoreDead = "ok";
        } catch (Exception failure) {
            Throwable cause = failure instanceof java.lang.reflect.InvocationTargetException ? failure.getCause() : failure;
            if (cause instanceof server.quest.ClassicQuests.Refused) {
                restoreDead = "answer " + tools.PacketIO.hex(((server.quest.ClassicQuests.Refused) cause).answer);
            } else {
                throw failure;
            }
        }
        out.append("restoreDead=").append(restoreDead).append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** A beginner's character record at login; the fame is the u32 at 85, between EXP and map. */
    private static byte[] loginRecord(int fame) throws Exception {
        java.util.Map<Integer, Integer> none = java.util.Collections.emptyMap();
        return Reflect.bytes("client.ClassicCharacterRecord", "encode", t(long.class, long.class, String.class, int.class, int.class, int.class, int.class,
                java.util.Map.class, java.util.Map.class, Class.forName("client.GameRuntimeStore$Snapshot"), long.class, int.class),
                42L, 9L, "Walker", 0, 1, 20000, 30000, none, none, PacketCases.snapshot(0, 300, 400, 50, 60, fame), 100000000L, 0);
    }

    private static byte[] apply(long quest, long npc, boolean complete, FakeJdbc db) throws Exception {
        Connection connection = db.connection();
        Object character = PacketCases.stored(42L);
        Object progress = Reflect.call(QUESTS, "apply", t(Connection.class, Reflect.type("client.CharacterStore$Stored"), long.class, long.class, boolean.class, boolean.class, int.class),
                connection, character, quest, npc, complete, false, -1);
        StringBuilder out = new StringBuilder();
        // The completion time parameter is the current clock; mask it to keep the case deterministic.
        db.log.forEach(line -> out.append(line.replaceAll("\\b1[7-9][0-9]{11}\\b", "<now>")).append('\n'));
        if (progress == null) {
            out.append("result=null\n");
        } else {
            byte[] packet = (byte[]) progress.getClass().getMethod("packet").invoke(progress);
            out.append("result packet=").append(tools.PacketIO.hex(packet)).append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] forfeit(long quest, FakeJdbc db) throws Exception {
        Object result = Reflect.call(QUESTS, "forfeit", t(Connection.class, long.class, long.class), db.connection(), 42L, quest);
        StringBuilder out = new StringBuilder();
        db.log.forEach(line -> out.append(line).append('\n'));
        out.append("result=").append(LoaderCases.fields(result)).append('\n');
        out.append("packet=").append(tools.PacketIO.hex((byte[]) Reflect.call(QUESTS, "forfeitPacket", t(long.class), quest))).append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }
}
