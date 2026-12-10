// Credits: NagasakiGG
package net.server.channel.handlers;

import client.ProgressionStore;
import client.StatStore;
import client.MapleCharacter;
import client.MapleClient;
import java.io.IOException;
import java.sql.SQLException;
import java.util.EnumMap;
import java.util.Map;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.StatPackets;

/**
 * Spends one ability point (MoopleDEV DistributeAPHandler): u32 tick, u32 stat mask.
 */
public final class DistributeAPHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                if (!s.isInCashShop()) {
                    assign(slea, c, false);
                }
            }
            return true;
        });
    }

    /** Shared with AutoAssignHandler; a refused allocation is answered too, because the client waits for the stats. */
    static void assign(SeekableLittleEndianAccessor slea, MapleClient c, boolean automatic) throws Exception {
        MapleCharacter chr = c.getPlayer();
        int changed = 0;
        try {
            if (slea.available() < 8) {
                throw new IOException("Truncated ability allocation");
            }
            // Client tick.
            slea.readInt();
            int pairs = automatic ? slea.readInt() : 1;
            if (pairs < 0 || pairs > 6) {
                throw new IOException("Invalid number of ability allocations");
            }
            requireAvailable(slea, pairs * (automatic ? 8 : 4));
            Map<StatStore.Column, Integer> requested = new EnumMap<>(StatStore.Column.class);
            for (int i = 0; i < pairs; i++) {
                int mask = slea.readInt();
                int count = automatic ? slea.readInt() : 1;
                StatStore.Column column = column(mask);
                // Maximum HP and MP change together with the current value.
                if (column == StatStore.Column.HP) {
                    mask = 0xc00;
                } else if (column == StatStore.Column.MP) {
                    mask = 0x3000;
                }
                if (count == 0 && automatic) {
                    continue;
                }
                if (count < 0 || requested.put(column, count) != null) {
                    throw new IOException("Invalid ability allocation");
                }
                changed |= mask;
            }
            if (!requested.isEmpty()) {
                ProgressionStore.spendAbilityPoints(chr.getRecord().accountId, chr.getRecord().id, requested);
                chr.reloadRecord();
            }
        } catch (IOException | IllegalArgumentException | SQLException rejected) {
            c.announce(StatPackets.abilityStats(chr.getRecord().runtime, 0), "local_ability_points_rejected");
            throw rejected;
        }
        int hp = (changed & 0xc00) != 0 ? chr.reloadHp() : chr.getRecord().runtime.hp;
        c.announce(StatPackets.abilityStats(chr.getRecord().runtime, changed, hp), "local_ability_points");
    }

    /** The stat of a client mask (MoopleDEV addStat); HP and MP name the maximum. */
    private static StatStore.Column column(int mask) throws IOException {
        switch (mask) {
            case 0x40:
                return StatStore.Column.STR;
            case 0x80:
                return StatStore.Column.DEX;
            case 0x100:
                return StatStore.Column.INT;
            case 0x200:
                return StatStore.Column.LUK;
            case 0x800:
                return StatStore.Column.HP;
            case 0x2000:
                return StatStore.Column.MP;
            default:
                throw new IOException("Unknown ability stat");
        }
    }
}
