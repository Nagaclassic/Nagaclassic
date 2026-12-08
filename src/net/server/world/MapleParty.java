// Credits: NagasakiGG
package net.server.world;

import client.CharacterStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import net.server.channel.ClassicGameSession;
import scripting.event.EventScriptManager;
import tools.Pair;
import tools.data.output.PacketWriter;
import tools.packets.SocialPackets;

/**
 * A party of the world, as MoopleDEV's MapleParty: members, leader and the Classic party options (title and
 * two flags), plus the world's party registry and pending invitations. The party operation handlers drive it.
 */
public final class MapleParty {

    public static final int MAX_MEMBERS = 6;
    private static final int PARTY_INVITATION = 6, PARTY_SYNC = 0x0d, PARTY_CREATED = 0x0e;
    private static final int PARTY_LEFT = 0x10, PARTY_JOINED = 0x13, PARTY_CONFIGURED = 0x2d;
    private static final Object LOCK = new Object();
    private static final Map<Long, MapleParty> PARTIES = new HashMap<>();
    private static final Map<Long, Invitation> INVITATIONS = new HashMap<>();
    private static int nextPartyId = 1;

    final int id;
    final Map<Long, CharacterStore.Stored> members = new LinkedHashMap<>();
    Options options;
    long leader;
    long lastDisconnect = System.nanoTime();

    MapleParty(int id, Options options, CharacterStore.Stored leader) {
        this.id = id;
        this.options = options;
        this.leader = leader.id;
        members.put(leader.id, leader);
    }

    /** Title and the two option flags of the party dialog. */
    public static final class Options {

        final String title;
        final int first;
        final int second;

        public Options(String title, int first, int second) {
            this.title = title;
            this.first = first;
            this.second = second;
        }

        PacketWriter write(PacketWriter packet) {
            return SocialPackets.partyOptions(packet, title, first, second);
        }
    }

    private static final class Invitation {

        final MapleParty party;
        final long created = System.nanoTime();

        Invitation(MapleParty party) {
            this.party = party;
        }
    }

    /** On field entry: an existing party gets the current record and its state is sent. */
    public static void loggedOn(ClassicGameSession session) throws IOException {
        long owner = session.currentCharacter().id;
        byte[] partyState = null;
        synchronized (LOCK) {
            prune();
            MapleParty party = PARTIES.get(owner);
            if (party != null) {
                party.members.put(owner, session.currentCharacter());
                partyState = snapshot(SocialPackets.partyPacket(PARTY_SYNC).u8(1), party);
            }
        }
        if (partyState != null) {
            session.sendSocial(partyState, "local_party_snapshot");
        }
    }

    /** On disconnect: the party is kept for a while, pending invitations to the character expire. */
    public static void loggedOff(ClassicGameSession session) {
        synchronized (LOCK) {
            long owner = session.currentCharacter().id;
            MapleParty party = PARTIES.get(owner);
            if (party != null) {
                party.lastDisconnect = System.nanoTime();
            }
            INVITATIONS.remove(owner);
        }
    }

    /** Create (action 0) or configure (action 2) the leader's party. */
    public static void createOrConfigure(ClassicGameSession session, int action, Options options) throws IOException {
        CharacterStore.Stored leader = session.currentCharacter();
        byte[] result;
        List<ClassicGameSession> peers = new ArrayList<>();
        synchronized (LOCK) {
            prune();
            MapleParty party = PARTIES.get(leader.id);
            if (action == 2) {
                if (party == null || party.leader != leader.id) {
                    return;
                }
                party.options = options;
                result = options.write(SocialPackets.partyPacket(PARTY_CONFIGURED)).bytes();
                peers = peers(party, leader.id);
            } else if (party == null) {
                party = new MapleParty(nextPartyId++, options, leader);
                PARTIES.put(leader.id, party);
                result = partyCreated(party.id, options, leader, session.currentChannel());
            } else {
                result = snapshot(SocialPackets.partyPacket(PARTY_SYNC).u8(1), party);
            }
        }
        String reason = action == 2 ? "local_party_configured" : "local_party_created";
        session.sendSocial(result, reason);
        for (ClassicGameSession peer : peers) {
            sendPeer(peer, result, reason);
        }
    }

    public static void invite(CharacterStore.Stored sender, long target) {
        ClassicGameSession recipient = World.getInstance(0).getGameSession(target);
        if (recipient == null) {
            return;
        }
        int id;
        synchronized (LOCK) {
            prune();
            MapleParty party = PARTIES.get(sender.id);
            if (party == null || party.leader != sender.id || party.members.size() >= MAX_MEMBERS || PARTIES.containsKey(target) || INVITATIONS.containsKey(target)) {
                return;
            }
            INVITATIONS.put(target, new Invitation(party));
            id = party.id;
        }
        byte[] invite = SocialPackets.partyPacket(PARTY_INVITATION).u32(sender.accountId).u32(id).text(sender.name).u32(sender.level)
                                     .u32(sender.runtime.job).u32(0).bytes();
        sendPeer(recipient, invite, "local_party_invitation");
    }

