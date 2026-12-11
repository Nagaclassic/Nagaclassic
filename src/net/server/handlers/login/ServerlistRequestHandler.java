// Credits: NagasakiGG
package net.server.handlers.login;

import client.MapleClient;
import java.io.IOException;
import net.AbstractMaplePacketHandler;
import net.server.LoginTransition;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.LoginPackets;

/**
 * Classic world list requests after returning from a channel (0x0080) or from character selection (0x0082).
 * The two request frames carry only their opcodes.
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
                // WORLD_LIST completion reopens world selection without ending the authenticated login.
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
