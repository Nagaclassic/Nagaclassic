// Credits: NagasakiGG
package tools.test;

import static tools.test.Reflect.t;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/** GM command /m &lt;text&gt;: map names from the fixture String.wz/Map.img, case-insensitive, by map ID. */
final class MapSearchCases {

    private MapSearchCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("gm.mapSearch", () -> WzCases.withFixtures(MapSearchCases::search));
        c.put("message.chatYellow", () -> Reflect.bytes("tools.packets.StatPackets", "chatMessage", t(int.class, String.class), 7, "10001000 - Victoria Road: Henesys"));
        c.put("message.chatSystem", () -> Reflect.bytes("tools.packets.StatPackets", "chatMessage", t(int.class, String.class), 11, "No map name contains \"xyz\"."));
    }

    private static byte[] search() throws Exception {
        StringBuilder out = new StringBuilder();
        for (String query : new String[] { "hene", "HENESYS town", "manager", "xyz" }) {
            out.append("/m ").append(query).append('\n');
            for (Object line : (List<?>) Reflect.call("client.command.Commands", "mapSearchLines", t(String.class), query)) {
                out.append("  ").append(line).append('\n');
            }
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }
}