    /** Answer to an invitation; status 5 accepts. */
    public static void answer(ClassicGameSession session, long id, int status) throws IOException {
        CharacterStore.Stored member = session.currentCharacter();
        byte[] result;
        List<ClassicGameSession> peers;
        synchronized (LOCK) {
            prune();
            Invitation invitation = INVITATIONS.get(member.id);
            if (invitation == null || invitation.party.id != id) {
                return;
            }
            INVITATIONS.remove(member.id);
            MapleParty party = invitation.party;
            if (status != 5 || PARTIES.containsKey(member.id) || party.members.size() >= MAX_MEMBERS || PARTIES.get(party.leader) != party
                || World.getInstance(0).getGameSession(party.leader) == null) {
                return;
            }
            peers = peers(party, member.id);
            party.members.put(member.id, member);
            PARTIES.put(member.id, party);
            result = snapshot(SocialPackets.partyPacket(PARTY_JOINED).text(member.name), party);
        }
        session.sendSocial(result, "local_party_joined");
        for (ClassicGameSession peer : peers) {
            sendPeer(peer, result, "local_party_joined");
        }
    }

    public static void leave(ClassicGameSession session) throws IOException {
        CharacterStore.Stored member = session.currentCharacter();
        byte[] result;
        List<ClassicGameSession> peers;
        synchronized (LOCK) {
            MapleParty party = PARTIES.remove(member.id);
            if (party == null) {
                return;
            }
            party.members.remove(member.id);
            if (party.leader == member.id) {
                INVITATIONS.values().removeIf(invite -> invite.party == party);
                party.leader = party.members.isEmpty() ? 0 : party.members.keySet().iterator().next();
            }
            peers = peers(party, member.id);
            result = snapshot(SocialPackets.partyPacket(PARTY_LEFT).u32(member.id).u8(1).u8(0).text(member.name), party);
        }
        session.sendSocial(result, "local_party_left");
        EventScriptManager.left(session);
        for (ClassicGameSession peer : peers) {
            sendPeer(peer, result, "local_party_left");
        }
    }

    /** Leader expels a party member (/partyexpel; PARTY_LEFT kicked=1 -> SP[267]/SP[270]). */
    public static void expel(ClassicGameSession session, long targetId) throws IOException {
        CharacterStore.Stored requester = session.currentCharacter();
        if (requester.id == targetId) {
            return;
        }
        byte[] result;
        CharacterStore.Stored kicked;
        List<ClassicGameSession> peers;
        synchronized (LOCK) {
            MapleParty party = PARTIES.get(requester.id);
            if (party == null || party.leader != requester.id) {
                return;
            }
            kicked = party.members.remove(targetId);
            if (kicked == null) {
                return;
            }
            PARTIES.remove(targetId);
            peers = peers(party, targetId);
            result = snapshot(SocialPackets.partyPacket(PARTY_LEFT).u32(kicked.id).u8(1).u8(1).text(kicked.name), party);
        }
        ClassicGameSession kickedSession = World.getInstance(0).getGameSession(targetId);
        if (kickedSession != null) {
            sendPeer(kickedSession, result, "local_party_expelled");
            EventScriptManager.left(kickedSession);
        }
        for (ClassicGameSession peer : peers) {
            sendPeer(peer, result, "local_party_expelled");
        }
    }

    /** Broadcasts party chat (/p / GroupChat kind=1) to the sender and online party members. */
    public static void broadcastChat(ClassicGameSession session, String message) throws IOException {
        CharacterStore.Stored sender = session.currentCharacter();
        byte[] packet;
        List<ClassicGameSession> peers;
        synchronized (LOCK) {
            MapleParty party = PARTIES.get(sender.id);
            if (party == null) {
                return;
            }
            peers = peers(party, sender.id);
            packet = SocialPackets.groupChat(SocialPackets.GROUP_CHAT_PARTY, sender.accountId, sender.id, sender.name, message);
        }
        session.sendSocial(packet, "local_party_chat");
        for (ClassicGameSession peer : peers) {
            if (!peer.isInCashShop()) {
                sendPeer(peer, packet, "local_party_chat");
            }
        }
    }

    /** Stable party IDs for damage/EXP snapshots; does not acquire any character/session/map monitor. */
    public static Map<Long, Integer> partyIds(java.util.Collection<Long> characterIds) {
        synchronized (LOCK) {
            Map<Long, Integer> result = new HashMap<>();
            for (long characterId : characterIds) {
                MapleParty party = PARTIES.get(characterId);
                result.put(characterId, party == null ? 0 : party.id);
            }
            return result;
        }
    }

    /** The other online party members on the same channel and map as the session (MoopleDEV getPartyMembersOnSameMap). */
    public static List<ClassicGameSession> membersOnMap(ClassicGameSession session) {
        CharacterStore.Stored character = session.currentCharacter();
        synchronized (LOCK) {
            MapleParty party = PARTIES.get(character.id);
            if (party == null) {
                return Collections.emptyList();
            }
            List<ClassicGameSession> result = new ArrayList<>();
            for (ClassicGameSession member : peers(party, character.id)) {
                if (member.inField() && member.currentChannel() == session.currentChannel() && member.currentCharacter().map == character.map) {
                    result.add(member);
                }
            }
            return result;
        }
    }

