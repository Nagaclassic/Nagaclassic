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
    private static final int GUILD_INFO = 0x00, MEMBER_JOINED = 0x01, MEMBER_LEFT = 0x02, RANK_CHANGED = 0x03,
            MASTER_CHANGED = 0x04, RANKS_CHANGED = 0x05, NOTICES_CHANGED = 0x06, EMBLEM_CHANGED = 0x07,
            CAPACITY_CHANGED = 0x08, DISSOLVED = 0x09, MEMBER_ONLINE = 0x0A, MEMBER_OFFLINE = 0x0B,
            INVITE = 0x0D, INVITE_DECLINED = 0x0E, REQUEST_DONE = 0x0F, REQUEST_FAILED = 0x10, INVITED = 0x11, CONTRACT = 0x13,
            TAG_CHANGED = 0x16, EMBLEM_COMPARE = 0x18;

    /**
     * Contract kinds of subtype 0x13 (0x140265E60): 0 founding contract (name box), 1 dissolve, 2 expansion,
     * 4 emblem editor, 5 delete emblem, 6 random emblem, 7 guild tag.
     */
    public static final int CONTRACT_CREATE = 0, CONTRACT_DISSOLVE = 1, CONTRACT_EXPAND = 2, CONTRACT_EMBLEM = 4,
            CONTRACT_DELETE_EMBLEM = 5, CONTRACT_RANDOM_EMBLEM = 6, CONTRACT_TAG = 7;

    /** "No time" of the client's member records (0x142C51E90). */
    private static final long NO_TIME = 94354848000000000L;
    private static final int NOTICES = 3;

    /**
     * Guild record (0x1403AE5E0): id, name, leader, capacity, emblem, 3 notices, description, founded,
     * 5 rank names (empty = client default), 5 rank permission words, tag expiry, tag shown, members.
     * Sent to a character without guild data, it shows "The guild was founded" after a founding request.
     */
    public static byte[] guildInfo(GuildStore.Guild guild, LongPredicate online, long nowMillis) {
        PacketWriter w = header(GUILD_INFO).u32(guild.id).text(guild.name).u32(guild.leader).u32(guild.capacity);
        emblem(w, guild.logoBG, guild.logoBGColor, guild.logo, guild.logoColor);
        notices(w, guild.notices, guild.description).u64(ClassicFormulas.toFileTime(guild.createdMillis));
        ranks(w, guild);
        tag(w, guild, nowMillis).u16(guild.members.size());
        for (GuildStore.Member member : guild.members) {
            member(w, member, online.test(member.id));
        }
        return w.bytes();
    }

    /** Subtype 0x01: a member joined (record as in the guild record). */
    public static byte[] memberJoined(GuildStore.Member member, boolean online) {
        return member(header(MEMBER_JOINED), member, online).bytes();
    }

    /** Subtype 0x02: a member left (expelled = false) or was expelled; sent to that member it clears the guild. */
    public static byte[] memberLeft(long characterId, boolean expelled) {
        return header(MEMBER_LEFT).u32(characterId).u8(expelled ? 1 : 0).bytes();
    }

    public static byte[] rankChanged(long characterId, int rank) {
        return header(RANK_CHANGED).u32(characterId).u8(rank).bytes();
    }

    /** Subtype 0x04: the old master now has oldMasterRank, newMaster rank 1. */
    public static byte[] masterChanged(long oldMaster, int oldMasterRank, long newMaster) {
        return header(MASTER_CHANGED).u32(oldMaster).u8(oldMasterRank).u32(newMaster).bytes();
    }

    /** Subtype 0x05: 5 x (rank title, permission word). */
    public static byte[] ranksChanged(GuildStore.Guild guild) {
        PacketWriter w = header(RANKS_CHANGED);
        for (int rank = 1; rank <= GuildStore.RANKS; rank++) {
            w.text(guild.rankTitles.get(rank - 1)).u32(guild.rankPerms(rank));
        }
        return w.bytes();
    }

    /** Subtype 0x06: 3 notices and the description ("The guild notice has been updated"). */
    public static byte[] noticesChanged(GuildStore.Guild guild) {
        return notices(header(NOTICES_CHANGED), guild.notices, guild.description).bytes();
    }

    public static byte[] capacityChanged(int capacity) {
        return header(CAPACITY_CHANGED).u32(capacity).bytes();
    }

    public static byte[] dissolved() {
        return header(DISSOLVED).bytes();
    }

    /** Subtype 0x0D: invitation dialog; the answer is C2S 0x05 with the guild ID. */
    public static byte[] invite(int guildId, String guildName, String inviter) {
        return header(INVITE).u32(guildId).text(guildName).text(inviter).bytes();
    }

    /** Subtype 0x0E: "%s declined the invitation". */
    public static byte[] inviteDeclined(String name) {
        return header(INVITE_DECLINED).text(name).bytes();
    }

    /** Subtype 0x11: "Invited %s to the guild". */
    public static byte[] invited(String name) {
        return header(INVITED).text(name).bytes();
    }

    /** Subtype 0x16: guild tag expiry and whether it is shown. */
    public static byte[] tagChanged(GuildStore.Guild guild, long nowMillis) {
        return tag(header(TAG_CHANGED), guild, nowMillis).bytes();
    }

    /** Subtype 0x18: old and new emblem of a random emblem draw; the client answers with C2S 0x12. */
    public static byte[] emblemCompare(int[] before, GuildStore.Guild guild) {
        PacketWriter w = emblem(header(EMBLEM_COMPARE), before[0], before[1], before[2], before[3]);
        return emblem(w, guild.logoBG, guild.logoBGColor, guild.logo, guild.logoColor).bytes();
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

    /** Contract 2: expansion from one capacity to the next. */
    public static byte[] expansionContract(String name, long fee, int from, int to) {
        return header(CONTRACT).u8(CONTRACT_EXPAND).text(name).u64(fee).u32(from).u32(to).bytes();
    }

    /** Contract 7: guild tag for some days. */
    public static byte[] tagContract(String name, long fee, int days) {
        return header(CONTRACT).u8(CONTRACT_TAG).text(name).u64(fee).u32(days).bytes();
    }

    /**
     * Subtype 0x0F: request (C2S subtype) finished. Signing a contract locks the guild windows (0x140275D50 adds 9 to
     * the UI wait set); only 0x09, 0x0F and 0x10 release it (0x140266ED0), so every successful request ends with this.
     */
    public static byte[] requestDone(int request) {
        return header(REQUEST_DONE).u8(request).u8(0).bytes();
    }

    /** Subtype 0x10: request (C2S subtype) failed with a result code of GuildStore (chat message). */
    public static byte[] requestFailed(int request, int code) {
        return header(REQUEST_FAILED).u8(request).u8(code).bytes();
    }

    /** u32 id, str name, u32 job, u32 level, u8 rank, u8 online, u64 last logout, u64 joined. */
    private static PacketWriter member(PacketWriter w, GuildStore.Member member, boolean online) {
        return w.u32(member.id).text(member.name).u32(member.job).u32(member.level).u8(member.rank)
                .u8(online ? 1 : 0).u64(NO_TIME).u64(NO_TIME);
    }

    private static PacketWriter notices(PacketWriter w, java.util.List<String> notices, String description) {
        for (int i = 0; i < NOTICES; i++) {
            w.text(notices.get(i));
        }
        return w.text(description);
    }

    /** 5 rank titles (empty = the client's default title), then 5 permission words. */
    private static PacketWriter ranks(PacketWriter w, GuildStore.Guild guild) {
        for (String title : guild.rankTitles) {
            w.text(title);
        }
        for (int rank = 1; rank <= GuildStore.RANKS; rank++) {
            w.u32(guild.rankPerms(rank));
        }
        return w;
    }

    private static PacketWriter tag(PacketWriter w, GuildStore.Guild guild, long nowMillis) {
        boolean active = guild.tagActive(nowMillis);
        return w.u64(active ? ClassicFormulas.toFileTime(guild.tagExpiresMillis) : 0).u8(active ? 1 : 0);
    }

    private static PacketWriter emblem(PacketWriter w, int logoBG, int logoBGColor, int logo, int logoColor) {
        return w.u16(logoBG).u8(logoBGColor).u16(logo).u8(logoColor);
    }

    private static PacketWriter header(int subtype) {
        return new PacketWriter().opcode(SendOpcode.GUILD_OPERATION).u8(subtype);
    }
}
