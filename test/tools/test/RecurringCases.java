// Credits: NagasakiGG
package tools.test;

import static tools.test.Reflect.t;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Daily/weekly quests (server.quest.RecurringQuests) with the fixture RecurringQuestGroup.img: periods,
 * the quest record ex value, its CharacterData mask 16 section and update message, and the start rules
 * through ClassicQuests.apply against the JDBC fixture.
 */
final class RecurringCases {

    private static final String RECURRING = "server.quest.RecurringQuests";
    /** Monday 2026-11-23 00:00 UTC. */
    private static final long MONDAY = 1795392000000L;
    /** Far in the future: a completion inside every period of the cases. */
    private static final long RECENT = 9_000_000_000_000_000L;

    private RecurringCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("recurring.periods", RecurringCases::periods);
        c.put("recurring.records", () -> WzCases.withFixtures(RecurringCases::records));
        c.put("recurring.characterData", () -> WzCases.withFixtures(RecurringCases::characterData));
        c.put("recurring.message", () -> Reflect.bytes("server.quest.ClassicQuests", "questRecordExPacket", t(int.class, String.class), 90007,
                "craftingWeekly_Rst=155008;craftingWeekly=7000|7001"));
        // Completed before this week, Smithing level 2: the weekly quest starts again with no progress.
        c.put("recurring.restart", () -> WzCases.withFixtures(() -> apply(7000L, new FakeJdbc()
                .rows("SELECT skilllevel FROM skills", new Object[] { (long) (2 << 24) })
                .rows("SELECT quest, CASE", new Object[] { 7000L, 0L, 9L })
                .updates("UPDATE queststatus SET status=1", 1))));
        // The other master's weekly quest took this week's slot.
        c.put("recurring.slotTaken", () -> WzCases.withFixtures(() -> apply(7001L, new FakeJdbc()
                .rows("SELECT skilllevel FROM skills", new Object[] { (long) (2 << 24) })
                .rows("SELECT quest, status", new Object[] { 7000L, 2, RECENT }))));
        // Smithing level 1 is below the "level 2 or higher" check.
        c.put("recurring.skillTooLow", () -> WzCases.withFixtures(() -> apply(7000L, new FakeJdbc()
                .rows("SELECT skilllevel FROM skills", new Object[] { (long) (1 << 24) }))));
    }

    private static byte[] periods() throws Exception {
        StringBuilder out = new StringBuilder();
        long[] times = { MONDAY - 1, MONDAY, MONDAY + 6 * 86_400_000L + 86_399_999L, 0L };
        for (long time : times) {
            out.append(time).append(" daily=").append(Reflect.call(RECURRING, "period", t(boolean.class, long.class), false, time))
               .append(" weekly=").append(Reflect.call(RECURRING, "period", t(boolean.class, long.class), true, time))
               .append(" weekStart=").append(Reflect.call(RECURRING, "periodStart", t(boolean.class, long.class), true, time)).append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] records() throws Exception {
        StringBuilder out = new StringBuilder();
        out.append("repeat(7000)=").append(Reflect.call(RECURRING, "repeat", t(long.class), 7000L))
           .append(" repeat(1000)=").append(Reflect.call(RECURRING, "repeat", t(long.class), 1000L)).append('\n');
        out.append("repeatable(7000, before Monday)=").append(Reflect.call(RECURRING, "repeatable", t(long.class, long.class, long.class), 7000L, MONDAY - 1, MONDAY))
           .append(" repeatable(7000, Monday)=").append(Reflect.call(RECURRING, "repeatable", t(long.class, long.class, long.class), 7000L, MONDAY, MONDAY)).append('\n');
        Object free = Reflect.call(RECURRING, "records", t(Connection.class, long.class, long.class), new FakeJdbc().connection(), 42L, MONDAY);
        out.append("free=").append(free).append('\n');
        FakeJdbc started = new FakeJdbc().rows("SELECT quest, status", new Object[] { 7001L, 1, 0L });
        out.append("taken=").append(Reflect.call(RECURRING, "records", t(Connection.class, long.class, long.class), started.connection(), 42L, MONDAY)).append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] characterData() throws Exception {
        Object stored = PacketCases.stored(42L);
        byte[] record = (byte[]) stored.getClass().getMethod("record").invoke(stored);
        Map<Integer, String> records = new java.util.LinkedHashMap<>();
        records.put(90007, "craftingWeekly_Rst=155008;craftingWeekly=7000|7001");
        return (byte[]) Reflect.call("tools.packets.FieldEntryPackets", "fullData",
                t(byte[].class, Map.class, List.class, int.class, Map.class, List.class, boolean.class, List.class, long.class, Map.class, Map.class),
                record, new java.util.TreeMap<Integer, Integer>(), new java.util.ArrayList<>(), 24, new java.util.TreeMap<Integer, Integer>(),
                new java.util.ArrayList<>(), false, new java.util.ArrayList<>(), 0L, records, java.util.Collections.emptyMap());
    }

    private static byte[] apply(long quest, FakeJdbc db) throws Exception {
        Object progress = Reflect.call("server.quest.ClassicQuests", "apply",
                t(Connection.class, Reflect.type("client.CharacterStore$Stored"), long.class, long.class, boolean.class, boolean.class, int.class),
                db.connection(), PacketCases.stored(42L), quest, 504L, false, false, -1);
        StringBuilder out = new StringBuilder();
        db.log.forEach(line -> out.append(line).append('\n'));
        out.append(progress == null ? "result=null" : "result packet=" + tools.PacketIO.hex((byte[]) progress.getClass().getMethod("packet").invoke(progress))).append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }
}
