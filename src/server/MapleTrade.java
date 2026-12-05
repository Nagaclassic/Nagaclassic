// Credits: NagasakiGG
package server;

import client.CharacterStore;
import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.server.channel.ClassicGameSession;
import tools.packets.MiniRoomPackets;

/**
 * MoopleDEV MapleTrade: a trading room of two characters on one map. The owner opens it (slot 0) and invites a
 * partner, who joins in slot 1. One room per character; leaving the map or logging out closes it.
 *
 * Items, mesos and the confirmation still wait for the client requests of the trading dialog (those senders are in
 * the protected part of the client); until they are captured the room offers chat only.
 */
public final class MapleTrade {

    private static final Logger LOG = Logger.getLogger(MapleTrade.class.getName());
    private static final AtomicInteger SERIALS = new AtomicInteger(1);
    private static final Map<Long, MapleTrade> BY_CHARACTER = new ConcurrentHashMap<>();
    private static final Map<Integer, MapleTrade> BY_SERIAL = new ConcurrentHashMap<>();

    /** Leave reasons for EXIT (trading room OnLeave 2145B90 switches on reason - 1, 1..15). */
    public static final int EXIT_CLOSED = 2;

    private static final int MAX_USERS = 2;

    /** InviteResult code the client itself sends when it cannot answer (1C35760 -> 1C34E00 with 11). */
    public static final int INVITE_BUSY = 11;

    private final int serial = SERIALS.getAndIncrement();
    private final ClassicGameSession[] users = new ClassicGameSession[MAX_USERS];
    private long invited;
    private boolean closed;

    private MapleTrade(ClassicGameSession owner) {
        users[0] = owner;
    }

    public static MapleTrade of(ClassicGameSession session) {
        return BY_CHARACTER.get(session.currentCharacter().id);
    }

    /** CREATE with room type 1: the owner sees an empty trading room. */
    public static void startTrade(ClassicGameSession owner) throws IOException {
        if (of(owner) != null) {
            return;
        }
        MapleTrade trade = new MapleTrade(owner);
        BY_CHARACTER.put(owner.currentCharacter().id, trade);
        BY_SERIAL.put(trade.serial, trade);
        owner.sendSocial(MiniRoomPackets.enterResult(MiniRoomPackets.TRADE, MAX_USERS, 0, trade.records()), "local_trade_start");
    }

    /** INVITE: the partner must be online on the owner's map and not in a room of its own. */
    public static void inviteTrade(ClassicGameSession owner, long partnerId) throws IOException {
        MapleTrade trade = of(owner);
        if (trade == null || trade.users[0] != owner || trade.users[1] != null) {
            return;
        }
        ClassicGameSession partner = onSameMap(owner, partnerId);
        if (partner == null) {
            owner.sendSocial(MiniRoomPackets.inviteResult(1, ""), "local_trade_invite_missing");
            return;
        }
        if (of(partner) != null) {
            owner.sendSocial(MiniRoomPackets.inviteResult(2, partner.currentCharacter().name), "local_trade_invite_busy");
            return;
        }
        synchronized (trade) {
            trade.invited = partnerId;
        }
        partner.sendSocial(MiniRoomPackets.invite(MiniRoomPackets.TRADE, owner.currentCharacter(), trade.serial), "local_trade_invite");
    }

    /** VISIT with the serial of the invitation: the invited character joins in slot 1. */
    public static void visitTrade(ClassicGameSession partner, int serial) throws IOException {
        MapleTrade trade = BY_SERIAL.get(serial);
        if (trade == null || of(partner) != null) {
            partner.sendSocial(MiniRoomPackets.enterFailed(EXIT_CLOSED_ENTER, MiniRoomPackets.TRADE), "local_trade_gone");
            return;
        }
        ClassicGameSession owner;
        synchronized (trade) {
            owner = trade.users[0];
            if (trade.closed || trade.users[1] != null || trade.invited != partner.currentCharacter().id
                    || onSameMap(partner, owner.currentCharacter().id) == null) {
                owner = null;
            } else {
                trade.users[1] = partner;
                BY_CHARACTER.put(partner.currentCharacter().id, trade);
            }
        }
        if (owner == null) {
            partner.sendSocial(MiniRoomPackets.enterFailed(EXIT_CLOSED_ENTER, MiniRoomPackets.TRADE), "local_trade_refused");
            return;
        }
        partner.sendSocial(MiniRoomPackets.enterResult(MiniRoomPackets.TRADE, MAX_USERS, 1, trade.records()), "local_trade_enter");
        owner.sendSocial(MiniRoomPackets.visitor(1, partner.currentCharacter()), "local_trade_visitor");
    }

