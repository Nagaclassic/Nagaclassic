// Credits: NagasakiGG
package tools.test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;

/**
 * Skill catalog (SkillFactory / Skill / MapleStatEffect) from generated Skill.wz exports under the build
 * directory (never data/): values follow the export, common and level data resolve together, missing and 0
 * differ, broken data is reported, invisible helpers stay resolvable, and one catalog generation never mixes
 * with another.
 */
final class SkillCases {

    private static final Path ROOT = Paths.get(System.getProperty("java.io.tmpdir"), "nagaclassic-skill-cases").toAbsolutePath();

    private SkillCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("skill.catalog.dataDriven", SkillCases::dataDriven);
        c.put("skill.catalog.diagnostics", SkillCases::diagnostics);
        c.put("skill.catalog.mechanics", SkillCases::mechanics);
        c.put("skill.vitals.passiveMaximum", SkillCases::vitals);
        // Requests written by the client's own UseShootAttack/UseMagicAttack writers (analysis/skill-process/attack_writer.py):
        // Double Shot 3001002 level 7 with arrows 2060000 from USE slot 3, Energy Bolt 2001002 on two targets, a basic shot
        // without a target.
        c.put("attack.native.shoot", () -> attack("e2000001aaca2d0007000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000300e06e1f000000000000000000000000000000000000000000000000000000000000000000000000000100000000000000000000001200400000000000020000190000000000000000001f000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000443322110100000000ffffffff"));
        c.put("attack.native.magic", () -> attack("e30000026a881e000500000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000020000000000000000000000120040000000000001000028000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000130040000000000001000029000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000443322110100000000ffffffff"));
        c.put("attack.native.basicShot", () -> attack("e20000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000100f0951f00000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000443322110100000000ffffffff"));
        // TAKE_DAMAGE as the writer 2BAB50 lays it out (158 bytes, here cause -1 and 37 damage); Magic Guard shares.
        c.put("damage.take", () -> {
            StringBuilder hex = new StringBuilder("e70000000000ffffffff25000000");
            for (int i = 12; i < 158; i++) hex.append("00");
            int[] hit = net.server.channel.handlers.TakeDamageHandler.parse(Reflect.slea(tools.PacketIO.unhex(hex.toString())));
            StringBuilder out = new StringBuilder("cause=" + hit[0] + " damage=" + hit[1]);
            for (int[] g : new int[][] { { 37, 0, 100 }, { 37, 30, 100 }, { 100, 80, 50 }, { 100, 80, 0 } }) {
                out.append(" ").append(java.util.Arrays.toString(g)).append("->").append(java.util.Arrays.toString((int[]) Reflect.call(
                        "client.GameRuntimeStore", "damageShares", Reflect.t(int.class, int.class, int.class), g[0], g[1], g[2])));
            }
            return out.toString().getBytes(StandardCharsets.UTF_8);
        });
        // Dark Sight: level 19 loses 2 speed, level 20 has no WZ speed and is a buff all the same.
        c.put("skill.darkSightLevels", () -> {
            StringBuilder out = new StringBuilder();
            for (String level : new String[] { "<int name='mpCon' value='5'/><int name='speed' value='2'/>", "<int name='mpCon' value='5'/>" }) {
                server.MapleStatEffect e = effect(4001001, "<int name='processtype' value='113'/>", level);
                out.append(e.getStatups()).append(" buff=").append(e.isBuff()).append(" toggle=").append(e.isToggle()).append(';');
            }
            return out.toString().getBytes(StandardCharsets.UTF_8);
        });
        // Monster statuses: which levels carry them, and their packets (read by the client's handlers in
        // analysis/mob-stat/mobstat_trace.py golden).
        c.put("mobstatus.stati", () -> {
            StringBuilder out = new StringBuilder();
            for (String[] s : new String[][] { { "2101002", "2", "speed=10 x=1 time=10" }, { "2201004", "2", "prop=10 time=2000 damage=1" },
                    { "4001000", "108", "x=5 y=1 time=10" }, { "1301004", "6", "speed=10 time=10" }, { "4001001", "113", "speed=20" } }) {
                StringBuilder level = new StringBuilder();
                for (String kv : s[2].split(" ")) level.append("<int name='").append(kv.split("=")[0]).append("' value='").append(kv.split("=")[1]).append("'/>");
                server.MapleStatEffect e = effect(Integer.parseInt(s[0]), "<int name='processtype' value='" + s[1] + "'/>", level.toString());
                out.append(s[0]).append(' ').append(e.getMonsterStati()).append(' ').append(e.getMonsterStatusDuration()).append("ms;");
            }
            return out.toString().getBytes(StandardCharsets.UTF_8);
        });
        c.put("mobstatus.apply.slow", () -> status(2101002, client.status.MonsterStatus.SPEED, -10));
        c.put("mobstatus.apply.stun", () -> status(2201004, client.status.MonsterStatus.STUN, 1));
        c.put("mobstatus.apply.disorder", () -> status(4001000, client.status.MonsterStatus.DISORDER, 5));
        c.put("mobstatus.cancel.slow", () -> tools.packets.MobPackets.cancelMonsterStatus(0x400012L, java.util.EnumSet.of(client.status.MonsterStatus.SPEED)));
        c.put("mob.damageOverTime", () -> Reflect.bytes("tools.packets.MobPackets", "damageMonster",
                Reflect.t(long.class, long.class, boolean.class, long.class, long.class), 0x400012L, 7L, false, 93L, 100L));
        // MeowDB makeHealHP at both ends of its range (INT 50, LUK 4, MagicTotal 250, rate 100 %, 3 targets), and dot ticks of
        // Fire Arrow (MagicTotal 120, INT 30, 20 % over 3 s), Axe Mastery bleed (STR 60, DEX 30, AP 50, WATK 40, 40 % over 3 s) and immune element.
        c.put("skill.healAndDot", () -> {
            Class<?>[] t = Reflect.t(int.class, int.class, int.class, int.class, int.class, double.class);
            StringBuilder out = new StringBuilder("heal=" + Reflect.call("server.MapleStatEffect", "makeHealHP", t, 50, 4, 250, 100, 3, 0.0)
                    + ".." + Reflect.call("server.MapleStatEffect", "makeHealHP", t, 50, 4, 250, 100, 3, 0.999999));
            server.MapleStatEffect fire = effect(2101003, "<int name='mad' value='120'/><int name='dot' value='20'/><int name='dotTime' value='3'/><int name='dotInterval' value='1'/>");
            server.MapleStatEffect axe = effect(1100001, "<int name='dot' value='40'/><int name='dotTime' value='3'/><int name='dotInterval' value='1'/>");
            out.append(" fire=").append(fire.magicDotDamage(120, 30, 1.0, 40, 40)).append('x').append(fire.getDotTicks()).append('@').append(fire.getDotInterval())
               .append(" axe=").append(axe.axeBleedDamage(60, 30, 50, 40, 40, 40)).append(" immune=").append(fire.magicDotDamage(120, 30, 0.0, 40, 40));
            return out.toString().getBytes(StandardCharsets.UTF_8);
        });
        c.put("skill.cancel", () -> {
            StringBuilder hex = new StringBuilder("4101e8157a000000000000");
            for (int i = 0; i < 124; i++) hex.append("00");
            return ("skill=" + net.server.channel.handlers.CancelBuffHandler.parse(Reflect.slea(tools.PacketIO.unhex(hex.toString()))) + '\n').getBytes(StandardCharsets.UTF_8);
        });
    }

    // ---- Exports ----

    private static final String BOOK_V1 = book("100",
            skill("1001002", "<int name=\"processtype\" value=\"108\"/><imgdir name=\"info\"><int name=\"type\" value=\"1\"/></imgdir>"
                    + "<imgdir name=\"common\"><string name=\"mobCount\" value=\"6\"/><string name=\"attackCount\" value=\"1\"/></imgdir>",
                    level(1, "<int name=\"mpCon\" value=\"6\"/><int name=\"hpCon\" value=\"8\"/><int name=\"damage\" value=\"70\"/>"),
                    level(2, "<int name=\"mpCon\" value=\"0\"/><int name=\"damage\" value=\"72\"/>"))
            + skill("1001003", "<int name=\"processtype\" value=\"6\"/>",
                    level(1, "<int name=\"mpCon\" value=\"10\"/><int name=\"time\" value=\"60\"/><int name=\"cooltime\" value=\"5\"/><int name=\"indiePad\" value=\"3\"/>"))
            + skill("1001005", "<int name=\"invisible\" value=\"1\"/><int name=\"processtype\" value=\"-1\"/>",
                    level(1, "<int name=\"damage\" value=\"50\"/><int name=\"mobCount\" value=\"3\"/>")));

    private static final String BOOK_V2 = book("100",
            skill("1001002", "<int name=\"processtype\" value=\"108\"/><imgdir name=\"info\"><int name=\"type\" value=\"1\"/></imgdir>"
                    + "<imgdir name=\"common\"><string name=\"mobCount\" value=\"4\"/><string name=\"attackCount\" value=\"2\"/></imgdir>",
                    level(1, "<int name=\"mpCon\" value=\"7\"/><int name=\"hpCon\" value=\"8\"/><int name=\"damage\" value=\"70\"/>"),
                    level(2, "<int name=\"mpCon\" value=\"0\"/><int name=\"damage\" value=\"72\"/>"),
                    level(3, "<int name=\"mpCon\" value=\"9\"/><int name=\"damage\" value=\"80\"/>"))
            + skill("1001003", "<int name=\"processtype\" value=\"6\"/>",
                    level(1, "<int name=\"mpCon\" value=\"10\"/><int name=\"time\" value=\"90\"/><int name=\"cooltime\" value=\"8\"/><int name=\"indiePad\" value=\"3\"/>"))
            + skill("1001004", "<int name=\"processtype\" value=\"6\"/>",
                    level(1, "<int name=\"mpCon\" value=\"4\"/><int name=\"time\" value=\"30\"/><int name=\"indieSpeed\" value=\"10\"/>"))
            + skill("1001005", "<int name=\"invisible\" value=\"1\"/><int name=\"processtype\" value=\"-1\"/>",
                    level(1, "<int name=\"damage\" value=\"50\"/><int name=\"mobCount\" value=\"3\"/>")));

    private static final String BOOK_BROKEN = book("100",
            skill("1001010", "<int name=\"processtype\" value=\"6\"/>",
                    level(1, "<string name=\"mpCon\" value=\"10+x\"/><int name=\"time\" value=\"30\"/><int name=\"newMechanic\" value=\"1\"/><int name=\"indiePad\" value=\"2\"/>"),
                    level(3, "<int name=\"mpCon\" value=\"5\"/>"))
            + skill("1001011", "",
                    level(1, "<int name=\"mpCon\" value=\"3\"/><int name=\"x\" value=\"40\"/>"),
                    level(2, "<uol name=\"mpCon\" value=\"../1/mpCon\"/><uol name=\"x\" value=\"x\"/>"))
            + skill("1001012", "<imgdir name=\"common\"><int name=\"maxLevel\" value=\"3\"/><int name=\"x\" value=\"7\"/></imgdir>")
            + skill("1001013", ""));

    private static final String GM_BOOK = book("800",
            skill("8001000", "<int name=\"processtype\" value=\"17\"/>",
                    level(1, "<int name=\"time\" value=\"1800\"/><int name=\"indieSpeed\" value=\"30\"/><vector name=\"lt\" x=\"-400\" y=\"-350\"/><vector name=\"rb\" x=\"400\" y=\"250\"/>"))
            + skill("8001001", "<int name=\"processtype\" value=\"1\"/>", level(1, "<int name=\"damage\" value=\"1000\"/><int name=\"mobCount\" value=\"15\"/>"))
            + skill("8001002", "<imgdir name=\"info\"><int name=\"type\" value=\"8\"/><int name=\"casterMove\" value=\"1\"/></imgdir>",
                    level(1, "<int name=\"range\" value=\"200\"/>"))
            + skill("8001003", "<int name=\"processtype\" value=\"113\"/>", level(1, "<int name=\"mpCon\" value=\"8\"/><int name=\"x\" value=\"30\"/>"))
            + skill("8001004", "<int name=\"psd\" value=\"1\"/>", level(1, "<int name=\"mhpR\" value=\"10\"/>")));

    private static String book(String id, String skills) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><imgdir name=\"" + id + ".img\"><imgdir name=\"skill\">" + skills + "</imgdir></imgdir>";
    }

    private static String skill(String id, String properties, String... levels) {
        StringBuilder out = new StringBuilder("<imgdir name=\"").append(id).append("\">").append(properties);
        if (levels.length > 0) {
            out.append("<imgdir name=\"level\">");
            for (String level : levels) out.append(level);
            out.append("</imgdir>");
        }
        return out.append("</imgdir>").toString();
    }

    private static String level(int level, String values) {
        return "<imgdir name=\"" + level + "\">" + values + "</imgdir>";
    }

    /** Writes the export into a fresh directory and runs body with -Dwzpath on it. */
    private static <T> T withExport(String name, Map<String, String> books, Callable<T> body) throws Exception {
        Path root = ROOT.resolve(name);
        if (Files.exists(root)) {
            try (java.util.stream.Stream<Path> walk = Files.walk(root)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
        Files.createDirectories(root.resolve("Skill.wz"));
        Files.createDirectories(root.resolve("String.wz"));
        for (Map.Entry<String, String> book : books.entrySet()) {
            Files.write(root.resolve("Skill.wz").resolve(book.getKey() + ".img.xml"), book.getValue().getBytes(StandardCharsets.UTF_8));
        }
        Files.write(root.resolve("String.wz/Skill.img.xml"), ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><imgdir name=\"Skill.img\">"
                + "<imgdir name=\"1001002\"><string name=\"name\" value=\"Slash Blast\"/></imgdir></imgdir>").getBytes(StandardCharsets.UTF_8));
        String previous = System.getProperty("wzpath");
        System.setProperty("wzpath", root.toString());
        try {
            return body.call();
        } finally {
            if (previous == null) System.clearProperty("wzpath"); else System.setProperty("wzpath", previous);
        }
    }

    private static Map<String, String> books(String... pairs) {
        Map<String, String> out = new TreeMap<>();
        for (int i = 0; i < pairs.length; i += 2) out.put(pairs[i], pairs[i + 1]);
        return out;
    }

    // ---- Cases ----

    private static byte[] dataDriven() throws Exception {
        StringBuilder out = new StringBuilder();
        client.SkillFactory.Catalog first = withExport("v1", books("100", BOOK_V1), client.SkillFactory::loadAllSkills);
        client.SkillFactory.Catalog second = withExport("v2", books("100", BOOK_V2), client.SkillFactory::loadAllSkills);
        out.append("== v1 fingerprint=").append(first.getFingerprint(), 0, 16).append('\n');
        dump(first, out);
        out.append("== v2 fingerprint=").append(second.getFingerprint(), 0, 16).append('\n');
        dump(second, out);
        // The first generation is unchanged by the second one.
        out.append("== v1 again\n");
        dump(first, out);
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] diagnostics() throws Exception {
        StringBuilder out = new StringBuilder();
        client.SkillFactory.Catalog catalog = withExport("broken", books("100", BOOK_BROKEN), client.SkillFactory::loadAllSkills);
        for (String line : catalog.getDiagnostics()) out.append("diagnostic ").append(line).append('\n');
        dump(catalog, out);
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] mechanics() throws Exception {
        StringBuilder out = new StringBuilder();
        client.SkillFactory.Catalog catalog = withExport("gm", books("800", GM_BOOK), client.SkillFactory::loadAllSkills);
        dump(catalog, out);
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * HP/MP with a passive bonus (base max MP 100, +50 %): the current value is real, so 150 of 150 usable MP
     * minus 1 is 149 (not 99), and a stored value above the current maximum (bonus lost) is capped.
     */
    private static byte[] vitals() throws Exception {
        StringBuilder out = new StringBuilder();
        for (int mp : new int[] { 150, 149, 100, 160 }) {
            Object state = Reflect.make("client.GameRuntimeStore$Snapshot", Reflect.t(long.class, int.class, int.class, int.class, int.class, int.class,
                    int.class, int.class, int.class, int.class, int.class, long.class, boolean.class, int.class, int[].class, int.class, int.class, int.class),
                    42L, 4, 4, 20, 4, 10, 200, 50, mp, 50, 100, 0L, false, 0, new int[] { 0, 0, 0, 0 }, 0, 50, 0);
            Class<?> type = state.getClass();
            out.append("stored=").append(mp).append(" mp=").append(type.getField("mp").get(state)).append(" maxMp=").append(type.getField("maxMp").get(state))
               .append(" currentMaxMp=").append(type.getField("currentMaxMp").get(state)).append(" packet=")
               .append(tools.PacketIO.hex((byte[]) Reflect.call("tools.packets.StatPackets", "recovery", Reflect.t(type), state))).append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    static void dump(client.SkillFactory.Catalog catalog, StringBuilder out) {
        for (client.Skill skill : catalog.getSkills().values()) {
            out.append(skill.getId()).append(" name=").append(catalog.getName(skill.getId())).append(" max=").append(skill.getMaxLevel())
               .append(" invisible=").append(skill.isInvisible()).append(" mechanic=").append(skill.getMechanic())
               .append(" req=").append(skill.getPrerequisites()).append(" vitals=").append(skill.getVitalBonuses().keySet()).append('\n');
            for (int level = 1; level <= skill.getMaxLevel(); level++) {
                server.MapleStatEffect e = skill.getEffect(level);
                out.append("  ").append(level).append(": values=").append(e.getValues()).append(" unresolved=").append(e.getUnresolved())
                   .append(" mpCon=").append(e.getMpCon()).append(" has(mpCon)=").append(e.has("mpCon"))
                   .append(" durationMs=").append(e.getDuration()).append(" cooltime=").append(e.getCooldown())
                   .append(" buff=").append(e.isBuff()).append(" party=").append(e.isPartyBuff()).append(" stats=").append(e.getStatups())
                   .append(" lt=").append(e.lt == null ? "-" : e.lt.x + "," + e.lt.y).append('\n');
            }
        }
    }

    private static byte[] attack(String hex) throws Exception {
        net.server.channel.handlers.AbstractDealDamageHandler.Attack attack =
                net.server.channel.handlers.AbstractDealDamageHandler.parseDamage(Reflect.slea(tools.PacketIO.unhex(hex)), hex.startsWith("e200"));
        StringBuilder out = new StringBuilder("skill=" + attack.skillId + " level=" + attack.skillLevel + " ranged=" + attack.ranged
                + " bullet=" + attack.bulletItemId + "@" + attack.bulletSlot);
        for (net.server.channel.handlers.AbstractDealDamageHandler.TargetHit target : attack.targets) {
            out.append(" target=0x").append(Long.toHexString(target.objectId)).append(java.util.Arrays.toString(target.damage));
        }
        return out.append('\n').toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] status(int skill, client.status.MonsterStatus status, int value) {
        return tools.packets.MobPackets.applyMonsterStatus(0x400012L, new client.status.MonsterStatusEffect(
                java.util.Collections.singletonMap(status, value), skill, 42L, 0), 10000);
    }

    private static int effects;

    /** One effect from level XML (for the autoban attack checks); each call is its own export. */
    static server.MapleStatEffect effect(int skillId, String levelValues) throws Exception {
        return effect(skillId, "", levelValues);
    }

    private static server.MapleStatEffect effect(int skillId, String properties, String levelValues) throws Exception {
        String id = String.valueOf(skillId);
        String book = String.valueOf(skillId / 10000);
        return withExport("effect" + (++effects), books(book, book(book, skill(id, properties, level(1, levelValues)))),
                () -> client.SkillFactory.getSkill(skillId).getEffect(1));
    }
}
