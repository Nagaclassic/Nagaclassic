// Credits: NagasakiGG
package tools.packets;

import client.CharacterStore;
import client.ClassicBuddyStore.Contact;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.ToIntFunction;
import net.SendOpcode;
import tools.Pair;
import tools.data.output.PacketWriter;

/**
 * Party and buddy packets. Callers pass the online state (channel, or -1 when offline or hidden), so
 * these builders need no live sessions.
 */
public final class SocialPackets {

    private SocialPackets() {
    }

    private static final int BUDDY_STATUS = 0x27, FIND_RESULT = 0x09, WHISPER_ACK = 0x0A,
            WHISPER_RECEIVE = 0x12, WHISPER_BLOCKED = 0x22, BUDDY_LOCATION_REPLY = 0x48,
            WHISPER_WARNING_ACK = 0x8A, WHISPER_WARNING_RECEIVE = 0x92;
    private static final int BUDDY_LIST = 0x15, BUDDY_INVITE = 0x1a, BUDDY_BYTES = 0x149;
    private static final int PARTY_CREATED = 0x0e, PARTY_MAX_MEMBERS = 6;
    public static final int GROUP_CHAT_BUDDY = 0, GROUP_CHAT_PARTY = 1, GROUP_CHAT_GUILD = 2;

    public static byte[] buddyStatus(boolean hidden) {
        return new PacketWriter().opcode(SendOpcode.BUDDY_RESULT).u8(BUDDY_STATUS).u32(hidden ? 1 : 0).bytes();
    }

    /** C2S 0x44 buddy location UI result (0x48 @ 0x14184AFD0 case 0). */
    public static byte[] buddyLocationResult(String name, int kind, long location) {
        return locationResult(BUDDY_LOCATION_REPLY, name, kind, location);
    }

    /** C2S 0x05 /find chat result (0x09 @ 0x14184AFD0 case 0). */
    public static byte[] findResult(String name, int kind, long location) {
        return locationResult(FIND_RESULT, name, kind, location);
    }

    private static byte[] locationResult(int mode, String name, int kind, long location) {
        return new PacketWriter().opcode(SendOpcode.BUDDY_LOCATION_RESULT).u8(mode)
                                 .text(name).u8(kind).u32(location).bytes();
    }

    /** Whisper send confirmation or miss (0x0A / 0x8A @ 0x14184AFD0 case 1). */
    public static byte[] whisperAck(boolean warning, String target, boolean found, boolean suppressHistory) {
        return new PacketWriter().opcode(SendOpcode.BUDDY_LOCATION_RESULT)
                                 .u8(warning ? WHISPER_WARNING_ACK : WHISPER_ACK)
                                 .u8(suppressHistory ? 1 : 0).text(target).u8(found ? 1 : 0).bytes();
    }

    /** Incoming whisper message (0x12 @ 0x14184AFD0 case 2; trailing item link @ 0x140962C20 and balloon @ 0x140965F50). */
    public static byte[] whisperReceive(long senderId, String senderName, int channel, boolean gameMaster, String message) {
        PacketWriter w = new PacketWriter().opcode(SendOpcode.BUDDY_LOCATION_RESULT)
                                           .u8(WHISPER_RECEIVE).u32(senderId).text(senderName).u32(0)
                                           .u8(channel & 0xff).u8(gameMaster ? 1 : 0).text(message);
        FieldPackets.writeEmptyItemLink(w);
        return w.u32(0).bytes();
    }

    /** Whisper blocked or unavailable reply (0x22 @ 0x14184AFD0 case 3). */
    public static byte[] whisperBlocked(String target, boolean notFound) {
        return new PacketWriter().opcode(SendOpcode.BUDDY_LOCATION_RESULT)
                                 .u8(WHISPER_BLOCKED).text(target).u8(notFound ? 1 : 0).bytes();
    }

    /** Incoming GM macro-warning whisper balloon (0x92 @ 0x14184AFD0 case 4). */
    public static byte[] whisperWarningReceive(String senderName, String message) {
        return new PacketWriter().opcode(SendOpcode.BUDDY_LOCATION_RESULT)
                                 .u8(WHISPER_WARNING_RECEIVE).text(senderName).u8(0).text(message).bytes();
    }

