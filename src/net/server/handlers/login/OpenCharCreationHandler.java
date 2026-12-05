// Credits: NagasakiGG
package net.server.handlers.login;

import client.MapleClient;
import java.io.IOException;
import net.AbstractMaplePacketHandler;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.LoginPackets;

/**
 * OPEN_CHARACTER_CREATION (Classic only): opens the new-character screen.
 */
public final class OpenCharCreationHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            byte[] plain = packet(slea);
            if (c.getChannel() < 0) {
                throw new IOException("Unexpected character creation-open state");
            }
            ClassicCharacters.parseCreationOpen(plain);
            c.announce(LoginPackets.creationOpenResult(), "local_character_creation_open");
            c.setCreationOpen(true);
            c.setCheckedName("");
            return true;
        });
    }
}
