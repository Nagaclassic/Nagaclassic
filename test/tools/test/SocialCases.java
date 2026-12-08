// Credits: NagasakiGG
package tools.test;

import static tools.test.Reflect.make;
import static tools.test.Reflect.t;
import static tools.test.Reflect.type;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Party and buddy-list packets with nobody online (channel -1), so the bytes do not depend on live
 * sessions. Owners and method names are the only things a refactor may change here.
 */
final class SocialCases {

    static final String OWNER = "net.server.world.MapleParty";
    static final String BUDDIES = "client.BuddyList";

    private SocialCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("social.partyCreated", () -> partyCreated());
        c.put("social.partySnapshot", () -> partySnapshot());
        c.put("social.buddyList", () -> buddyList(false));
        c.put("social.buddyList.pending", () -> buddyList(true));
        c.put("social.buddyInvite", () -> invoke(BUDDIES, "buddyInvite", t(type("client.ClassicBuddyStore$Contact")), contact(77L, "Pal", true, 42L)));
        c.put("social.buddyList.online", () -> tools.packets.SocialPackets.buddyList(
                Arrays.asList((client.ClassicBuddyStore.Contact) contact(77L, "Pal", true, 42L), (client.ClassicBuddyStore.Contact) contact(80L, "Hidden", true, 42L)),
                42L, false, contact -> contact.id == 77L ? 2 : -1));
        c.put("social.partySnapshot.online", () -> tools.packets.SocialPackets.partySnapshot(
                tools.packets.SocialPackets.partyPacket(0x0d).u8(1), 7,
                Arrays.asList(new tools.Pair<>((client.CharacterStore.Stored) PacketCases.stored(42L), 0), new tools.Pair<>((client.CharacterStore.Stored) PacketCases.stored(62L), 3)),
                42L, "Hunting", 1, 0));
        // Mini rooms: trading room with two users, invite, chat, exit, trade meso.
        c.put("miniroom.enterResult.trade", () -> tools.packets.MiniRoomPackets.enterResult(1, 2, 1,
                Arrays.asList((client.CharacterStore.Stored) PacketCases.stored(42L), (client.CharacterStore.Stored) PacketCases.stored(62L))));
        c.put("miniroom.visitor", () -> tools.packets.MiniRoomPackets.visitor(1, (client.CharacterStore.Stored) PacketCases.stored(62L)));
        c.put("miniroom.invite", () -> tools.packets.MiniRoomPackets.invite(1, (client.CharacterStore.Stored) PacketCases.stored(42L), 5));
        c.put("miniroom.inviteResult.declined", () -> tools.packets.MiniRoomPackets.inviteResult(3, "Pal"));
        c.put("miniroom.chat", () -> tools.packets.MiniRoomPackets.chat(0, (client.CharacterStore.Stored) PacketCases.stored(42L), "hi"));
        c.put("miniroom.exit", () -> tools.packets.MiniRoomPackets.exit(1, 2));
        c.put("miniroom.tradeMeso", () -> tools.packets.MiniRoomPackets.tradeMeso(0, 1000L));
        c.put("social.findResult", () -> tools.packets.SocialPackets.findResult("Friend", 1, 100000000L));
        c.put("social.whisperAck", () -> tools.packets.SocialPackets.whisperAck(false, "Pal", true, false));
        c.put("social.whisperBlocked", () -> tools.packets.SocialPackets.whisperBlocked("Pal", false));
        c.put("social.whisperReceive", () -> tools.packets.SocialPackets.whisperReceive(42L, "Walker", 1, false, "hi"));
        c.put("social.whisperWarningReceive", () -> tools.packets.SocialPackets.whisperWarningReceive("Admin", "warn"));
    }

    static Object contact(long id, String name, boolean accepted, long requestedBy) throws Exception {
        Map<String, Object> row = new HashMap<>();
        row.put("id", id);
        row.put("account_id", 9L);
        row.put("name", name);
        row.put("group_name", "Default Group");
        row.put("level", 21);
        row.put("job", 100);
        row.put("requested_by", requestedBy);
        row.put("accepted", accepted);
        ResultSet rs = (ResultSet) Proxy.newProxyInstance(SocialCases.class.getClassLoader(), new Class<?>[] { ResultSet.class },
                (proxy, method, args) -> row.get((String) args[0]));
        return make("client.ClassicBuddyStore$Contact", t(ResultSet.class), rs);
    }

    static Object options() throws Exception {
        return make(OWNER + "$Options", t(String.class, int.class, int.class), "Hunting", 1, 0);
    }

    private static byte[] partyCreated() throws Exception {
        return invoke(OWNER, "partyCreated", t(int.class, type(OWNER + "$Options"), type("client.CharacterStore$Stored"), int.class),
                7, options(), PacketCases.stored(42L), 2);
    }

    private static byte[] partySnapshot() throws Exception {
        Object party = make(OWNER, t(int.class, type(OWNER + "$Options"), type("client.CharacterStore$Stored")), 7, options(), PacketCases.stored(42L));
        @SuppressWarnings("unchecked")
        Map<Long, Object> members = (Map<Long, Object>) field(party, "members");
        members.put(62L, PacketCases.stored(62L));
        Object writer = new tools.data.output.PacketWriter().opcode(net.SendOpcode.PARTY_RESULT).u8(0x0d).u8(1);
        return invoke(OWNER, "snapshot", t(tools.data.output.PacketWriter.class, type(OWNER)), writer, party);
    }

    private static byte[] buddyList(boolean includePending) throws Exception {
        List<Object> contacts = Arrays.asList(contact(77L, "Pal", true, 42L), contact(78L, "Asked", false, 42L), contact(79L, "Asker", false, 79L));
        return invoke(BUDDIES, "buddyList", t(List.class, long.class, boolean.class), contacts, 42L, includePending);
    }

    static byte[] invoke(String owner, String name, Class<?>[] types, Object... args) throws Exception {
        return Reflect.bytes(owner, name, types, args);
    }

    private static Object field(Object target, String name) throws Exception {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    @SuppressWarnings("unused")
    private static Method unused() {
        return null;
    }
}
