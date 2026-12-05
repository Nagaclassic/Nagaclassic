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

    private static final int BUDDY_STATUS = 0x27, BUDDY_LOCATION_REPLY = 0x48;
    private static final int BUDDY_LIST = 0x15, BUDDY_INVITE = 0x1a, BUDDY_BYTES = 0x149;
    private static final int PARTY_CREATED = 0x0e, PARTY_MAX_MEMBERS = 6;

    public static byte[] buddyStatus(boolean hidden) {
        return new PacketWriter().opcode(SendOpcode.BUDDY_RESULT).u8(BUDDY_STATUS).u32(hidden ? 1 : 0).bytes();
    }

    public static byte[] buddyLocationResult(String name, int kind, long location) {
        return new PacketWriter().opcode(SendOpcode.BUDDY_LOCATION_RESULT).u8(BUDDY_LOCATION_REPLY)
                                 .text(name).u8(kind).u32(location).bytes();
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
