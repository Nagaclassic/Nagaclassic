// Credits: NagasakiGG
package tools.test;

import static tools.test.Reflect.t;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * GM commands /item &lt;text&gt; and /mob &lt;text&gt;: names from the fixture String.wz images (nested Eqp and Etc
 * groups, Consume, Pet; Mob), case-insensitive, by ID.
 */
final class GmSearchCases {

    private GmSearchCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("gm.commandMenu", () -> client.command.ClassicGmCommands.menu().getBytes(StandardCharsets.UTF_8));
        c.put("gm.itemSearch", () -> WzCases.withFixtures(() -> search("items", "item", "item", "snail shell", "SWORD", "kitty", "bandana", "xyz")));
        c.put("gm.mobSearch", () -> WzCases.withFixtures(() -> search("mobs", "mob", "monster", "snail", "blue", "xyz")));
    }

    private static byte[] search(String names, String command, String kind, String... queries) throws Exception {
        Object table = Reflect.call("server.WzStringSearch", names, t());
        StringBuilder out = new StringBuilder();
        for (String query : queries) {
            out.append('/').append(command).append(' ').append(query).append('\n');
            for (Object line : (List<?>) Reflect.call("client.command.ClassicGmTestCommands", "searchLines", t(Map.class, String.class, String.class), table, query, kind)) {
                out.append("  ").append(line).append('\n');
            }
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }
}
