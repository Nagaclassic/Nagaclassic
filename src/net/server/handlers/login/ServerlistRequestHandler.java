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
 * happens in CharlistRequestHandler, when the client sends the token back. A logged-in client sends it from the character
 * selection ("Back", "Choose another world") and gets the world list again.
 */
public final class ServerlistRequestHandler extends AbstractMaplePacketHandler {


    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            byte[] plain = packet(slea);
            if (!c.isStartupComplete() || plain.length != 2) {
                throw new IOException("Unexpected world list re-request");
            }
            if (c.isLoggedIn()) {
                // "Back" or "Choose another world" on the character selection (MSCW 3.0.0 sender 0x141A01B40) sends this
                // request too and waits for the world list. The account stays logged in; the world and channel are
                // chosen again (SERVERSTATUS_REQUEST, CHARLIST_REQUEST).
                if (c.isRedirectIssued()) {
                    throw new IOException("World list after a channel redirect");
                }
                c.setChannel(-1);
                c.setWorldChecked(false);
                c.setCreationOpen(false);
                c.setCheckedName("");
                c.record("world_list_reopened");
                LoginPackets.sendWorldList(c);
                return true;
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
