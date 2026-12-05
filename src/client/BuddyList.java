// Credits: NagasakiGG
package client;

import client.ClassicBuddyStore.Contact;
import java.io.IOException;
import java.sql.SQLException;
import java.util.List;
import net.server.channel.ClassicGameSession;
import net.server.world.World;
import tools.packets.SocialPackets;

/**
 * A character's buddy list, as MoopleDEV's BuddyList: the persisted contacts (ClassicBuddyStore) and the
 * presence updates (World.loggedOn/loggedOff in MoopleDEV) that tell online buddies a contact's channel.
 */
public final class BuddyList {

    private BuddyList() {
    }

    /** On field entry: hidden status, the list and pending invitations, then presence to the buddies. */
    public static void loggedOn(ClassicGameSession session) throws Exception {
        long owner = session.currentCharacter().id;
        try {
            List<Contact> contacts = ClassicBuddyStore.list(owner);
            session.sendSocial(SocialPackets.buddyStatus(session.buddyHidden()), "local_buddy_status");
            session.sendSocial(buddyList(contacts, owner, false), "local_buddy_list");
            for (Contact contact : contacts) {
                if (!contact.accepted && contact.requestedBy != owner) {
                    session.sendSocial(buddyInvite(contact), "local_buddy_invitation");
                }
            }
        } catch (SQLException unavailable) {
            // Buddy storage must not prevent field entry.
            System.err.println("Classic buddy list unavailable: " + unavailable.getSQLState());
        }
        updatePresence(session);
    }

    /** Refresh accepted contacts after connecting, disconnecting, hiding or changing channels. */
    public static void updatePresence(ClassicGameSession session) {
        long owner = session.currentCharacter().id;
        try {
            for (Contact contact : ClassicBuddyStore.list(owner)) {
                if (contact.accepted) {
                    ClassicGameSession peer = online(contact.id);
                    if (peer != null) {
                        send(peer, buddyList(ClassicBuddyStore.list(contact.id), contact.id, true), "local_buddy_presence");
                    }
                }
            }
        } catch (Exception unavailable) {
            // Presence notifications must not prevent entering or leaving a field.
            System.err.println("Classic buddy presence unavailable: " + unavailable.getClass().getSimpleName());
        }
    }

    public static byte[] buddyList(List<Contact> contacts, long owner, boolean includePending) {
        return SocialPackets.buddyList(contacts, owner, includePending, BuddyList::channel);
    }

    public static byte[] buddyInvite(Contact sender) {
        return SocialPackets.buddyInvite(sender, channel(sender));
    }

    /** The channel a contact appears on in the buddy list: -1 when offline or hidden. */
    static int channel(Contact contact) {
        ClassicGameSession online = online(contact.id);
        return online == null || online.buddyHidden() ? -1 : online.currentChannel();
    }

    public static ClassicGameSession online(long characterId) {
        return World.getInstance(0).getGameSession(characterId);
    }

    public static void send(ClassicGameSession recipient, byte[] packet, String reason) {
        try {
            recipient.sendSocial(packet, reason);
        } catch (IOException disconnected) {
            // The request or acceptance persists across a peer disconnect.
        }
    }
}
