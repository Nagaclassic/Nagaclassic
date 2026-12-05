// Credits: NagasakiGG
package net.server.channel.handlers;

import client.BuddyList;
import client.CharacterStore;
import client.ClassicBuddyStore;
import client.ClassicBuddyStore.Contact;
import client.MapleClient;
import java.io.IOException;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.SocialPackets;

/**
 * Buddy list operations: add (character request), accept, delete, hide and show.
 */
public final class BuddylistModifyHandler extends AbstractMaplePacketHandler {

    private static final int BUDDY_ADD = 1, BUDDY_ACCEPT = 2;
    // Observed from the Classic client's "remove buddy": u32 buddy ID, then the group name.
    private static final int BUDDY_DELETE = 4;
    private static final int BUDDY_HIDE = 0x0f, BUDDY_SHOW = 0x10;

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
            throw new IOException("Missing buddy operation");
        }
        long owner = session.currentCharacter().id;
        int action = slea.readByte() & 255;
        if (action == BUDDY_HIDE || action == BUDDY_SHOW) {
            if (slea.available() > 0) {
                throw new IOException("Invalid buddy status request");
            }
            boolean hidden = action == BUDDY_HIDE;
            session.setBuddyHidden(hidden);
            session.sendSocial(SocialPackets.buddyStatus(hidden), "local_buddy_status");
            BuddyList.updatePresence(session);
            return true;
        }
        if (action == BUDDY_ADD) {
            String name = BuddyLocationHandler.readText(slea, 12);
            String group = BuddyLocationHandler.readText(slea, 16);
            if (slea.available() != 5) {
                throw new IOException("Invalid character buddy request");
            }
            if (group.isEmpty()) {
                group = ClassicBuddyStore.DEFAULT_GROUP;
            }
            CharacterStore.Stored target = name.matches("[A-Za-z0-9]{3,12}") ? CharacterStore.findByName(name) : null;
            if (target != null && ClassicBuddyStore.request(owner, target.id, group)) {
                ClassicGameSession recipient = BuddyList.online(target.id);
                if (recipient != null) {
                    for (Contact contact : ClassicBuddyStore.list(target.id)) {
                        if (contact.id == owner && !contact.accepted) {
                            BuddyList.send(recipient, BuddyList.buddyInvite(contact), "local_buddy_invitation");
                            break;
                        }
                    }
                }
            }
        } else if (action == BUDDY_ACCEPT) {
            if (slea.available() != 4) {
                throw new IOException("Invalid buddy acceptance");
            }
            long sender = slea.readInt() & 0xffffffffL;
            if (ClassicBuddyStore.accept(owner, sender)) {
                ClassicGameSession requester = BuddyList.online(sender);
                if (requester != null) {
                    BuddyList.send(requester, BuddyList.buddyList(ClassicBuddyStore.list(sender), sender, true), "local_buddy_list");
                }
            }
        } else if (action == BUDDY_DELETE) {
            if (slea.available() < 6) {
                throw new IOException("Invalid buddy deletion");
            }
            long buddy = slea.readInt() & 0xffffffffL;
            BuddyLocationHandler.readText(slea, 16);
            if (slea.available() > 0) {
                throw new IOException("Invalid buddy deletion");
            }
            if (ClassicBuddyStore.remove(owner, buddy)) {
                ClassicGameSession former = BuddyList.online(buddy);
                if (former != null) {
                    BuddyList.send(former, BuddyList.buddyList(ClassicBuddyStore.list(buddy), buddy, true), "local_buddy_list");
                }
            }
        } else {
            return false;
        }
        session.sendSocial(BuddyList.buddyList(ClassicBuddyStore.list(owner), owner, true), "local_buddy_list");
        return true;
    }
}
