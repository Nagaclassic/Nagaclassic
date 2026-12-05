// Credits: NagasakiGG
package tools.test;

import static tools.test.Reflect.t;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;

/**
 * Phase 4: what each WZ consumer reads from the fixtures. Recorded with the former Classic loaders;
 * the MapleDataProvider factories must produce identical text. Owners/methods are the only things a
 * refactor may change here.
 */
final class LoaderCases {

    // Owners of the loaders; Phase 4 points these at the Moople factories.
    static final String MAPS = "server.maps.ClassicMaps";
    static final String NPC_NAMES = "server.life.MapleLifeFactory";
    static final String NPC_NAME = "getNPCName";
    static final String SKILLS = "client.SkillFactory";
    static final String SKILL_FIND = "getSkill";
    static final String MOBS = "server.life.MapleLifeFactory";
    static final String PETS = "server.CashShop";
    static final String CASH = "server.CashShop";
    static final String GM = "client.GameMasters";
    static final String ROGER = "server.quest.ClassicRoger";
    static final String QUESTS = "server.quest.MapleQuest";
    static final String QUEST_GET = "getInstance";
    static final String EQUIPMENT = "client.inventory.ClassicEquipment";

    private LoaderCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("wz.loader.map", () -> WzCases.withFixtures(LoaderCases::map));
        c.put("wz.loader.npcNames", () -> WzCases.withFixtures(() -> text(
                "1012100=" + Reflect.call(NPC_NAMES, NPC_NAME, t(int.class), 1012100)
                + " 2100=" + Reflect.call(NPC_NAMES, NPC_NAME, t(int.class), 2100)
                + " 9000000=" + Reflect.call(NPC_NAMES, NPC_NAME, t(int.class), 9000000))));
        c.put("wz.loader.skills", () -> WzCases.withFixtures(LoaderCases::skills));
        c.put("wz.loader.mobs", () -> WzCases.withFixtures(LoaderCases::mobs));
        c.put("wz.loader.pets", () -> WzCases.withFixtures(() -> text(
                "name=" + Reflect.call(PETS, "petName", t(int.class), 5000000)
                + " name2=" + Reflect.call(PETS, "petName", t(int.class), 5000001)
                + " lifetime=" + Reflect.call(PETS, "petLifetime", t(int.class, long.class), 5000000, 1000L)
                + " locker=" + Reflect.call(PETS, "canMoveToLocker", t(int.class), 5000000))));
        c.put("wz.loader.cashCatalog", () -> WzCases.withFixtures(LoaderCases::catalog));
        c.put("wz.loader.gmOutfit", () -> WzCases.withFixtures(() -> text("outfit=" + Reflect.call(GM, "outfit", t()))));
        c.put("wz.loader.rogerApple", () -> WzCases.withFixtures(() -> text("hp=" + Reflect.call(ROGER, "appleHealing", t()))));
        c.put("wz.loader.quests", () -> WzCases.withFixtures(LoaderCases::quests));
        c.put("quest.engine", () -> WzCases.withFixtures(LoaderCases::questEngine));
        c.put("loader.forcedReturn", () -> WzCases.withFixtures(() -> (server.maps.ClassicMaps.load(80001100L).forcedReturn + " "
                + server.maps.ClassicMaps.load(100000000L).forcedReturn).getBytes(StandardCharsets.UTF_8)));
        c.put("loader.eventDrops", () -> WzCases.withFixtures(LoaderCases::eventDrops));
        c.put("loader.dropPeriod", LoaderCases::dropPeriod);
        c.put("wz.loader.equipment", () -> WzCases.withFixtures(() -> tools.PacketIO.hex(
                Reflect.bytes(EQUIPMENT, "encode", t(int.class, int.class), 5, 1040002)).getBytes(StandardCharsets.UTF_8)));
    }

    static byte[] text(String value) {
        return (value + "\n").getBytes(StandardCharsets.UTF_8);
    }

    /** All non-static fields of a value object, sorted by name. */
    static String fields(Object value) throws Exception {
        if (value == null) {
            return "null";
        }
        Map<String, String> out = new TreeMap<>();
        for (Class<?> type = value.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                field.setAccessible(true);
                Object v = field.get(value);
                out.put(field.getName(), v instanceof java.util.Collection || v instanceof Map ? String.valueOf(render(v)) : String.valueOf(v));
            }
        }
        return out.toString();
    }

    private static Object render(Object v) throws Exception {
        if (v instanceof Map) {
            Map<String, String> out = new TreeMap<>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                out.put(String.valueOf(e.getKey()), String.valueOf(value(e.getValue())));
            }
            return out;
        }
        StringBuilder out = new StringBuilder("[");
        for (Object item : (java.util.Collection<?>) v) {
            out.append(value(item)).append(';');
        }
        return out.append(']');
    }

    private static Object value(Object v) throws Exception {
        if (v instanceof Map || v instanceof java.util.Collection) {
            return render(v);
        }
        if (v == null || v instanceof Number || v instanceof String || v instanceof Boolean) {
            return v;
        }
        return fields(v);
    }

    private static byte[] map() throws Exception {
        Object data = Reflect.call(MAPS, "load", t(long.class), 100000000L);
        return text(fields(data));
    }

    private static byte[] skills() throws Exception {
        return text("max=" + render(Reflect.call(SKILLS, "maximumRanks", t()))
                + "\nvitals=" + render(Reflect.call(SKILLS, "vitalBonuses", t()))
                + "\n1000001=" + skill(Reflect.call(SKILLS, SKILL_FIND, t(int.class), 1000001))
                + "\n0001001=" + skill(Reflect.call(SKILLS, SKILL_FIND, t(int.class), 1001)));
    }

    /** The public view of a catalog skill (MoopleDEV getMaxLevel, prerequisites, passive HP/MP), or null. */
    private static String skill(Object found) {
        if (found == null) return "null";
        client.Skill skill = (client.Skill) found;
        return "{maximum=" + skill.getMaxLevel() + ", prerequisites=" + skill.getPrerequisites() + ", vitals=" + skill.getVitalBonuses().keySet()
                + ", invisible=" + skill.isInvisible() + ", mechanic=" + skill.getMechanic() + "}";
    }

    private static byte[] mobs() throws Exception {
        return text("100100=" + fields(Reflect.call(MOBS, "getSupportedMonsterStats", t(int.class), 100100))
                + "\n100101=" + fields(Reflect.call(MOBS, "getSupportedMonsterStats", t(int.class), 100101)));
    }

    private static byte[] catalog() throws Exception {
        java.lang.reflect.Constructor<?> constructor = Reflect.type(CASH + "$Catalog").getDeclaredConstructor();
        constructor.setAccessible(true);
        return text(fields(constructor.newInstance()));
    }

    private static byte[] quests() throws Exception {
        Object quest = Reflect.call(QUESTS, QUEST_GET, t(long.class), 1000L);
        Class<?> type = quest.getClass();
        StringBuilder out = new StringBuilder();
        out.append("name=").append(invoke(type, quest, "name", t())).append('\n');
        for (int state = 0; state <= 2; state++) {
            out.append("summary").append(state).append('=').append(invoke(type, quest, "summary", t(int.class), state)).append('\n');
        }
        for (boolean complete : new boolean[] { false, true }) {
            out.append("npc").append(complete).append('=').append(invoke(type, quest, "npc", t(boolean.class), complete))
               .append(" script=").append(invoke(type, quest, "script", t(boolean.class), complete))
               .append(" dialogue=").append(invoke(type, quest, "dialogue", t(boolean.class, String.class), complete, ""))
               .append(" yes=").append(invoke(type, quest, "dialogue", t(boolean.class, String.class), complete, "yes")).append('\n');
        }
        out.append("text=").append(invoke(type, quest, "text", t(String.class), "QuestInfo/name")).append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * MoopleDEV-style quest engine on the fixtures: requirement/action types per stage and the checks that
     * need no saved quest state (level 33, job 100 test character). 1000 passes, 1001 fails.
     */
    private static byte[] questEngine() throws Exception {
        client.CharacterStore.Stored character = (client.CharacterStore.Stored) PacketCases.stored(42L);
        StringBuilder out = new StringBuilder();
        for (long id : new long[] { 1000L, 1001L }) {
            server.quest.MapleQuest quest = server.quest.MapleQuest.getInstance(id);
            for (boolean complete : new boolean[] { false, true }) {
                out.append(id).append(complete ? " complete" : " start").append(" checks:");
                for (server.quest.MapleQuestRequirement requirement : quest.getRequirements(complete)) {
                    out.append(' ').append(requirement.getType());
                    switch (requirement.getType()) {
                        case NPC:
                        case LVMIN:
                        case LVMAX:
                        case JOB:
                        case STARTSCRIPT:
                        case ENDSCRIPT:
                        case UNDEFINED:
                            out.append('=').append(requirement.check(null, character, id, complete, false));
                            break;
                        default:
                            break;
                    }
                }
                out.append(" acts:");
                for (server.quest.MapleQuestAction action : quest.getActions(complete)) {
                    out.append(' ').append(action.getType());
                    if (action.getType() == server.quest.MapleQuestActionType.EXP) {
                        out.append('=').append(action.getExp());
                    }
                }
                out.append('\n');
            }
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** 500013 runs, 500016 is over: its items drop from level 10, for characters with the quest. */
    private static byte[] eventDrops() throws Exception {
        StringBuilder out = new StringBuilder();
        for (int level : new int[] { 9, 10, 50 }) {
            out.append("level ").append(level).append(':');
            for (server.life.MonsterDropEntry drop : server.life.EventDrops.forLevel(level)) {
                out.append(' ').append(drop.itemId).append('x').append(drop.minimum).append('-').append(drop.maximum)
                   .append(" chance=").append(drop.chance).append(" quest=").append(drop.questId);
            }
            out.append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** valid_from and valid_until of drop_data: both days count, null is no limit. */
    private static byte[] dropPeriod() {
        java.time.LocalDate from = java.time.LocalDate.of(2026, 11, 18), until = java.time.LocalDate.of(2026, 12, 8);
        java.time.LocalDate[][] periods = { { null, null }, { from, until }, { from, null }, { null, until }, { null, java.time.LocalDate.of(2099, 12, 31) } };
        StringBuilder out = new StringBuilder();
        for (java.time.LocalDate[] period : periods) {
            server.life.MonsterDropEntry drop = new server.life.MonsterDropEntry(2020027, 15000, 1, 1, 0, period[0], period[1]);
            out.append(period[0]).append("..").append(period[1]).append(':');
            for (java.time.LocalDate day : new java.time.LocalDate[] { from.minusDays(1), from, until, until.plusDays(1) }) {
                out.append(' ').append(day).append('=').append(drop.isValid(day));
            }
            out.append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static Object invoke(Class<?> type, Object target, String name, Class<?>[] types, Object... args) throws Exception {
        java.lang.reflect.Method method = type.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
    }
}
