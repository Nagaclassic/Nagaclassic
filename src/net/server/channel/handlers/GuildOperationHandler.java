// Credits: NagasakiGG
package net.server.channel.handlers;

import client.GuildStore;
import client.MapleClient;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import net.server.guild.MapleGuild;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * C2S 0x0182 guild requests (MSCW 3.0.0, senders 0x142C4F440 .. 0x142C4FEB0): u8 subtype, then its fields.
 * Contract answers: 0x00 str name (found), 0x01 dissolve, 0x02 expand, 0x0C u16 logoBG, u8, u16 logo, u8 (emblem
 * editor), 0x0D delete emblem, 0x0E random emblem, 0x0F guild tag, 0x11 u8 declined kind, 0x12 random emblem seen.
 * Guild window: 0x04 str invitee, 0x05 u32 guild, u8 accept, 0x06 leave, 0x07 u32 expel, 0x08 u32 member, u8 rank,
 * 0x09 u32 new master, 0x0A 5 x (str title, u32 permissions), 0x0B 3 notices + description.
 */
public final class GuildOperationHandler extends AbstractMaplePacketHandler {

    /** The founding contract's name box; the stored names are 3 to 12 characters. */
    private static final int NAME_LIMIT = 24, TITLE_LIMIT = 48, NOTICE_BYTES = MapleGuild.NOTICE_LIMIT * 3;

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession session = c.getGameSession();
        run(c, () -> {
            if (session.isInCashShop()) {
                return false;
            }
            int subtype = slea.readByte() & 0xff;
            switch (subtype) {
                case MapleGuild.REQUEST_CREATE: {
                    String name = readString(slea, NAME_LIMIT);
                    requireAvailable(slea, 0);
                    return MapleGuild.create(session, name);
                }
                case MapleGuild.REQUEST_DISSOLVE:
                    requireAvailable(slea, 0);
                    return MapleGuild.dissolve(session);
                case MapleGuild.REQUEST_EXPAND:
                    requireAvailable(slea, 0);
                    return MapleGuild.expand(session);
                case MapleGuild.REQUEST_INVITE: {
                    String name = readString(slea, NAME_LIMIT);
                    requireAvailable(slea, 0);
                    return MapleGuild.invite(session, name);
                }
                case MapleGuild.REQUEST_ANSWER_INVITE: {
                    int guildId = slea.readInt();
                    boolean accept = slea.readByte() != 0;
                    requireAvailable(slea, 0);
                    return MapleGuild.answerInvite(session, guildId, accept);
                }
                case MapleGuild.REQUEST_LEAVE:
                    requireAvailable(slea, 0);
                    return MapleGuild.leave(session);
                case MapleGuild.REQUEST_EXPEL: {
                    long target = slea.readInt() & 0xffffffffL;
                    requireAvailable(slea, 0);
                    return MapleGuild.expel(session, target);
                }
                case MapleGuild.REQUEST_RANK: {
                    long target = slea.readInt() & 0xffffffffL;
                    int rank = slea.readByte() & 0xff;
                    requireAvailable(slea, 0);
                    return MapleGuild.changeRank(session, target, rank);
                }
                case MapleGuild.REQUEST_MASTER: {
                    long target = slea.readInt() & 0xffffffffL;
                    requireAvailable(slea, 0);
                    return MapleGuild.transferMaster(session, target);
                }
                case MapleGuild.REQUEST_RANKS: {
                    String[] titles = new String[GuildStore.RANKS];
                    int[] perms = new int[GuildStore.RANKS];
                    for (int i = 0; i < GuildStore.RANKS; i++) {
                        titles[i] = readString(slea, TITLE_LIMIT);
                        perms[i] = slea.readInt();
                    }
                    requireAvailable(slea, 0);
                    return MapleGuild.setRanks(session, titles, perms);
                }
                case MapleGuild.REQUEST_NOTICES: {
                    String[] notices = new String[3];
                    for (int i = 0; i < notices.length; i++) {
                        notices[i] = readString(slea, NOTICE_BYTES);
                    }
                    String description = readString(slea, NOTICE_BYTES);
                    requireAvailable(slea, 0);
                    return MapleGuild.setNotices(session, notices, description);
                }
                case MapleGuild.REQUEST_EMBLEM: {
                    int logoBG = slea.readShort() & 0xffff;
                    int logoBGColor = slea.readByte() & 0xff;
                    int logo = slea.readShort() & 0xffff;
                    int logoColor = slea.readByte() & 0xff;
                    requireAvailable(slea, 0);
                    return MapleGuild.changeEmblem(session, logoBG, logoBGColor, logo, logoColor);
                }
                case MapleGuild.REQUEST_DELETE_EMBLEM:
                    requireAvailable(slea, 0);
                    return MapleGuild.deleteEmblem(session);
                case MapleGuild.REQUEST_RANDOM_EMBLEM:
                    requireAvailable(slea, 0);
                    return MapleGuild.randomEmblem(session);
                case MapleGuild.REQUEST_TAG:
                    requireAvailable(slea, 0);
                    return MapleGuild.buyTag(session);
                case MapleGuild.REQUEST_DECLINE: {
                    int kind = slea.readByte() & 0xff;
                    requireAvailable(slea, 0);
                    return MapleGuild.decline(session, kind);
                }
                case MapleGuild.REQUEST_EMBLEM_SEEN:
                    // The random emblem comparison (S2C 0x18) was closed; nothing to do.
                    requireAvailable(slea, 0);
                    return true;
                default:
                    return false;
            }
        });
    }
}
