// Credits: NagasakiGG
package net.server.channel.handlers;

import client.CashShopStore;
import client.GameRuntimeStore;
import client.MapleClient;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.AbstractMaplePacketHandler;
import net.SendOpcode;
import net.server.channel.ClassicGameSession;
import server.CashCrateFactory;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.data.output.PacketWriter;
import tools.packets.InventoryPackets;
import tools.packets.StatPackets;

/**
 * USE_CASH_ITEM (MoopleDEV UseCashItemHandler): u32 tick, u16 slot, u32 itemId. Handles AP/SP reset scrolls and
 * Classic World surprise fashion crates using Nexon's published probability tables.
 */
public final class UseCashItemHandler extends AbstractMaplePacketHandler {

    // Same logger name as before the move, so existing log filters keep matching.
    private static final Logger LOG = Logger.getLogger(ClassicGameSession.class.getName());
    private static final int USE_REJECTED = 0x3f;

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
                    case GameRuntimeStore.AP_RESET_SCROLL:
                    case GameRuntimeStore.SP_RESET_SCROLL:
                        resetPoints(c, itemId, slot, slea.available() == 0);
                        return true;
                    default:
                        if (CashCrateFactory.isCrate(itemId)) {
                            openCrate(c, itemId, slot, slea.available() == 0);
                            return true;
                        }
                        return false;
                }
            }
        });
    }

    /** Rolls a Classic crate reward from {@link CashCrateFactory}, persists it, and sends bag updates. */
    private static void openCrate(MapleClient c, int itemId, int slot, boolean wellFormed) throws Exception {
        CashShopStore.CrateReward result = null;
        if (wellFormed) {
            try {
                CashCrateFactory.Entry rolled = CashCrateFactory.roll(itemId);
                result = CashShopStore.openCrate(c.getPlayer().getRecord().accountId, c.getPlayer().getRecord().id, itemId, slot, rolled.itemId);
            } catch (CashShopStore.Rejected | IllegalArgumentException denied) {
                // Stale slot, expired crate or full Cash Equipment bag: notify refusal below.
            } catch (Exception failure) {
                LOG.log(Level.WARNING, "Cash crate opening could not be completed", failure);
            }
        }
        if (result == null) {
            c.announce(new PacketWriter().opcode(SendOpcode.CASH_ITEM_USE_FAILED).u8(0).u8(USE_REJECTED)
                    .u32(itemId).u32(0).bytes(), "local_cash_crate_rejected");
            return;
        }
        c.getPlayer().reloadRecord();
        c.announce(InventoryPackets.quantityChanged(result.sources.get(0)), "local_cash_crate_consumed");
        c.announce(InventoryPackets.cashItemAdded(result.rewards.get(0)), "local_cash_crate_reward");
    }

    /** Resets the ability or skill points and consumes the scroll; always answers, also a refused or malformed use. */
    private static void resetPoints(MapleClient c, int itemId, int slot, boolean wellFormed) throws Exception {
        boolean abilityReset = itemId == GameRuntimeStore.AP_RESET_SCROLL;
        GameRuntimeStore.PointReset result = null;
        if (wellFormed) {
            try {
                result = GameRuntimeStore.resetPoints(c.getPlayer().getRecord().accountId, c.getPlayer().getRecord().id, itemId, slot);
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
