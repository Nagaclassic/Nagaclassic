// Credits: NagasakiGG
package tools.test;

import client.MapleClient;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import net.MapleServerHandler;
import tools.packets.LoginPackets;

/**
 * World list with a client world ID that differs from the internal world 0 (worldclientid0=80): the
 * world entry and its channel entries carry 80 (1BD1D11), so the world select draws the sign
 * UI/Login.img/ServerSelect/BtWorld/80 (120DC05); characters stay in the internal world 0.
 */
final class LoginWorldCases {

    private LoginWorldCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("login.world.clientId80", () -> withClientWorld(LoginWorldCases::returnToWorldList));
        c.put("login.world.statusAcceptsClientId", () -> withClientWorld(() -> (constants.ServerConstants.worldOfClientId(80) + " "
                + constants.ServerConstants.worldOfClientId(0)).getBytes(java.nio.charset.StandardCharsets.UTF_8)));

    }

    private static byte[] returnToWorldList() throws Exception {
        List<byte[]> sent = new ArrayList<>();
        MapleClient client = new MapleClient((packet, reason) -> sent.add(packet), event -> {}, 0, 1, 0);
        client.setStartupComplete(true);
        client.setLoggedIn(true);
        client.setAccID(42);
        client.setWorldChecked(true);
        client.setCreationOpen(true);
        client.setCheckedName("Previous");
        MapleServerHandler login = new MapleServerHandler();
        byte[] request = {(byte) 0x82, 0};
        if (!login.messageReceived(client, request)) {
            throw new AssertionError("Character selection return was not handled");
        }
        if (!client.isLoggedIn() || client.getAccID() != 42 || client.getChannel() != -1
                || client.isWorldChecked() || client.isCreationOpen() || !client.getCheckedName().isEmpty()) {
            throw new AssertionError("Character selection return did not reset selection within the same login");
        }
        byte[] end = {0x0b, 0, -1, 0, 0, -1, -1, -1, -1};
        if (sent.size() != 2 || !Arrays.equals(sent.get(0), LoginPackets.world(0)) || !Arrays.equals(sent.get(1), end)) {
            throw new AssertionError("Character selection return did not send a world entry followed by the terminator");
        }
        client.setRedirectIssued(true);
        try {
            login.messageReceived(client, request);
            throw new AssertionError("Character selection return was accepted after a redirect");
        } catch (IOException expected) {
            if (sent.size() != 2) {
                throw new AssertionError("Rejected character selection return sent packets", expected);
            }
        }
        return sent.get(0);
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
