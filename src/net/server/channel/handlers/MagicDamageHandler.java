// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * MAGIC_ATTACK (MoopleDEV MagicDamageHandler): magic attacks, sent by the client's skill process UseMagicAttack
 * (processtype 2 and 116).
 */
public final class MagicDamageHandler extends AbstractDealDamageHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        handleAttack(slea, c, false);
    }
}
