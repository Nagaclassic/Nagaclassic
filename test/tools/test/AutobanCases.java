// Credits: NagasakiGG
package tools.test;

import static tools.test.Reflect.t;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Callable;

/**
 * Autoban (client.autoban): rule modes and their ceilings, points and expiry with a fixed clock, log mode never
 * banning, the account ban statement, an idempotent disconnect, and the item vac and attack count checks.
 */
final class AutobanCases {

    private static final String FACTORY = "client.autoban.AutobanFactory";

    private AutobanCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("autoban.modes", () -> {
            StringBuilder out = new StringBuilder("default=").append(client.autoban.AutobanFactory.parse(new Properties()));
            for (String[] setting : new String[][] { { "autoban.mob_count", "ban" }, { "autoban.item_vac", "ban" }, { "autoban.item_vac", "reject" }, { "autoban.item_vac", "log" },
                    { "autoban.mpcon", "reject" }, { "autoban.attack_count", "sometimes" }, { "autoban.item_vac", "OFF" } }) {
                Properties p = new Properties();
                p.setProperty(setting[0], setting[1]);
                try {
                    out.append(";\n").append(setting[0]).append('=').append(setting[1]).append(" -> ")
                            .append(client.autoban.AutobanFactory.parse(p).get(client.autoban.AutobanFactory.valueOf(
                                    setting[0].substring("autoban.".length()).toUpperCase(java.util.Locale.ROOT))));
                } catch (java.io.IOException refused) {
                    out.append(" refused: ").append(refused.getMessage());
                }
            }
            return out.append('\n').toString().getBytes(StandardCharsets.UTF_8);
        });
        // MPCON(25, 30 s): one point per evidence, halved once per full 30 s window without a point; log mode.
        c.put("autoban.points.expiry", () -> withModes(vacLog(), () -> {
            boolean[] closed = { false };
            client.MapleCharacter chr = player(closed);
            client.autoban.AutobanManager manager = new client.autoban.AutobanManager(chr);
            java.lang.reflect.Field pointsField = client.autoban.AutobanManager.class.getDeclaredField("points");
            java.lang.reflect.Field lastTimeField = client.autoban.AutobanManager.class.getDeclaredField("lastTime");
            java.lang.reflect.Method decay = client.autoban.AutobanManager.class.getDeclaredMethod(
                    "decay", client.autoban.AutobanFactory.class, long.class);
            pointsField.setAccessible(true);
            lastTimeField.setAccessible(true);
            decay.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<client.autoban.AutobanFactory, Integer> pointsMap =
                    (Map<client.autoban.AutobanFactory, Integer>) pointsField.get(manager);
            @SuppressWarnings("unchecked")
            Map<client.autoban.AutobanFactory, Long> lastTimeMap =
                    (Map<client.autoban.AutobanFactory, Long>) lastTimeField.get(manager);
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                out.append(manager.addPoint(client.autoban.AutobanFactory.MPCON, evidence(client.autoban.AutobanFactory.MPCON, chr))).append(' ');
            }
            long t0 = lastTimeMap.get(client.autoban.AutobanFactory.MPCON);
            out.append("points=").append(manager.getPoints(client.autoban.AutobanFactory.MPCON));
            decay.invoke(manager, client.autoban.AutobanFactory.MPCON, t0 + 29_999_000_000L);
            out.append(" after29.999s=").append(pointsMap.getOrDefault(client.autoban.AutobanFactory.MPCON, 0));
            decay.invoke(manager, client.autoban.AutobanFactory.MPCON, t0 + 30_000_000_000L);
            out.append(" after30s=").append(pointsMap.getOrDefault(client.autoban.AutobanFactory.MPCON, 0));
            decay.invoke(manager, client.autoban.AutobanFactory.MPCON, t0 + 90_000_000_000L);
            out.append(" after90s=").append(pointsMap.getOrDefault(client.autoban.AutobanFactory.MPCON, 0));
            manager.addPoint(client.autoban.AutobanFactory.MPCON, evidence(client.autoban.AutobanFactory.MPCON, chr));
            out.append(" next=").append(manager.getPoints(client.autoban.AutobanFactory.MPCON));
            // No expiry: points stay.
            manager.addPoint(client.autoban.AutobanFactory.ITEM_VAC, evidence(client.autoban.AutobanFactory.ITEM_VAC, chr));
            decay.invoke(manager, client.autoban.AutobanFactory.ITEM_VAC, t0 + 3_600_000_000_000L);
            out.append(" itemVacAfter1h=").append(manager.getPoints(client.autoban.AutobanFactory.ITEM_VAC));
            out.append(" disconnected=").append(closed[0]);
            return (out.append('\n').toString()).getBytes(StandardCharsets.UTF_8);
        }));
        // Log and reject mode never ban, also for a rule that bans at once in ban mode.
        c.put("autoban.logModeNeverBans", () -> {
            StringBuilder out = new StringBuilder();
            for (String mode : new String[] { "log", "reject", "off" }) {
                Properties p = new Properties();
                p.setProperty("autoban.mob_count", mode);
                out.append(mode).append(": ").append(new String(withModes(p, () -> {
                    boolean[] closed = { false };
                    client.MapleCharacter chr = player(closed);
                    String decision = chr.getAutobanManager().autoban(client.autoban.AutobanFactory.MOB_COUNT,
                            evidence(client.autoban.AutobanFactory.MOB_COUNT, chr));
                    return (decision + " rejects=" + client.autoban.AutobanFactory.MOB_COUNT.rejects(chr) + " disconnected=" + closed[0])
                            .getBytes(StandardCharsets.UTF_8);
                }), StandardCharsets.UTF_8)).append('\n');
            }
            return out.toString().getBytes(StandardCharsets.UTF_8);
        });
        c.put("autoban.account.ban", () -> {
            Class<?>[] ban = t(java.sql.Connection.class, long.class, String.class, String.class, int.class);
            FakeJdbc stored = new FakeJdbc().updates("UPDATE accounts SET banned=1", 1);
            Reflect.call("client.AccountStore", "ban", ban, stored.connection(), 9L, "Autobanned for (MOB_COUNT: test)",
                    client.autoban.AutobanFactory.MOB_COUNT.publicMessage(), 1);
            StringBuilder out = new StringBuilder(String.join("|", stored.log));
            Object[][] refused = { { 0, "x", 1 }, { 1, "x", 0 }, { 1, "", 1 }, { 1, null, 1 } };
            for (Object[] r : refused) {
                try {
                    Reflect.call("client.AccountStore", "ban", ban, new FakeJdbc().updates("UPDATE accounts SET banned=1", (Integer) r[0]).connection(),
                            9L, "x", r[1], r[2]);
                    out.append(" stored");
                } catch (java.sql.SQLException failure) {
                    out.append(" | ").append(failure.getMessage());
                }
            }
            return out.append('\n').toString().getBytes(StandardCharsets.UTF_8);
        });
        // LOGIN_STATUS 2 for client 18.11: 21 bytes with an empty message, 25 with "Test"; status 2 via result() is refused.
        c.put("login.ban.empty", () -> Reflect.bytes("tools.packets.LoginPackets", "getBan", t(int.class, long.class, String.class),
                1, 151_157_664_000_000_000L, ""));
        c.put("login.ban.test", () -> Reflect.bytes("tools.packets.LoginPackets", "getBan", t(int.class, long.class, String.class),
                1, 151_157_664_000_000_000L, "Test"));
        c.put("login.ban.autoban", () -> tools.packets.LoginPackets.getPermBan(1, client.autoban.AutobanFactory.GM_SKILL.publicMessage()));
        c.put("login.ban.temp", () -> tools.packets.LoginPackets.getTempBan(java.time.Instant.parse("2026-12-31T00:00:00Z").toEpochMilli(), 1, "Test"));
        c.put("login.ban.checks", () -> {
            StringBuilder out = new StringBuilder();
            out.append("len=").append(tools.packets.LoginPackets.getBan(1, tools.packets.LoginPackets.PERMANENT_BAN_FILETIME, "").length)
               .append(',').append(tools.packets.LoginPackets.getBan(1, tools.packets.LoginPackets.PERMANENT_BAN_FILETIME, "Test").length);
            out.append(" permanent=").append(java.time.Instant.ofEpochMilli((tools.packets.LoginPackets.PERMANENT_BAN_FILETIME - 116_444_736_000_000_000L) / 10_000L));
            out.append(" epoch=").append(tools.packets.LoginPackets.toFileTime(java.time.Instant.EPOCH));
            out.append(" 2080=").append(tools.packets.LoginPackets.toFileTime(java.time.Instant.parse("2080-01-01T00:00:00Z")));
            Object[][] bad = { { 0, 1L, "x" }, { 128, 1L, "x" }, { 1, 0L, "x" }, { 1, -1L, "x" }, { 1, 1L, null } };
            for (Object[] b : bad) {
                try {
                    tools.packets.LoginPackets.getBan((Integer) b[0], (Long) b[1], (String) b[2]);
                    out.append(" accepted");
                } catch (IllegalArgumentException refused) {
                    out.append(" | ").append(refused.getMessage());
                }
            }
            try {
                tools.packets.LoginPackets.result(2, 0L, "");
                out.append(" result2=accepted");
            } catch (IllegalArgumentException refused) {
                out.append(" result2=").append(refused.getMessage());
            }
            return out.append('\n').toString().getBytes(StandardCharsets.UTF_8);
        });
        // AccountStore.authenticate: password first, ban details only with the right password; older bans
        // (greason 0, no banmessage) show code 1 and the neutral text and stay banned.
        c.put("login.authenticate.ban", () -> {
            byte[] salt = new byte[16];
            String hash = client.AccountStore.hash("correct horse".toCharArray(), salt);
            StringBuilder out = new StringBuilder();
            Object[][] accounts = { { false, 0, null }, { true, 1, "Your account has been banned. Reason: test." }, { true, 0, null }, { true, 0, " " } };
            for (Object[] a : accounts) {
                for (String password : new String[] { "correct horse", "wrong" }) {
                    FakeJdbc db = new FakeJdbc().rows("SELECT id,name,password,banned", new Object[] { 9L, "tester", hash, a[0], a[1], a[2], null });
                    client.AccountStore.LoginResult r = (client.AccountStore.LoginResult) Reflect.call("client.AccountStore", "authenticate",
                            t(java.sql.Connection.class, String.class, char[].class), db.connection(), "tester", password.toCharArray());
                    out.append("banned=").append(a[0]).append(" greason=").append(a[1]).append(" pw=").append(password.length() > 5 ? "right" : "wrong")
                       .append(" -> status=").append(r.status).append(" id=").append(r.id);
                    if (r.ban != null) out.append(" code=").append(r.ban.reasonCode).append(" permanent=").append(r.ban.permanent).append(" message=").append(r.ban.publicMessage);
                    out.append('\n');
                }
            }
            FakeJdbc none = new FakeJdbc();
            client.AccountStore.LoginResult missing = (client.AccountStore.LoginResult) Reflect.call("client.AccountStore", "authenticate",
                    t(java.sql.Connection.class, String.class, char[].class), none.connection(), "nobody", "x".toCharArray());
            return out.append("missing -> status=").append(missing.status).append('\n').toString().getBytes(StandardCharsets.UTF_8);
        });
        c.put("autoban.disconnect.once", () -> {
            int[] closes = { 0 };
            client.MapleClient client = new client.MapleClient((body, reason) -> { }, message -> { }, 0, 1, 0);
            client.setDisconnector(() -> closes[0]++);
            boolean first = client.disconnect(), second = client.disconnect();
            return ("first=" + first + " second=" + second + " closes=" + closes[0] + " disconnected=" + client.isDisconnected() + "\n")
                    .getBytes(StandardCharsets.UTF_8);
        });
        c.put("autoban.pickup.vacRule", () -> withModes(vacLog(), () -> {
            Object item = Reflect.make("server.maps.MapleMapItem",
                    t(long.class, int.class, int.class, long.class, int.class, int.class, int.class, int.class, long.class, int.class, int.class, long.class),
                    0x400125L, 4000000, 2, 42L, 2, 0, 30, 150, 0x10L, 30, 150, 1700000000000L);
            StringBuilder out = new StringBuilder();
            int[][] cases = { { 30, 150, 30, 150 }, { 80, 150, 30, 150 }, { 81, 150, 30, 150 }, { 30, 150, 330, 150 }, { 30, 150, 331, 150 },
                    { 300, 150, 300, 150 } };
            for (int[] p : cases) {
                Object rule = Reflect.call("net.server.channel.handlers.ItemPickupHandler", "vacRule",
                        t(java.awt.Point.class, java.awt.Point.class, Reflect.type("server.maps.MapleMapItem")),
                        new java.awt.Point(p[0], p[1]), new java.awt.Point(p[2], p[3]), item);
                out.append(p[0]).append(',').append(p[1]).append('/').append(p[2]).append(',').append(p[3]).append('=').append(rule).append(' ');
            }
            Object request = Reflect.call("net.server.channel.handlers.ItemPickupHandler$Request", "read", t(tools.data.input.SeekableLittleEndianAccessor.class),
                    Reflect.slea(tools.PacketIO.unhex("2a030017f6a829000000005b015f000a004000d65ed95b01e20a1800e20a180023000000")));
            out.append("captured=").append(Reflect.field(request, "position"));
            return out.append('\n').toString().getBytes(StandardCharsets.UTF_8);
        }));
        // GM_SKILL: a GM book skill (800) of a character without the GM flag; a GM (also after /gmoff) may use it.
        c.put("autoban.gmSkill", () -> withModes(new Properties(), () -> {
            boolean[] closed = { false };
            client.MapleCharacter player = player(closed);
            client.MapleClient gmClient = new client.MapleClient((body, reason) -> { }, message -> { }, 0, 1, 0);
            java.util.Map<Integer, Integer> none = new java.util.TreeMap<>();
            client.MapleCharacter gm = new client.MapleCharacter(gmClient, (client.CharacterStore.Stored) Reflect.make("client.CharacterStore$Stored",
                    t(long.class, long.class, String.class, int.class, long.class, int.class, int.class, int.class, int.class, Map.class, Map.class,
                            Reflect.type("client.GameRuntimeStore$Snapshot"), boolean.class, int.class),
                    43L, 10L, "Gm", 1, 900000000L, 0, 0, 20000, 30000, none, none, PacketCases.snapshot(800, 50, 50, 5, 5), true, 0));
            gm.disableGm();
            StringBuilder out = new StringBuilder("mode=").append(client.autoban.AutobanFactory.GM_SKILL.mode());
            for (long skill : new long[] { 8001000L, 8001001L, 8001002L, 1001004L, 800L }) {
                out.append(' ').append(skill).append(":player=").append(client.autoban.AutobanFactory.isForbiddenGmSkill(player, skill))
                        .append(",gmoff=").append(client.autoban.AutobanFactory.isForbiddenGmSkill(gm, skill));
            }
            out.append(" rejectsPlayer=").append(client.autoban.AutobanFactory.GM_SKILL.rejects(player));
            return out.append('\n').toString().getBytes(StandardCharsets.UTF_8);
        }));
        // The captured Super Dragon Roar attack (2 targets, 1 hit each) against mobCount/attackCount limits.
        c.put("autoban.attack.counts", () -> withModes(new Properties(), () -> {
            Object attack = Reflect.call("net.server.channel.handlers.AbstractDealDamageHandler", "parseDamage",
                    t(tools.data.input.SeekableLittleEndianAccessor.class, boolean.class), Reflect.slea(tools.PacketIO.unhex(ItemCases.DRAGON_ROAR)), false);
            boolean[] closed = { false };
            client.MapleCharacter chr = player(closed);
            StringBuilder out = new StringBuilder();
            for (int[] limit : new int[][] { { 15, 1 }, { 1, 1 }, { 2, 0 }, { 0, 0 } }) {
                // 0 stands for a level without that Skill.wz key: no limit, no evidence.
                Object effect = SkillCases.effect(8001001, (limit[0] == 0 ? "" : "<int name=\"mobCount\" value=\"" + limit[0] + "\"/>")
                        + (limit[1] == 0 ? "" : "<int name=\"attackCount\" value=\"" + limit[1] + "\"/>") + "<int name=\"damage\" value=\"1000\"/>");
                List<?> found = (List<?>) Reflect.call("net.server.channel.handlers.AbstractDealDamageHandler", "checkAttack",
                        t(client.MapleCharacter.class, Reflect.type("net.server.channel.handlers.AbstractDealDamageHandler$Attack"), Reflect.type("server.MapleStatEffect")),
                        chr, attack, effect);
                out.append("mobCount=").append(limit[0]).append(" attackCount=").append(limit[1]).append(':');
                for (Object e : found) out.append(' ').append(describe((client.autoban.AutobanManager.Evidence) e));
                out.append(" rejected=").append(Reflect.call("net.server.channel.handlers.AbstractDealDamageHandler", "rejected", t(List.class), found)).append('\n');
            }
            out.append("basic=").append(((List<?>) Reflect.call("net.server.channel.handlers.AbstractDealDamageHandler", "checkAttack",
                    t(client.MapleCharacter.class, Reflect.type("net.server.channel.handlers.AbstractDealDamageHandler$Attack"), Reflect.type("server.MapleStatEffect")),
                    chr, attack, null)).size());
            return out.append('\n').toString().getBytes(StandardCharsets.UTF_8);
        }));
    }

    /** Runs the case with these autoban modes, then restores the example settings. */
    private static byte[] withModes(Properties modes, Callable<byte[]> body) throws Exception {
        client.autoban.AutobanFactory.configure(modes);
        try {
            return body.call();
        } finally {
            client.autoban.AutobanFactory.configure(constants.ServerConstants.getProperties());
        }
    }

    /** Item vac in log mode (its default is off). */
    private static Properties vacLog() {
        Properties p = new Properties();
        p.setProperty("autoban.short_item_vac", "log");
        p.setProperty("autoban.item_vac", "log");
        return p;
    }

    private static client.MapleCharacter player(boolean[] closed) throws Exception {
        client.MapleClient client = new client.MapleClient((body, reason) -> { }, message -> { }, 0, 1, 0);
        client.setDisconnector(() -> closed[0] = true);
        return new client.MapleCharacter(client, (client.CharacterStore.Stored) PacketCases.stored(42L));
    }

    private static client.autoban.AutobanManager.Evidence evidence(client.autoban.AutobanFactory rule, client.MapleCharacter chr) {
        return client.autoban.AutobanManager.Evidence.of(rule, chr, "test", "test", "test", false);
    }

    private static String describe(client.autoban.AutobanManager.Evidence e) {
        return e.rule + "[" + e.ids + "|" + e.observed + "|" + e.limits + "|" + e.action + "|v" + e.ruleVersion + "|account=" + e.accountId
                + "|character=" + e.characterId + "|map=" + e.mapId + "|channel=" + e.channel + "]";
    }
}
