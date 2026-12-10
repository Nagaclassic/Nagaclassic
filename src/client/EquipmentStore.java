package client;

import client.inventory.InventoryStore;
import java.sql.*;
import java.util.*;
import tools.DatabaseConnection;

/**
 * GM equipment grants and the equipment list of a character.
 */
public final class EquipmentStore {

    private EquipmentStore() {
    }

    public static final class Item {

        public final int bagSlot, itemId, equipSlot;

        private Item(int bagSlot, int itemId, int equipSlot) {
            this.bagSlot = bagSlot;
            this.itemId = itemId;
            this.equipSlot = equipSlot;
        }
    }

    public static Item giveEquipment(long accountActor, long targetChar, int itemId, int equipSlot) throws Exception {
        return DatabaseConnection.inTransaction(c -> giveEquipment(c, accountActor, targetChar, itemId, equipSlot));
    }

    /**
     * The caller must validate the item's actual supported XML asset before granting it.
     */
    public static Item giveEquipment(Connection c, long accountActor, long targetChar, int itemId, int equipSlot) throws SQLException {
        StatStore.nativeId(accountActor);
        StatStore.nativeId(targetChar);
        equipment(itemId, equipSlot);
        StatStore.transaction(c);
        Savepoint point = c.setSavepoint();
        try {
            StatStore.lockGm(c, accountActor);
            StatStore.lockCharacter(c, targetChar);
            List<InventoryStore.Equipment> items = InventoryStore.equipment(c, targetChar, true);
            int slot = InventoryStore.firstFreeBag(items);
            if (slot == 0) {
                throw new StatStore.StoreException(StatStore.Failure.INVENTORY_FULL);
            }
            long owner;
            try (PreparedStatement statement = c.prepareStatement("SELECT accountid FROM characters WHERE id=?")) {
                statement.setLong(1, targetChar);
                try (ResultSet row = statement.executeQuery()) {
                    if (!row.next()) {
                        throw new StatStore.StoreException(StatStore.Failure.CHARACTER_NOT_FOUND);
                    }
                    owner = row.getLong(1);
                }
            }
            InventoryStore.insertEquipment(c, owner, targetChar, slot, itemId, equipSlot);
            c.releaseSavepoint(point);
            return new Item(slot, itemId, equipSlot);
        } catch (SQLException | RuntimeException failure) {
            StatStore.rollback(c, point, failure);
            throw failure;
        }
    }

    public static List<Item> listEquipment(Connection c, long characterId) throws SQLException {
        StatStore.nativeId(characterId);
        List<Item> result = new ArrayList<Item>();
        for (InventoryStore.Equipment item : InventoryStore.equipment(c, characterId, false)) {
            if (item.position() > 0) {
                result.add(new Item(item.position(), item.itemId, item.equipSlot));
            }
        }
        return Collections.unmodifiableList(result);
    }

    public static List<Item> listEquipment(long characterId) throws Exception {
        try (Connection c = DatabaseConnection.getConnection()) {
            return listEquipment(c, characterId);
        }
    }

    private static void equipment(int item, int slot) {
        if (item < 1000000 || item > 1999999 || slot < 1 || slot > 31) {
            throw new IllegalArgumentException("Invalid equipment identity/slot");
        }
    }
}
