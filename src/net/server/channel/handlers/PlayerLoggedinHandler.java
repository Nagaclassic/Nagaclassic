// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleCharacter;
import client.MapleClient;
import java.io.IOException;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import net.server.channel.ClassicMigration;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * PLAYER_LOGGEDIN (Classic channel migration): consumes the one-time migration issued by the login
 * server and opens the field session. The server loop starts the heartbeat afterwards. A banned account is
 * refused (the connection ends), also with a migration issued before the ban.
 */
public final class PlayerLoggedinHandler extends AbstractMaplePacketHandler {

    @Override
    public boolean validateState(MapleClient c) {
        return !c.isLoggedIn();
    }

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            ClassicMigration.Request request = ClassicMigration.parse(packet(slea));
            ClassicMigration.Binding binding = ClassicMigration.consume(request);
            // A migration issued before a ban must not bring the account back in.
            if (client.AccountStore.activeName(binding.accountId) == null) {
                c.record("channel_migration_rejected=account_banned account_id=" + binding.accountId);
                throw new IOException("Channel migration of a banned or missing account");
            }
            c.setAccID(binding.accountId);
            MapleCharacter player = MapleCharacter.loadCharFromDB(binding.characterId, c, true);
            if (player == null) {
                throw new IOException("Channel character is not owned by the authenticated account");
            }
            c.setLoggedIn(true);
            c.setChannel(binding.channel);
            c.record("channel_migration_authenticated account_id=" + binding.accountId + " character_id=" + binding.characterId + " selected_channel=" + binding.channel);
            if (c.isFieldEntryEnabled()) {
                ClassicGameSession game = new ClassicGameSession(player, binding.channel, c.getSender()::packet);
                c.setGameSession(game);
                game.open();
            } else {
                c.record("channel_field_entry=pending_native_response");
            }
            return true;
        });
    }
}