    /**
     * Enter error for a room that is gone. 1C34F60 shows a message for every code 6..0x26; this is the first one,
     * used until the message texts are mapped.
     */
    private static final int EXIT_CLOSED_ENTER = 6;

    /** INVITE_RESULT from the invited character: the owner gets the reason with the partner's name. */
    public static void declineTrade(ClassicGameSession partner, int serial, int reason) throws IOException {
        MapleTrade trade = BY_SERIAL.get(serial);
        if (trade == null) {
            return;
        }
        ClassicGameSession owner;
        synchronized (trade) {
            if (trade.invited != partner.currentCharacter().id) {
                return;
            }
            trade.invited = 0;
            owner = trade.users[0];
        }
        owner.sendSocial(MiniRoomPackets.inviteResult(reason, partner.currentCharacter().name), "local_trade_declined");
    }

    /** CHAT: everyone in the room sees the line under the speaker's slot. */
    public static void chat(ClassicGameSession speaker, String text) throws IOException {
        MapleTrade trade = of(speaker);
        if (trade == null) {
            return;
        }
        ClassicGameSession[] snapshot;
        int slot;
        synchronized (trade) {
            snapshot = trade.users.clone();
            slot = trade.slotOf(speaker);
        }
        if (slot < 0) {
            return;
        }
        byte[] packet = MiniRoomPackets.chat(slot, speaker.currentCharacter(), text);
        for (ClassicGameSession user : snapshot) {
            if (user != null) {
                user.sendSocial(packet, "local_trade_chat");
            }
        }
    }

    /** EXIT, map change or logout (MoopleDEV cancelTrade): the room closes for both. */
    public static void cancelTrade(ClassicGameSession session) {
        MapleTrade trade = of(session);
        if (trade == null) {
            return;
        }
        ClassicGameSession[] snapshot;
        synchronized (trade) {
            if (trade.closed) {
                return;
            }
            trade.closed = true;
            snapshot = trade.users.clone();
        }
        BY_SERIAL.remove(trade.serial);
        for (int slot = 0; slot < snapshot.length; slot++) {
            ClassicGameSession user = snapshot[slot];
            if (user == null) {
                continue;
            }
            BY_CHARACTER.remove(user.currentCharacter().id, trade);
            if (user == session) {
                continue;
            }
            try {
                // The receiver's own slot makes the client show the reason and close the dialog (2145B90).
                user.sendSocial(MiniRoomPackets.exit(slot, EXIT_CLOSED), "local_trade_closed");
            } catch (IOException failure) {
                LOG.log(Level.FINE, "Trade close could not be sent", failure);
            }
        }
    }

    private int slotOf(ClassicGameSession session) {
        for (int slot = 0; slot < users.length; slot++) {
            if (users[slot] == session) {
                return slot;
            }
        }
        return -1;
    }

    private synchronized java.util.List<CharacterStore.Stored> records() {
        CharacterStore.Stored[] out = new CharacterStore.Stored[users.length];
        for (int slot = 0; slot < users.length; slot++) {
            out[slot] = users[slot] == null ? null : users[slot].currentCharacter();
        }
        return Arrays.asList(out);
    }

    private static ClassicGameSession onSameMap(ClassicGameSession session, long otherId) {
        client.MapleCharacter other = net.server.world.World.getInstance(0).getPlayerStorage().getCharacterById(otherId);
        if (other == null || other.getClient() == null || other.getMap() == null || other.getMap() != session.getPlayer().getMap()) {
            return null;
        }
        ClassicGameSession found = other.getClient().getGameSession();
        return found != null && found.inField() ? found : null;
    }
}
