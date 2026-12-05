// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * CLOSE_RANGE_ATTACK (MoopleDEV CloseRangeDamageHandler): melee attacks, sent by the basic attack and by the
 * client's skill process UseMeleeAttack (processtype 1 and 108).
 */
public final class CloseRangeDamageHandler extends AbstractDealDamageHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        handleAttack(slea, c, false);
    }
}
