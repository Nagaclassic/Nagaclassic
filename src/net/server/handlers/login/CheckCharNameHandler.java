// Credits: NagasakiGG
package net.server.handlers.login;

import client.AccountStore;
import client.MapleClient;
import java.io.IOException;
import java.util.Arrays;
import net.AbstractMaplePacketHandler;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.LoginPackets;

/**
 * CHECK_CHAR_NAME: reports whether a character name is free.
 */
public final class CheckCharNameHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            byte[] plain = packet(slea);
            if (c.getChannel() < 0 || !c.isCreationOpen()) {
                throw new IOException("Unexpected character name check state");
            }
            try {
                String name = ClassicCharacters.parseNameCheck(plain);
                boolean exists = AccountStore.characterNameExists(name);
                c.setCheckedName(exists ? "" : name);
                c.announce(LoginPackets.nameResult(name, exists), "local_character_name_result");
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
            return true;
        });
    }
}
