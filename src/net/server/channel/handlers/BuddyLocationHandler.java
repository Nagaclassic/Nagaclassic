// Credits: NagasakiGG
package net.server.channel.handlers;

import client.BuddyList;
import client.ClassicBuddyStore;
import client.ClassicBuddyStore.Contact;
import client.GameMasters;
import client.MapleCharacter;
import client.MapleClient;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import net.server.world.World;
import scripting.event.EventScriptManager;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.SocialPackets;

/**
 * Handles buddy location (0x44), /find (0x05), whisper (0x06), client-side whisper block bounce (0x22)
 * and GM anti-macro warning whisper (0x86) on C2S 0x017D.
 */
public final class BuddyLocationHandler extends AbstractMaplePacketHandler {

    private static final int FIND = 0x05, WHISPER = 0x06, WHISPER_BLOCKED = 0x22,
            BUDDY_LOCATION = 0x44, WHISPER_WARNING = 0x86;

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
        int op = slea.readByte() & 255;
        switch (op) {
            case FIND:
                return handleFind(session, slea);
            case WHISPER:
            case WHISPER_WARNING:
                return handleWhisper(session, slea, op == WHISPER_WARNING);
            case WHISPER_BLOCKED:
                return handleWhisperBlocked(session, slea);
            case BUDDY_LOCATION:
                return handleBuddyLocation(session, slea);
            default:
                return false;
        }
    }

    private static boolean handleFind(ClassicGameSession session, SeekableLittleEndianAccessor slea) throws Exception {
        if (slea.available() < 6) {
            throw new IOException("Truncated find request");
        }
        slea.readInt(); // Client tick; server session state supplies location.
        String name = readText(slea, 256);
        requireAvailable(slea, 0);
        MapleCharacter found = findWorldTarget(name);
        ClassicGameSession target = found == null ? null : found.getClient().getGameSession();
        int kind = 4;
        long location = 0;
        String replyName = name;
        if (target != null && !target.buddyHidden() && EventScriptManager.sameInstance(session, target)) {
            replyName = found.getName();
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
        session.sendSocial(SocialPackets.findResult(replyName, kind, location), "local_find_result");
        return true;
    }

    private static boolean handleWhisper(ClassicGameSession session, SeekableLittleEndianAccessor slea, boolean warning) throws Exception {
        if (slea.available() < 8) {
            throw new IOException("Truncated whisper request");
        }
        slea.readInt(); // Client tick.
        String name = readText(slea, 256);
        String message = readText(slea, 256);
        requireAvailable(slea, 0);
        if (message.isEmpty()) {
            return false;
        }
        boolean senderGm = session.currentCharacter().gameMaster
                && GameMasters.enabled(session.currentCharacter().accountId)
                && !session.getPlayer().isGmDisabled();
        if (warning && !senderGm) {
            return false;
        }
        MapleCharacter found = findWorldTarget(name);
        ClassicGameSession target = found == null ? null : found.getClient().getGameSession();
        if (target == null || target == session || target.buddyHidden() || !target.inField()
                || !EventScriptManager.sameInstance(session, target)) {
            session.sendSocial(SocialPackets.whisperAck(warning, name, false, true), "local_whisper_ack");
            return true;
        }
        if (!warning) {
            found.noteWhisperFrom(session.currentCharacter().id);
        }
        session.sendSocial(SocialPackets.whisperAck(warning, found.getName(), true, false), "local_whisper_ack");
        byte[] incoming = warning
                ? SocialPackets.whisperWarningReceive(session.currentCharacter().name, message)
                : SocialPackets.whisperReceive(session.currentCharacter().id, session.currentCharacter().name,
                        session.currentChannel(), senderGm, message);
        try {
            target.sendSocial(incoming, warning ? "local_whisper_warning" : "local_whisper_receive");
        } catch (IOException disconnected) {
            /* Ignore concurrent disconnect of whisper recipient after ack. */
        }
        return true;
    }

    private static boolean handleWhisperBlocked(ClassicGameSession session, SeekableLittleEndianAccessor slea) throws Exception {
        if (slea.available() < 6) {
            throw new IOException("Truncated whisper block reply");
        }
        slea.readInt();
        String senderName = readText(slea, 256);
        requireAvailable(slea, 0);
        MapleCharacter origin = findWorldTarget(senderName);
        ClassicGameSession target = origin == null ? null : origin.getClient().getGameSession();
        if (target != null && target != session && target.inField() && session.getPlayer().consumeWhisperFrom(origin.getId())) {
            try {
                target.sendSocial(SocialPackets.whisperBlocked(session.currentCharacter().name, false), "local_whisper_blocked");
            } catch (IOException disconnected) {
                /* Ignore concurrent disconnect of original whisperer. */
            }
        }
        return true;
    }

    private static boolean handleBuddyLocation(ClassicGameSession session, SeekableLittleEndianAccessor slea) throws Exception {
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

    private static MapleCharacter findWorldTarget(String name) {
        return name.matches("[A-Za-z0-9]{3,12}")
                ? World.getInstance(0).getPlayerStorage().getCharacterByName(name)
                : null;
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