    /** Whether characterId is currently in a party and is its leader. */
    public static boolean isLeader(long characterId) {
        synchronized (LOCK) {
            MapleParty party = PARTIES.get(characterId);
            return party != null && party.leader == characterId;
        }
    }

    /** Current member count of characterId's party, or 0 if not in one. */
    public static int sizeOf(long characterId) {
        synchronized (LOCK) {
            MapleParty party = PARTIES.get(characterId);
            return party == null ? 0 : party.members.size();
        }
    }

    /**
     * Validates GMS-like PQ entry preconditions for {@code leader}: returns {@code "OK"},
     * {@code "NO_PARTY"}, {@code "NOT_LEADER"}, {@code "WRONG_SIZE"}, {@code "MISSING_MEMBER"}, or
     * {@code "WRONG_LEVEL"}.
     */
    public static String checkParty(ClassicGameSession leader, int minSize, int maxSize, int minLevel, int maxLevel) {
        CharacterStore.Stored character = leader.currentCharacter();
        synchronized (LOCK) {
            MapleParty party = PARTIES.get(character.id);
            if (party == null) {
                return "NO_PARTY";
            }
            if (party.leader != character.id) {
                return "NOT_LEADER";
            }
            int size = party.members.size();
            if (size < minSize || size > maxSize) {
                return "WRONG_SIZE";
            }
            List<ClassicGameSession> members = peers(party, 0);
            if (members.size() != size || members.stream().anyMatch(member ->
                    !member.inField() || member.currentChannel() != leader.currentChannel()
                    || member.currentCharacter().map != character.map)) {
                return "MISSING_MEMBER";
            }
            for (ClassicGameSession member : members) {
                int lv = member.getPlayer().getLevel();
                if (lv < minLevel || lv > maxLevel) {
                    return "WRONG_LEVEL";
                }
            }
            return "OK";
        }
    }

    /** Online/stored member IDs in the character's current party, or only the character ID if unpartied. */
    public static List<Long> memberIds(long characterId) {
        synchronized (LOCK) {
            MapleParty party = PARTIES.get(characterId);
            return party == null ? Collections.singletonList(characterId) : new ArrayList<>(party.members.keySet());
        }
    }

    /** The leader's party when all members (at least two) are online in the leader's field, else empty. */
    public static List<ClassicGameSession> eventParty(ClassicGameSession leader) {
        CharacterStore.Stored character = leader.currentCharacter();
        synchronized (LOCK) {
            MapleParty party = PARTIES.get(character.id);
            if (party == null || party.leader != character.id || party.members.size() < 2) {
                return Collections.emptyList();
            }
            List<ClassicGameSession> members = peers(party, 0);
            if (members.size() != party.members.size() || members.stream().anyMatch(member -> !member.inField() || member.currentChannel() != leader.currentChannel()
                || member.currentCharacter().map != character.map)) {
                return Collections.emptyList();
            }
            return members;
        }
    }

    private static List<ClassicGameSession> peers(MapleParty party, long owner) {
        List<ClassicGameSession> peers = new ArrayList<>();
        for (long member : party.members.keySet()) {
            ClassicGameSession peer = World.getInstance(0).getGameSession(member);
            if (member != owner && peer != null) {
                peers.add(peer);
            }
        }
        return peers;
    }

    private static void prune() {
        long now = System.nanoTime();
        INVITATIONS.values().removeIf(invite -> now - invite.created >= TimeUnit.SECONDS.toNanos(60));
        PARTIES.values().removeIf(party -> now - party.lastDisconnect >= TimeUnit.MINUTES.toNanos(10) && peers(party, 0).isEmpty());
    }

    static void sendPeer(ClassicGameSession recipient, byte[] packet, String reason) {
        try {
            recipient.sendSocial(packet, reason);
        } catch (IOException disconnected) {
            // The invitation or acceptance persists across a peer disconnect.
        }
    }

    static byte[] partyCreated(int id, Options options, CharacterStore.Stored leader, int channel) {
        return SocialPackets.partyCreated(id, options.title, options.first, options.second, leader, channel);
    }

    /** Members as they are now: an online member's current record and channel, else the stored one and -1. */
    static byte[] snapshot(PacketWriter out, MapleParty party) {
        List<Pair<CharacterStore.Stored, Integer>> members = new ArrayList<>();
        for (CharacterStore.Stored member : party.members.values()) {
            ClassicGameSession online = World.getInstance(0).getGameSession(member.id);
            members.add(new Pair<>(online == null ? member : online.currentCharacter(), online == null ? -1 : online.currentChannel()));
        }
        return SocialPackets.partySnapshot(out, party.id, members, party.leader, party.options.title, party.options.first, party.options.second);
    }
}
