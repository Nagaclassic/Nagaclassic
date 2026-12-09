// Credits: NagasakiGG
package net.server.channel.handlers;

import client.CharacterStore;
import client.ClassicBuddyStore;
import client.MapleClient;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import net.server.world.MapleParty;
import net.server.world.World;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.SocialPackets;

/**
 * Multi-recipient chat (C2S 0x017B @ 0x141258DA0 -> 0x1415AE2A0): /p (/party), /b (/buddy), /f (/friend), /gr (/group).
 */
public final class GroupChatHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession session = c.getGameSession();
        run(c, () -> {
            if (slea.available() < 5) {
                return false;
            }
            int kind = slea.readByte() & 255;
            int count = slea.readShort() & 0xffff;
            // Client encodes count=0 for guild (0x1415AE2A0), party members (<= MAX_MEMBERS) or buddy list entries.
            if (slea.available() < count * 4L + 2) {
                return false;
            }
            if (kind == SocialPackets.GROUP_CHAT_PARTY && count > MapleParty.MAX_MEMBERS) {
                return false;
            }
            if (kind == SocialPackets.GROUP_CHAT_GUILD && count != 0) {
                return false;
            }
            long[] recipientIds = new long[count];
            for (int i = 0; i < count; i++) {
                recipientIds[i] = slea.readInt() & 0xffffffffL;
            }
            // Client EncodeStr @ 0x140778F20 writes u16 length; packet framing bounds message bytes.
            String message = readString(slea, (int) (slea.available() - 2));
            requireAvailable(slea, 0);
            if (session.isInCashShop() || message.isEmpty() || message.indexOf('\0') >= 0) {
                return false;
            }
            if (kind == SocialPackets.GROUP_CHAT_PARTY) {
                MapleParty.broadcastChat(session, message);
                return true;
            }
            if (kind == SocialPackets.GROUP_CHAT_BUDDY) {
                return sendBuddyChat(session, recipientIds, message);
            }
            if (kind == SocialPackets.GROUP_CHAT_GUILD) {
                // Guild UI is disabled in Classic client (0x140272A40 returns 0).
                return true;
            }
            return false;
        });
    }

    private static boolean sendBuddyChat(ClassicGameSession senderSession, long[] recipientIds, String message) throws Exception {
        CharacterStore.Stored sender = senderSession.currentCharacter();
        List<ClassicBuddyStore.Contact> contacts = ClassicBuddyStore.list(sender.id);
        if (recipientIds.length > contacts.size()) {
            return false;
        }
        Set<Long> acceptedBuddies = new LinkedHashSet<>();
        for (ClassicBuddyStore.Contact contact : contacts) {
            if (contact.accepted) {
                acceptedBuddies.add(contact.id);
            }
        }
        byte[] packet = SocialPackets.groupChat(SocialPackets.GROUP_CHAT_BUDDY, sender.accountId, sender.id, sender.name, message);
        senderSession.sendSocial(packet, "local_buddy_chat");
        Set<Long> delivered = new LinkedHashSet<>();
        for (long targetId : recipientIds) {
            if (targetId == sender.id || !acceptedBuddies.contains(targetId) || !delivered.add(targetId)) {
                continue;
            }
            ClassicGameSession recipient = World.getInstance(0).getGameSession(targetId);
            if (recipient != null && !recipient.isInCashShop()) {
                try {
                    recipient.sendSocial(packet, "local_buddy_chat");
                } catch (IOException unavailable) {
                    // Closing buddy session cannot interrupt sender.
                }
            }
        }
        return true;
    }
}
