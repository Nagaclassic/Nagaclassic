// Credits: NagasakiGG
package net.server.channel.handlers;

import client.CharacterStore;
import client.MapleClient;
import client.inventory.ItemStore;
import client.inventory.MapleInventoryType;
import java.sql.Connection;
import java.util.Collections;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import server.CraftingFactory;
import tools.DatabaseConnection;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.InventoryPackets;
import tools.packets.StatPackets;

/**
 * USE_CRAFTING_KIT (0x02F2): the profession kits 2002005..2002010 are not sent as USE_ITEM. The writer at
 * 2E10306 sends u32 slot, u32 item ID and then sets the client's exclusive-request flag (2D85BC0 with 1);
 * captured from the client: {@code f2 02 0d 00 00 00 59 8c 1e 00} (slot 13, Tailoring Kit 2002009).
 * <p>
 * The kit's effect comes from its String.wz description: +10% crafting EXP of its profession for 15
 * minutes (MapleCharacter.useCraftingKit, applied in Crafting.craft). One kit is taken from the USE tab; the
 * INVENTORY_CHANGED answer clears the client's flag (its first byte, 2E11B4C -> 2D85BC0 with 0), also for a
 * refused request. A buff icon is not shown: the client's answer for that is not known.
 */
public final class UseCraftingKitHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                return useKit(s, slea);
            }
        });
    }

    private static boolean useKit(ClassicGameSession s, SeekableLittleEndianAccessor slea) throws Exception {
        if (slea.available() != 8 || s.isInCashShop()) {
            s.getSend().packet(InventoryPackets.acknowledgeAction(), "local_crafting_kit_malformed");
            return false;
        }
        int slot = slea.readInt();
        int itemId = slea.readInt();
        int profession = CraftingFactory.kitProfession(itemId);
        if (profession < 0 || slot < 1 || slot > 0x7fff) {
            s.getSend().packet(InventoryPackets.acknowledgeAction(), "local_crafting_kit_unknown");
            return true;
        }
        CharacterStore.Stored character = s.currentCharacter();
        ItemStore.Change change = DatabaseConnection.inOptionalTransaction(
                connection -> ItemStore.removeFromSlot(connection, character.id, MapleInventoryType.USE, slot, itemId, 1));
        if (change == null) {
            s.getSend().packet(InventoryPackets.acknowledgeAction(), "local_crafting_kit_missing");
            return true;
        }
        s.getPlayer().invalidateInventory();
        s.getPlayer().useCraftingKit(profession, System.currentTimeMillis());
        s.getSend().packet(InventoryPackets.changes(Collections.singletonList(change), true), "local_crafting_kit_used");
        s.getPlayer().dropMessage(StatPackets.CHAT_YELLOW, "Crafting EXP of this profession +10% for 15 minutes.");
        return true;
    }
}
