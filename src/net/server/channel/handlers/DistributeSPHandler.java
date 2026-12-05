// Credits: NagasakiGG
package net.server.channel.handlers;

import client.CharacterStore;
import client.GameRuntimeStore;
import client.MapleCharacter;
import client.MapleClient;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.StatPackets;

/**
 * Spends skill points (MoopleDEV DistributeSPHandler): u32 tick, u32 skill ID, u32 amount.
 */
public final class DistributeSPHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                if (s.isInCashShop()) {
                    return true;
                }
                requireAvailable(slea, 12);
                slea.readInt();
                int skillId = slea.readInt();
                int amount = slea.readInt();
                MapleCharacter chr = c.getPlayer();
                CharacterStore.Stored character = chr.getRecord();
                GameRuntimeStore.SkillAllocation learned = null;
                try {
                    learned = GameRuntimeStore.spendSkillPoints(character.accountId, character.id, skillId, amount);
                } catch (IllegalArgumentException denied) {
                    // Even a declined allocation releases the client's request latch.
                }
                chr.reloadRecord();
                c.announce(StatPackets.skillUpdate(learned), "local_skill_record");
                c.announce(StatPackets.skillPoints(chr.getRecord().runtime), "local_skill_points");
            }
            return true;
        });
    }
}
