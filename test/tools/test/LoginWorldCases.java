// Credits: NagasakiGG
package tools.test;

import java.util.Map;
import java.util.concurrent.Callable;

/**
 * World list with a client world ID that differs from the internal world 0 (worldclientid0=80): the
 * world entry and its channel entries carry 80 (1BD1D11), so the world select draws the sign
 * UI/Login.img/ServerSelect/BtWorld/80 (120DC05); characters stay in the internal world 0.
 */
final class LoginWorldCases {

    private LoginWorldCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("login.world.clientId80", () -> withClientWorld(() -> tools.packets.LoginPackets.world(0)));
        c.put("login.world.statusAcceptsClientId", () -> withClientWorld(() -> (constants.ServerConstants.worldOfClientId(80) + " "
                + constants.ServerConstants.worldOfClientId(0)).getBytes(java.nio.charset.StandardCharsets.UTF_8)));

    }

    private static byte[] withClientWorld(Callable<byte[]> body) throws Exception {
        constants.ServerConstants.getProperties();
        int[] ids = constants.ServerConstants.WORLD_CLIENT_IDS;
        String[] names = constants.ServerConstants.WORLD_NAMES;
        constants.ServerConstants.WORLD_CLIENT_IDS = new int[] { 80 };
        constants.ServerConstants.WORLD_NAMES = new String[] { "Windia" };
        try {
            return body.call();
        } finally {
            constants.ServerConstants.WORLD_CLIENT_IDS = ids;
            constants.ServerConstants.WORLD_NAMES = names;
        }
    }
}
