// Credits: NagasakiGG
package tools.packets;

import client.GuildStore;
import constants.ClassicFormulas;
import java.util.function.LongPredicate;
import net.SendOpcode;
import tools.data.output.PacketWriter;

/**
 * Guild packets (S2C 0x00AA, MSCW 3.0.0 dispatcher 0x142C4FF90, one u8 subtype each).
 */
public final class GuildPackets {

    private GuildPackets() {
    }

    /** Subtypes of 0x00AA. */
    private static final int GUILD_INFO = 0x00, EMBLEM_CHANGED = 0x07, MEMBER_ONLINE = 0x0A, MEMBER_OFFLINE = 0x0B,
            REQUEST_FAILED = 0x10, CONTRACT = 0x13;

    /** Contract kinds of subtype 0x13 (0x140265E60): 0 = founding contract, 4 = emblem editor. */
    public static final int CONTRACT_CREATE = 0, CONTRACT_EMBLEM = 4;

    /** "No time" of the client's member records (0x142C51E90). */
    private static final long NO_TIME = 94354848000000000L;
    private static final int RANKS = 5, NOTICES = 3;

    /**
     * Guild record (0x1403AE5E0): id, name, leader, capacity, emblem, 3 notices, description, founded,
     * 5 rank names (empty = client default), 5 rank permission words, tag expiry, tag shown, members.
     * Sent to a character without guild data, it shows "The guild was founded" after a founding request.
     */
    public static byte[] guildInfo(GuildStore.Guild guild, LongPredicate online) {
        PacketWriter w = header(GUILD_INFO).u32(guild.id).text(guild.name).u32(guild.leader).u32(guild.capacity);
        emblem(w, guild.logoBG, guild.logoBGColor, guild.logo, guild.logoColor);
        for (int i = 0; i < NOTICES; i++) {
            w.text("");
        }
        w.text("").u64(ClassicFormulas.toFileTime(guild.createdMillis));
        for (int i = 0; i < RANKS; i++) {
            w.text("");
        }
        for (int i = 0; i < RANKS; i++) {
            w.u32(0);
        }
        w.u64(0).u8(0).u16(guild.members.size());
        for (GuildStore.Member member : guild.members) {
            // u32 id, str name, u32 job, u32 level, u8 rank, u8 online, last logout, joined.
            w.u32(member.id).text(member.name).u32(member.job).u32(member.level).u8(member.rank)
             .u8(online.test(member.id) ? 1 : 0).u64(NO_TIME).u64(NO_TIME);
        }
        return w.bytes();
    }

    /** Subtype 0x07: new emblem; a changer name shows "changed by %s", an empty one "has been changed". */
    public static byte[] emblemChanged(GuildStore.Guild guild, String changedBy) {
        return emblem(header(EMBLEM_CHANGED), guild.logoBG, guild.logoBGColor, guild.logo, guild.logoColor)
                .text(changedBy).bytes();
    }

    public static byte[] memberOnline(long characterId) {
        return header(MEMBER_ONLINE).u32(characterId).bytes();
    }

    public static byte[] memberOffline(long characterId, long epochMillis) {
        return header(MEMBER_OFFLINE).u32(characterId).u64(ClassicFormulas.toFileTime(epochMillis)).bytes();
    }

    /** Subtype 0x13: opens a contract (0x140265E60). The fee is shown in mesos. */
    public static byte[] contract(int kind, String name, long fee) {
        return header(CONTRACT).u8(kind).text(name).u64(fee).bytes();
    }

    /** Subtype 0x10: request (C2S subtype) failed with a result code of GuildStore (chat message). */
    public static byte[] requestFailed(int request, int code) {
        return header(REQUEST_FAILED).u8(request).u8(code).bytes();
    }

    private static PacketWriter emblem(PacketWriter w, int logoBG, int logoBGColor, int logo, int logoColor) {
        return w.u16(logoBG).u8(logoBGColor).u16(logo).u8(logoColor);
    }

    private static PacketWriter header(int subtype) {
        return new PacketWriter().opcode(SendOpcode.GUILD_OPERATION).u8(subtype);
    }
}
