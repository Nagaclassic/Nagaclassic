// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * RANGED_ATTACK (MoopleDEV RangedAttackHandler): bow, crossbow and claw attacks, sent by the client's skill
 * process UseShootAttack (processtype 115) and by the basic shot. The projectile is checked and consumed with
 * the skill cost (AbstractDealDamageHandler.projectile).
 */
public final class RangedAttackHandler extends AbstractDealDamageHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        handleAttack(slea, c, true);
    }
}
