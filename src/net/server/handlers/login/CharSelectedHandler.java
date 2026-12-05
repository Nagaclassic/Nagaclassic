// Credits: NagasakiGG
package net.server.handlers.login;

import client.CharacterStore;
import client.MapleClient;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.SecureRandom;
import java.util.Arrays;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicMigration;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.LoginPackets;

/**
 * CHAR_SELECT (local patched client): issues a one-time channel migration and redirects to the channel server.
 */
public final class CharSelectedHandler extends AbstractMaplePacketHandler {

    private static final SecureRandom MIGRATION_RANDOM = new SecureRandom();

    @Override
    public boolean validateState(MapleClient c) {
        // An unconfigured local selection port ignores the request before any state check.
        return true;
    }

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            byte[] plain = packet(slea);
            int length = plain.length;
            if (c.getLocalSelectPort() == 0) {
                return false;
            }
            if (!c.isLoggedIn() || c.getChannel() < 0 || c.isCreationOpen() || c.isRedirectIssued() || length != 6) {
                throw new IOException("Unexpected local character selection");
            }
            long characterId = Integer.toUnsignedLong(ByteBuffer.wrap(plain, 2, 4).order(ByteOrder.LITTLE_ENDIAN).getInt());
            if (characterId == 0 || CharacterStore.find(c.getAccID(), characterId) == null) {
                throw new IOException("Selected character is not owned by the account");
            }
            long token = Integer.toUnsignedLong(MIGRATION_RANDOM.nextInt());
            long seed = Integer.toUnsignedLong(MIGRATION_RANDOM.nextInt());
            byte[] redirect = LoginPackets.redirect(characterId, c.getLocalSelectPort(), token, seed);
            ClassicMigration.issue(c.getAccID(), characterId, c.getChannel(), token);
            try {
                c.announce(redirect, "local_character_channel_redirect");
                c.setRedirectIssued(true);
            } catch (IOException failure) {
                try {
                    ClassicMigration.cancel(c.getAccID(), characterId, token);
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw failure;
            } finally {
                Arrays.fill(redirect, (byte) 0);
            }
            return true;
        });
    }
}
