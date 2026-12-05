// Credits: NagasakiGG
package net.server.channel.handlers;

import client.CharacterStore;
import client.MapleCharacter;
import client.MapleClient;
import client.inventory.MaplePet;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.InventoryPackets;

/**
 * SPAWN_PET (MoopleDEV SpawnPetHandler): u32 tick, u16 cash bag slot. Summons the living pet of that slot
 * (replacing the summoned one) and always releases the client's action lock.
 */
public final class SpawnPetHandler extends AbstractMaplePacketHandler {

    private static final Logger LOG = Logger.getLogger(SpawnPetHandler.class.getName());

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                if (!s.inField()) {
                    return true;
                }
                MapleCharacter chr = c.getPlayer();
                CharacterStore.Stored owner = chr.getRecord();
                MaplePet selected = null;
                byte[] summon = null;
                if (slea.available() == 6) {
                    // Native tick.
                    slea.readInt();
                    int slot = Short.toUnsignedInt(slea.readShort());
                    try {
                        selected = MaplePet.loadFromBag(owner, slot);
                        MaplePet active = chr.getPet();
                        if (selected != null && (active == null || active.getUniqueId() != selected.getUniqueId())) {
                            summon = selected.spawnPacket(owner, false);
                        }
                    } catch (Exception failure) {
                        LOG.log(Level.WARNING, "Pet summon could not be prepared", failure);
                        selected = null;
                    }
                }
                if (selected != null) {
                    chr.unequipPet();
                    if (summon != null) {
                        s.getSend().packet(summon, "local_pet_summon");
                        chr.setPet(selected);
                    }
                }
                // The pet visibility handler and the original sender's action lock are separate.
                s.getSend().packet(InventoryPackets.acknowledgeAction(), "local_pet_action_complete");
                return true;
            }
        });
    }
}
