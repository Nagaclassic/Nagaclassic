// Credits: NagasakiGG
package net.server.handlers;

import client.MapleClient;
import net.AbstractMaplePacketHandler;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * CHANGE_LANGUAGE (login and channel): acknowledges the client's language preference.
 */
public final class ChangeLanguageHandler extends AbstractMaplePacketHandler {

    @Override
    public boolean validateState(MapleClient c) {
        // Accepted before login, as in the original login and channel flows.
        return true;
    }

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> ClassicLanguage.handle(packet(slea), c.getSender()));
    }
}
