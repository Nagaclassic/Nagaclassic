// Credits: NagasakiGG
package net.server.channel.handlers;

import client.BuddyList;
import client.ClassicBuddyStore;
import client.ClassicBuddyStore.Contact;
import client.MapleClient;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import scripting.event.EventScriptManager;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.SocialPackets;

/**
 * Where is my buddy: map (same channel), channel, cash shop or unknown.
 */
public final class BuddyLocationHandler extends AbstractMaplePacketHandler {

    private static final int BUDDY_LOCATION = 0x44;

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            if (s.isInCashShop()) {
                return false;
            }
            return handle(s, slea);
        });
    }

    private static boolean handle(ClassicGameSession session, SeekableLittleEndianAccessor slea) throws Exception {
        if (slea.available() == 0) {
            throw new IOException("Missing buddy location operation");
        }
        if ((slea.readByte() & 255) != BUDDY_LOCATION) {
            return false;
        }
        if (slea.available() < 6) {
            throw new IOException("Truncated buddy location request");
        }
        slea.readInt(); // Client tick; location is determined from the server session.
        String name = readText(slea, 12);
        if (slea.available() > 0 || !name.matches("[A-Za-z0-9]{3,12}")) {
            throw new IOException("Invalid buddy location request");
        }
        Contact contact = ClassicBuddyStore.acceptedContact(session.currentCharacter().id, name);
        ClassicGameSession target = contact == null ? null : BuddyList.online(contact.id);
        int kind = 4;
        long location = 0;
        if (target != null && !target.buddyHidden() && EventScriptManager.sameInstance(session, target)) {
            if (!target.inField()) {
                kind = 2; // Cash shop.
            } else if (target.currentChannel() != session.currentChannel()) {
                kind = 3;
                location = target.currentChannel();
            } else {
                kind = 1;
                location = target.currentCharacter().map;
            }
        }
        session.sendSocial(SocialPackets.buddyLocationResult(name, kind, location), "local_buddy_location");
        return true;
    }

    /** u16-prefixed UTF-8 string of at most {@code limit} bytes without NUL. */
    static String readText(SeekableLittleEndianAccessor slea, int limit) throws IOException {
        if (slea.available() < 2) {
            throw new IOException("Truncated buddy string");
        }
        int length = slea.readShort() & 0xffff;
        if (length > limit || length > slea.available()) {
            throw new IOException("Invalid buddy string length");
        }
        String result = new String(slea.read(length), StandardCharsets.UTF_8);
        if (result.indexOf('\0') >= 0) {
            throw new IOException("Invalid buddy string");
        }
        return result;
    }
}
