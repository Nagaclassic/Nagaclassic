// Credits: NagasakiGG
package net.server.channel.handlers;

import client.CashShopStore;
import client.ProgressionStore;
import client.MapleClient;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import server.CashCrateFactory;
import server.CashCrates;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.InventoryPackets;
import tools.packets.StatPackets;

/**
 * USE_CASH_ITEM (MoopleDEV UseCashItemHandler): u32 tick, u16 slot, u32 itemId. Handles AP/SP reset scrolls and
 * Classic World surprise fashion crates using Nexon's published probability tables.
 */
public final class UseCashItemHandler extends AbstractMaplePacketHandler {

    // Same logger name as before the move, so existing log filters keep matching.
    private static final Logger LOG = Logger.getLogger(ClassicGameSession.class.getName());

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                if (s.isInCashShop() || slea.available() < 10) {
                    return false;
                }
                slea.readInt();
                int slot = Short.toUnsignedInt(slea.readShort());
                int itemId = slea.readInt();
                switch (itemId) {
                    case ProgressionStore.AP_RESET_SCROLL:
                    case ProgressionStore.SP_RESET_SCROLL:
                        resetPoints(c, itemId, slot, slea.available() == 0);
                        return true;
                    default:
                        if (CashCrateFactory.isCrate(itemId)) {
                            CashCrates.openFromInventory(c.getPlayer().getRecord(), itemId, slot, slea, c.getSender());
                            return true;
                        }
                        return false;
                }
            }
        });
    }

    /** Resets the ability or skill points and consumes the scroll; always answers, also a refused or malformed use. */
    private static void resetPoints(MapleClient c, int itemId, int slot, boolean wellFormed) throws Exception {
        boolean abilityReset = itemId == ProgressionStore.AP_RESET_SCROLL;
        ProgressionStore.PointReset result = null;
        if (wellFormed) {
            try {
                result = ProgressionStore.resetPoints(c.getPlayer().getRecord().accountId, c.getPlayer().getRecord().id, itemId, slot);
            } catch (CashShopStore.Rejected | IllegalArgumentException denied) {
                // A stale slot or an empty allocation still receives the latch release below.
            } catch (Exception failure) {
                LOG.log(Level.WARNING, "Cash point reset could not be completed", failure);
            }
        }
        if (result != null) {
            c.getPlayer().reloadRecord();
            c.announce(InventoryPackets.quantityChanged(result.scroll), "local_point_reset_scroll_consumed");
        }
        if (abilityReset) {
            byte[] stats = result == null ? StatPackets.abilityStats(c.getPlayer().getRecord().runtime, 0) : StatPackets.abilityStats(c.getPlayer().getRecord().runtime, 0x3fc0, c.getPlayer().reloadHp());
            c.announce(stats, result == null ? "local_ability_reset_rejected" : "local_ability_reset");
        } else if (result == null) {
            c.announce(StatPackets.skillUpdate(null), "local_skill_reset_rejected");
        } else {
            c.announce(StatPackets.skillUpdates(result.clearedSkills), "local_skill_reset_records");
            c.announce(StatPackets.skillPoints(c.getPlayer().getRecord().runtime), "local_skill_reset_points");
        }
    }
}
