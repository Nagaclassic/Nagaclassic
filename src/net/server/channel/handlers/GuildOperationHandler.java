// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import net.server.guild.MapleGuild;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * C2S 0x0182 guild requests (MSCW 3.0.0): u8 subtype, then the subtype's fields.
 * 0x00 str name (founding contract signed, 0x142C4F830), 0x0C u16 logoBG, u8 logoBGColor, u16 logo, u8 logoColor
 * (emblem editor confirmed, 0x142C4FCB0), 0x11 u8 contract kind (contract declined, 0x142C4FA50).
 */
public final class GuildOperationHandler extends AbstractMaplePacketHandler {

    /** The founding contract's name box; the stored names are 3 to 12 characters. */
    private static final int NAME_LIMIT = 24;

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
                case MapleGuild.REQUEST_EMBLEM: {
                    int logoBG = slea.readShort() & 0xffff;
                    int logoBGColor = slea.readByte() & 0xff;
                    int logo = slea.readShort() & 0xffff;
                    int logoColor = slea.readByte() & 0xff;
                    requireAvailable(slea, 0);
                    return MapleGuild.changeEmblem(session, logoBG, logoBGColor, logo, logoColor);
                }
                case MapleGuild.REQUEST_DECLINE: {
                    int kind = slea.readByte() & 0xff;
                    requireAvailable(slea, 0);
                    return MapleGuild.decline(session, kind);
                }
                default:
                    return false;
            }
        });
    }
}
