// Credits: NagasakiGG
package net.server.channel.handlers;

import client.CharacterStore;
import client.GameMasters;
import client.MapleCharacter;
import client.MapleClient;
import client.command.Commands;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import net.server.world.World;
import scripting.event.EventScriptManager;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.FieldPackets;

/**
 * Field chat (MoopleDEV GeneralchatHandler): u32 tick, text, u8 3. GM chat commands are in client.command.Commands.
 */
public final class GeneralchatHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            if (slea.available() < 7) {
                return false;
            }
            slea.readInt();
            byte[] message = readStringBytes(slea, 256);
            requireAvailable(slea, 1);
            if ((slea.readByte() & 255) != 3 || s.isInCashShop() || message.length == 0) {
                return false;
            }
            if (!Commands.execute(c, new String(message, StandardCharsets.UTF_8))) {
                broadcast(s, message);
            }
            return true;
        });
    }

    /** The chat line for the sender and every character on the same map, channel and event instance. */
    private static void broadcast(ClassicGameSession s, byte[] message) throws Exception {
        for (byte value : message) {
            if (value == 0) {
                throw new IOException("Chat contains a null byte");
            }
        }
        CharacterStore.Stored sender = s.currentCharacter();
        boolean gm = sender.gameMaster && GameMasters.enabled(sender.accountId) && !s.getPlayer().isGmDisabled();
        byte[] echo = FieldPackets.playerChat(sender.id, gm, message);
        s.getSend().packet(echo, "local_field_chat");
        for (MapleCharacter online : World.getInstance(0).getPlayerStorage().getAllCharacters()) {
            ClassicGameSession recipient = online.getClient().getGameSession();
            if (recipient == s || recipient.isInCashShop() || recipient.currentChannel() != s.currentChannel()
                    || recipient.currentCharacter().map != sender.map || !EventScriptManager.sameInstance(s, recipient)) {
                continue;
            }
            try {
                recipient.getSend().packet(echo, "local_field_chat");
            } catch (IOException unavailable) {
                /* A closing recipient cannot interrupt the sender. */
            }
        }
    }
}
