// Credits: NagasakiGG
package net.server.handlers.login;

import client.MapleClient;
import java.io.IOException;
import net.AbstractMaplePacketHandler;
import net.server.LoginTransition;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.LoginPackets;

/**
 * SERVERLIST_REREQUEST (MoopleDEV ServerlistRequestHandler). After RETURN_TO_LOGIN the Classic client keeps
 * its string (CWvsContext+3318, 18.11 +3200), skips the password dialog and opens the world selection
 * (CLogin step 2). It then sends this empty request (06.11 1BE1150, 18.11 1B4CF10) and waits for the world
 * list, whose handler (1BD1CC0) clears the pending flag CLogin+D4. The world list is public; the login itself
 * happens in CharlistRequestHandler, when the client sends the token back.
 */
public final class ServerlistRequestHandler extends AbstractMaplePacketHandler {

    @Override
    public boolean validateState(MapleClient c) {
        return !c.isLoggedIn();
    }

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            byte[] plain = packet(slea);
            if (!c.isStartupComplete() || plain.length != 2) {
                throw new IOException("Unexpected world list re-request");
            }
            if (!LoginTransition.pending(c.getRemoteAddress())) {
                // No return from a channel for this address: the request stays unanswered.
                c.record("login_transition_rejected reason=MISSING");
                return true;
            }
            c.setTransitionPending(true);
            LoginPackets.sendWorldList(c);
            return true;
        });
    }
}
