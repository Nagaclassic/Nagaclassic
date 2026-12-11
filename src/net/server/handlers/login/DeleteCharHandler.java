// Credits: NagasakiGG
package net.server.handlers.login;

import client.CharacterStore;
import client.MapleClient;
import java.io.IOException;
import java.sql.SQLException;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.AbstractMaplePacketHandler;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.LoginPackets;

/**
 * DELETE_CHAR: deletes a character of the account.
 */
public final class DeleteCharHandler extends AbstractMaplePacketHandler {

    private static final Logger LOG = Logger.getLogger(DeleteCharHandler.class.getName());

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            byte[] plain = packet(slea);
            if (c.getChannel() < 0 || c.isRedirectIssued()) {
                throw new IOException("Unexpected character deletion state");
            }
            long characterId = ClassicCharacters.parseDeletion(plain);
            boolean deleted;
            SQLException error = null;
            try {
                deleted = CharacterStore.delete(c.getAccID(), characterId);
            } catch (SQLException failure) {
                deleted = false;
                error = failure;
            }
            c.announce(LoginPackets.deletionResult(characterId, deleted), "local_character_delete_result");
            c.setCreationOpen(false);
            c.setCheckedName("");
            if (error != null) {
                // The console log keeps the reason; the client only shows its generic status-6 message.
                LOG.log(Level.WARNING, "Character " + characterId + " of account " + c.getAccID() + " could not be deleted", error);
                c.record("character_delete_failed_sql_state=" + error.getSQLState()
                        + " error=" + error.getErrorCode());
            } else if (!deleted) {
                LOG.warning("Character " + characterId + " of account " + c.getAccID()
                        + " was not deleted: not on this account, or the guild master of a guild");
            } else {
                c.record("deleted_character_id=" + characterId);
            }
            return true;
        });
    }
}
