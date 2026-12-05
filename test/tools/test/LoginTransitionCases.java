// Credits: NagasakiGG
package tools.test;

import static tools.test.Reflect.t;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Return to the login server after logout: the binding of account and client address is consumed once,
 * expires after 60 s, belongs to its address and token only, and names the world and channel left.
 */
final class LoginTransitionCases {

    private static final String OWNER = "net.server.LoginTransition";

    private LoginTransitionCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("login.transition.bindings", LoginTransitionCases::bindings);
        c.put("login.migration.replace", LoginTransitionCases::migrationReplace);
    }

    private static final String T1 = "0123456789abcdef", T2 = "fedcba9876543210";

    private static byte[] bindings() throws Exception {
        Path dir = Files.createTempDirectory("login-transition-test");
        Path pending = dir.resolve("login-transition-pending.properties").toAbsolutePath();
        StringBuilder out = new StringBuilder();
        try {
            issue(pending, 15, 0, 2, T1, "127.0.0.1", 1000);
            out.append("pending=").append(pending(pending, "127.0.0.1", 2000)).append(',').append(pending(pending, "127.0.0.2", 2000)).append('\n');
            out.append("once=").append(consume(pending, "127.0.0.1", T1, 2000)).append('\n');
            out.append("again=").append(consume(pending, "127.0.0.1", T1, 2000)).append('\n');
            issue(pending, 15, 0, 2, T1, "127.0.0.1", 1000);
            out.append("pendingExpired=").append(pending(pending, "127.0.0.1", 1000 + 60001)).append('\n');
            out.append("expired=").append(consume(pending, "127.0.0.1", T1, 1000 + 60001)).append('\n');
            out.append("expiredAgain=").append(consume(pending, "127.0.0.1", T1, 1000 + 60002)).append('\n');
            issue(pending, 15, 0, 2, T1, "127.0.0.1", 1000);
            out.append("otherAddress=").append(consume(pending, "192.168.0.7", T1, 2000)).append('\n');
            out.append("wrongToken=").append(consume(pending, "127.0.0.1", T2, 2000)).append('\n');
            out.append("afterWrongToken=").append(consume(pending, "127.0.0.1", T1, 2000)).append('\n');
            issue(pending, 15, 0, 1, T1, "192.168.0.7", 1000);
            issue(pending, 16, 0, 4, T2, "192.168.0.8", 1000);
            out.append("accountByAddress=").append(consume(pending, "192.168.0.8", T2, 2000)).append(';').append(consume(pending, "192.168.0.7", T1, 2000)).append('\n');
            issue(pending, 15, 0, 0, T1, "::1", 1000);
            out.append("ipv6=").append(consume(pending, "::1", T1, 2000)).append('\n');
            out.append("leftOver=").append(Files.exists(pending)).append('\n');
            out.append("tokenShape=").append(((String) Reflect.call(OWNER, "newToken", t())).matches("[0-9a-f]{16}")).append('\n');
            out.append("rerequest=").append(net.RecvOpcode.SERVERLIST_REREQUEST.getValue()).append('\n');
        } finally {
            Files.deleteIfExists(pending);
            Files.deleteIfExists(pending.resolveSibling(pending.getFileName() + ".lock"));
            Files.deleteIfExists(dir);
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void issue(Path pending, long account, int world, int channel, String token, String address, long now) throws Exception {
        Reflect.call(OWNER, "issue", t(Path.class, long.class, int.class, int.class, String.class, String.class, long.class), pending, account, world, channel, token, address, now);
    }

    private static boolean pending(Path pending, String address, long now) throws Exception {
        return (Boolean) Reflect.call(OWNER, "pending", t(Path.class, String.class, long.class), pending, address, now);
    }

    private static String consume(Path pending, String address, String token, long now) throws Exception {
        try {
            Object binding = Reflect.call(OWNER, "consume", t(Path.class, String.class, String.class, long.class), pending, address, token, now);
            Class<?> type = binding.getClass();
            return type.getField("accountId").get(binding) + "/" + type.getField("world").get(binding) + "/" + type.getField("channel").get(binding);
        } catch (Exception rejected) {
            Object reason = rejected.getClass().getField("reason").get(rejected);
            return "rejected:" + reason;
        }
    }

    /** A second character selection of the same account replaces its unused migration; another account waits. */
    private static byte[] migrationReplace() throws Exception {
        String owner = "net.server.channel.ClassicMigration";
        Path dir = Files.createTempDirectory("migration-test");
        Path pending = dir.resolve("channel-migration-pending.properties").toAbsolutePath();
        StringBuilder out = new StringBuilder();
        Class<?>[] issue = t(Path.class, long.class, long.class, int.class, long.class, long.class);
        try {
            Reflect.call(owner, "issue", issue, pending, 15L, 80L, 2, 111L, 1000L);
            Reflect.call(owner, "issue", issue, pending, 15L, 80L, 2, 222L, 2000L);
            out.append("sameAccount=replaced\n");
            try {
                Reflect.call(owner, "issue", issue, pending, 16L, 90L, 2, 333L, 3000L);
                out.append("otherAccount=replaced\n");
            } catch (Exception rejected) {
                out.append("otherAccount=").append(rejected.getClass().getField("reason").get(rejected)).append('\n');
            }
            out.append("pending=").append(new String(Files.readAllBytes(pending), StandardCharsets.US_ASCII).replaceAll("created_ms=\\d+", "created_ms=*")).append('\n');
        } finally {
            Files.deleteIfExists(pending);
            Files.deleteIfExists(pending.resolveSibling(pending.getFileName() + ".lock"));
            try (java.util.stream.Stream<Path> left = Files.list(dir)) {
                for (Path p : (Iterable<Path>) left::iterator) {
                    Files.deleteIfExists(p);
                }
            }
            Files.deleteIfExists(dir);
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }
}
