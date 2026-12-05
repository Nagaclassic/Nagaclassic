// Credits: NagasakiGG
package client.inventory;

import client.CashShopStore;
import client.CharacterStore;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import tools.DatabaseConnection;
import tools.Pair;

/**
 * Loads a character's items into the MoopleDEV inventory model. NagaClassic keeps the existing
 * stores (InventoryStore for ordinary equipment, ItemStore for USE/SETUP/ETC stacks, CashShopStore for
 * the cash bags) as the DAOs.
 */
public enum ItemFactory {

    INVENTORY;

    /** Equipment bag and cash bag sizes of the Classic client. */
    public static final short EQUIP_SLOTS = 24;

    public List<Pair<Item, MapleInventoryType>> loadItems(CharacterStore.Stored character) throws Exception {
        List<Pair<Item, MapleInventoryType>> items = new ArrayList<>();
        try (Connection connection = DatabaseConnection.getConnection()) {
            for (InventoryStore.Equipment equipment : InventoryStore.equipment(connection, character.id, false)) {
                Equip equip = new Equip(equipment.itemId, (short) equipment.position(), equipment.equipSlot);
                equip.setDbId(equipment.id);
                items.add(new Pair<>(equip, equipment.position() < 0 ? MapleInventoryType.EQUIPPED : MapleInventoryType.EQUIP));
            }
            for (ItemStore.Stack stack : ItemStore.stacks(connection, character.id, false)) {
                Item item = new Item(stack.itemId, (short) stack.slot, (short) stack.quantity);
                item.setDbId(stack.id);
                items.add(new Pair<>(item, stack.type));
            }
        }
        for (CashShopStore.BagItem entry : CashShopStore.bag(character)) {
            Item item = entry.type == CashShopStore.CASH_EQUIPMENT
                    ? new Equip(entry.item.itemId, (short) entry.slot, 0)
                    : new Item(entry.item.itemId, (short) entry.slot, (short) entry.item.quantity);
            item.setDbId(entry.item.id);
            item.setSN(entry.item.serial);
            item.setExpiration(entry.item.expiresMs);
            item.setGiftFrom(entry.item.sender);
            MapleInventoryType type = entry.slot < 0 ? MapleInventoryType.EQUIPPED
                    : entry.type == CashShopStore.CASH_EQUIPMENT ? MapleInventoryType.CASH_EQUIP : MapleInventoryType.CASH;
            items.add(new Pair<>(item, type));
        }
        return items;
    }
}
