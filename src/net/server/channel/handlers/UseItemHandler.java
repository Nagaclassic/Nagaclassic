// Credits: NagasakiGG
package net.server.channel.handlers;


import client.CharacterStore;
import client.GameRuntimeStore;
import client.MapleClient;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import server.quest.ClassicRoger;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.InventoryPackets;
import tools.packets.StatPackets;

/**
 * USE_ITEM (MoopleDEV UseItemHandler): u32 tick, u16 slot, u32 itemId, u32 1. Roger's apple is quest
 * progress; other consumables come from the USE tab, recover HP/MP and apply the timed stats of Item.wz spec. A rejected use
 * still releases the client's request latch.
 */
public final class UseItemHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                return useItem(s, c, slea);
            }
        });
    }

    private static boolean useItem(ClassicGameSession s, MapleClient c, SeekableLittleEndianAccessor slea) throws Exception {
        if (s.isInCashShop() || slea.available() != 14) {
            // MoopleDEV enableActions: a refused use must still release the client's request latch.
            s.getSend().packet(InventoryPackets.acknowledgeAction(), "local_use_item_malformed");
            return false;
        }
        slea.readInt();
        int slot = Short.toUnsignedInt(slea.readShort());
        int itemId = slea.readInt();
        int count = slea.readInt();
        if (itemId == ClassicRoger.APPLE && slot == ClassicRoger.SLOT
                && ClassicRoger.state(c.getPlayer().getRecord().id) == ClassicRoger.State.HAS_APPLE) {
            return count == 1 && useTutorialApple(c);
        }
        if (count != 1) {
            s.getSend().packet(InventoryPackets.acknowledgeAction(), "local_use_item_malformed");
            return false;
        }
        server.MapleItemInformationProvider ii = server.MapleItemInformationProvider.getInstance();
        server.MapleItemInformationProvider.ItemScript itemScript = ii.getItemScript(itemId);
        if (itemScript != null) {
            s.getSend().packet(InventoryPackets.acknowledgeAction(), "local_use_item_script");
            scripting.npc.NPCScriptManager.startItemScript(c, itemScript.npc, itemScript.script);
            return true;
        }
        server.MapleItemInformationProvider.Recovery recovery = ii.getRecovery(itemId);
        server.MapleStatEffect buff = server.MapleStatEffect.item(itemId);
        if (recovery == null || recovery.other || ((recovery.hp | recovery.mp | recovery.hpPercent | recovery.mpPercent) == 0 && buff == null)) {
            // Cures and teleports need their own effects.
            s.getSend().packet(InventoryPackets.acknowledgeAction(), "local_use_item_unsupported");
            return true;
        }
        CharacterStore.Stored character = c.getPlayer().getRecord();
        client.inventory.ItemStore.Change[] changeHolder = new client.inventory.ItemStore.Change[1];
        GameRuntimeStore.Snapshot state = tools.DatabaseConnection.inOptionalTransaction(connection -> {
            client.inventory.ItemStore.Change used = client.inventory.ItemStore.removeFromSlot(
                    connection, character.id, client.inventory.MapleInventoryType.USE, slot, itemId, 1);
            if (used == null) {
                return null;
            }
            GameRuntimeStore.Snapshot before = GameRuntimeStore.read(connection, character.id);
            int hpBonus = recovery.hp > 0 ? c.getPlayer().getItemRecoveryBonus(false) : 0;
            int mpBonus = recovery.mp > 0 ? c.getPlayer().getItemRecoveryBonus(true) : 0;
            long hp = (long) recovery.hp * (100 + hpBonus) / 100 + (long) before.currentMaxHp * recovery.hpPercent / 100;
            long mp = (long) recovery.mp * (100 + mpBonus) / 100 + (long) before.currentMaxMp * recovery.mpPercent / 100;
            changeHolder[0] = used;
            return GameRuntimeStore.heal(connection, character.id, hp, mp);
        });
        if (state == null) {
            s.getSend().packet(InventoryPackets.acknowledgeAction(), "local_use_item_rejected");
            return true;
        }
        c.getPlayer().reloadRecord();
        s.getSend().packet(InventoryPackets.changes(java.util.Collections.singletonList(changeHolder[0]), true), "local_use_item");
        s.getSend().packet(StatPackets.recovery(state), "local_use_item_recover");
        if (buff != null) {
            buff.applyBuff(c.getPlayer());
        }
        return true;
    }

    private static boolean useTutorialApple(MapleClient c) throws Exception {
        if (ClassicRoger.consume(c.getPlayer().getRecord().id)) {
            c.announce(InventoryPackets.rogerInventory(false), "local_roger_apple_consume");
        }
        c.announce(StatPackets.currentHp(c.getPlayer().reloadHp()), "local_roger_recover_hp");
        return true;
    }
}