    /** Multi-recipient chat (0x01B7 @ 0x141849E60): kind (0=Buddy, 1=Party, 2=Guild), accountId, senderId, speaker, msg, ItemLink, 0. */
    public static byte[] groupChat(int kind, long accountId, long senderId, String senderName, String message) {
        PacketWriter w = new PacketWriter().opcode(SendOpcode.GROUP_CHAT)
                                           .u8(kind).u32(accountId).u32(senderId).text(senderName).text(message);
        FieldPackets.writeEmptyItemLink(w);
        return w.u32(0).bytes();
    }

    public static PacketWriter partyPacket(int action) {
        return new PacketWriter().opcode(SendOpcode.PARTY_RESULT).u8(action);
    }

    /** Party title and the two option flags, as the party dialog writes them. */
    public static PacketWriter partyOptions(PacketWriter packet, String title, int first, int second) {
        return packet.text(title).u8(first).u8(second);
    }

    public static byte[] partyCreated(int id, String title, int first, int second, CharacterStore.Stored leader, int channel) {
        PacketWriter out = partyPacket(PARTY_CREATED).u32(id).u8(0);
        out.u32(0).u32(0).u32(0).u16(0).u16(0);
        partyMember(out, leader, channel);
        return partyOptions(out, title, first, second).u32(leader.id).bytes();
    }

    /** Party state after an action header; members are (current record, channel or -1). */
    public static byte[] partySnapshot(PacketWriter out, int partyId, List<Pair<CharacterStore.Stored, Integer>> members, long leader,
            String title, int first, int second) {
        out.u32(partyId).u8(0);
        for (Pair<CharacterStore.Stored, Integer> member : members) {
            partyMember(out, member.getLeft(), member.getRight());
        }
        for (int i = members.size(); i < PARTY_MAX_MEMBERS; i++) {
            out.u32(0);
        }
        return partyOptions(out.u32(leader).u32(0).raw(new byte[144]), title, first, second).bytes();
    }

    public static void partyMember(PacketWriter out, CharacterStore.Stored member, int channel) {
        out.u32(member.id).text(member.name).u32(member.runtime.job).u32(0).u32(member.level).u32(channel);
        out.u8(0).u32(0).u64(0).raw(new byte[0x1e0]);
    }

    /** Accepted contacts, plus pending ones the owner did not request when includePending. */
    public static byte[] buddyList(List<Contact> contacts, long owner, boolean includePending, ToIntFunction<Contact> channelOf) {
        PacketWriter records = new PacketWriter();
        int count = 0;
        for (Contact contact : contacts) {
            if (!contact.accepted && (!includePending || contact.requestedBy == owner)) {
                continue;
            }
            records.raw(buddyRecord(contact, channelOf.applyAsInt(contact)));
            count++;
        }
        return new PacketWriter().opcode(SendOpcode.BUDDY_RESULT).u8(BUDDY_LIST).u32(count).raw(records.bytes())
                                 .bytes();
    }

    public static byte[] buddyInvite(Contact sender, int channel) {
        return new PacketWriter().opcode(SendOpcode.BUDDY_RESULT).u8(BUDDY_INVITE).u8(0).u32(sender.id)
                                 .u32(sender.account).text(sender.name).u32(sender.level).u32(sender.job).u32(0)
                                 .raw(buddyRecord(sender, channel)).bytes();
    }

    public static byte[] buddyRecord(Contact contact, int channel) {
        ByteBuffer record = ByteBuffer.allocate(BUDDY_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        record.putInt((int) contact.id);
        record.put(contact.name.getBytes(StandardCharsets.US_ASCII));
        record.put(0x11, (byte) (contact.accepted ? 0 : 1));
        record.putInt(0x12, channel);
        record.position(0x16);
        record.put(contact.group.getBytes(StandardCharsets.UTF_8));
        record.putInt(0x28, (int) contact.account);
        record.putInt(0x139, contact.level);
        record.putInt(0x13d, contact.job);
        return record.array();
    }
}
