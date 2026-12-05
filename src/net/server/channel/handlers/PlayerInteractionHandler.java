// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import java.util.logging.Logger;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import server.MapleTrade;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.MiniRoomPackets;

/**
 * MoopleDEV PlayerInteractionHandler: C2S 0x180, u32 action first. Layouts from the client senders:
 * <ul>
 * <li>CREATE (182AB50): u32 room type, then for the trading room u8 0.</li>
 * <li>INVITE (182AE3A): u32 character ID.</li>
 * <li>VISIT (1C34E00, answer 0): u32 room serial, u8 0, u8 0.</li>
 * <li>INVITE_RESULT (1C34E00, answer != 0): u32 room serial, u32 reason.</li>
 * <li>CHAT (1C37330): u32 tick, text.</li>
 * <li>EXIT (2142180, 1C34440): no data.</li>
 * </ul>
 * Every other action is logged with its bytes so a capture can document it (trading room items, mesos and the
 * confirmation are sent from protected client code).
 */
public final class PlayerInteractionHandler extends AbstractMaplePacketHandler {

    private static final Logger LOG = Logger.getLogger(PlayerInteractionHandler.class.getName());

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
        int action = slea.readInt();
        switch (action) {
            case MiniRoomPackets.CREATE: {
                int type = slea.readInt();
                if (type != MiniRoomPackets.TRADE) {
                    return unknown(session, action, slea);
                }
                MapleTrade.startTrade(session);
                return true;
            }
            case MiniRoomPackets.INVITE:
                MapleTrade.inviteTrade(session, Integer.toUnsignedLong(slea.readInt()));
                return true;
            case MiniRoomPackets.VISIT:
                MapleTrade.visitTrade(session, slea.readInt());
                return true;
            case MiniRoomPackets.INVITE_RESULT: {
                int serial = slea.readInt();
                MapleTrade.declineTrade(session, serial, slea.readInt());
                return true;
            }
            case MiniRoomPackets.CHAT: {
                slea.readInt();
                MapleTrade.chat(session, slea.readMapleAsciiString());
                return true;
            }
            case MiniRoomPackets.EXIT:
                MapleTrade.cancelTrade(session);
                return true;
            default:
                return unknown(session, action, slea);
        }
    }

    /** Not yet documented: kept in the channel log for the capture (character, action, all bytes). */
    private static boolean unknown(ClassicGameSession session, int action, SeekableLittleEndianAccessor slea) {
        slea.seek(2);
        StringBuilder hex = new StringBuilder();
        while (slea.available() > 0) {
            hex.append(String.format("%02X ", slea.readByte()));
        }
        LOG.info(String.format("PLAYER_INTERACTION undocumented action 0x%X from %s: %s", action,
                session.currentCharacter().name, hex.toString().trim()));
        return false;
    }
}
