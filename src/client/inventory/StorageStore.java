// Credits: NagasakiGG
package client.inventory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Account storage (MoopleDEV storages table and ItemFactory.STORAGE): one storage per account and world. A stored item
 * keeps its inventoryitems row (and the equipment attributes), without a character and with type 2; storageitems names
 * its storage. Every change runs in the caller's transaction, which locks the character before the storage.
 */
public final class StorageStore {

    /** MoopleDEV ItemFactory.STORAGE. */
    private static final int ITEM_TYPE = 2;
    public static final int DEFAULT_SLOTS = 4, MAX_SLOTS = 48;

    private StorageStore() {
    }

    /** A locked or read storage with its items in display order. */
    public static final class Stored {

        public final long id;
        public final int slots;
        public final long meso;
        public final List<StoredItem> items = new ArrayList<>();

        public Stored(long id, int slots, long meso) {
            this.id = id;
            this.slots = slots;
            this.meso = meso;
        }

        public List<StoredItem> items(MapleInventoryType type) {
            List<StoredItem> result = new ArrayList<>();
            for (StoredItem item : items) {
                if (item.type == type) {
                    result.add(item);
                }
            }
            return result;
        }
    }

    public static final class StoredItem {

        public final long id;
        public final MapleInventoryType type;
        public final int itemId, quantity;
        /** Item flag byte of equipment (inventoryequipment.locked). */
        public final int flag;

        public StoredItem(long id, MapleInventoryType type, int itemId, int quantity, int flag) {
            this.id = id;
            this.type = type;
            this.itemId = itemId;
            this.quantity = quantity;
            this.flag = flag;
        }
    }

    /** MoopleDEV loadOrCreateFromDB for the character's world; the storage row stays locked until the transaction ends. */
    public static Stored load(Connection connection, long accountId, long characterId) throws SQLException {
        requireTransaction(connection);
        int world;
        try (PreparedStatement statement = connection.prepareStatement("SELECT world FROM characters WHERE id=? AND accountid=?")) {
            statement.setLong(1, characterId);
            statement.setLong(2, accountId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new SQLException("Character is missing");
                }
                world = row.getInt(1);
            }
        }
        Stored storage = select(connection, accountId, world);
        if (storage == null) {
            try (PreparedStatement statement = connection.prepareStatement("INSERT INTO storages(accountid,world,slots,meso) VALUES (?,?,?,0)")) {
                statement.setLong(1, accountId);
                statement.setInt(2, world);
                statement.setInt(3, DEFAULT_SLOTS);
                statement.executeUpdate();
            }
            storage = select(connection, accountId, world);
            if (storage == null) {
                throw new SQLException("Storage was not created");
            }
        }
        try (PreparedStatement statement = connection.prepareStatement("SELECT i.inventoryitemid,i.inventorytype,i.itemid,i.quantity,COALESCE(e.locked,0) FROM storageitems s"
                + " JOIN inventoryitems i ON i.inventoryitemid=s.inventoryitemid LEFT JOIN inventoryequipment e ON e.inventoryitemid=i.inventoryitemid"
                + " WHERE s.storageid=? ORDER BY i.inventorytype,i.position,i.inventoryitemid")) {
            statement.setLong(1, storage.id);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    MapleInventoryType type = MapleInventoryType.getByType((byte) rows.getInt(2));
                    if (type == null || rows.getInt(4) < 0) {
                        throw new SQLException("Invalid stored item " + rows.getLong(1));
                    }
                    storage.items.add(new StoredItem(rows.getLong(1), type, rows.getInt(3), rows.getInt(4), rows.getInt(5) & 255));
                }
            }
        }
        return storage;
    }

    private static Stored select(Connection connection, long accountId, int world) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT storageid,slots,meso FROM storages WHERE accountid=? AND world=? FOR UPDATE")) {
            statement.setLong(1, accountId);
            statement.setInt(2, world);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? new Stored(row.getLong(1), Math.min(MAX_SLOTS, row.getInt(2)), row.getLong(3)) : null;
            }
        }
    }

    /** Moves a whole bag item into the storage, behind the items already there. */
    public static void put(Connection connection, Stored storage, long characterId, long itemRow) throws SQLException {
        requireTransaction(connection);
        try (PreparedStatement statement = connection.prepareStatement("UPDATE inventoryitems SET characterid=NULL,type=?,position=? WHERE inventoryitemid=? AND characterid=? AND cash=FALSE AND position>0")) {
            statement.setInt(1, ITEM_TYPE);
            statement.setInt(2, nextPosition(connection, storage));
            statement.setLong(3, itemRow);
            statement.setLong(4, characterId);
            changedOne(statement);
        }
        link(connection, storage, itemRow);
    }

    /** Stores a part of a stack as a new row; the caller has taken the quantity out of the bag. */
    public static void putNew(Connection connection, Stored storage, long accountId, MapleInventoryType type, int itemId, int quantity) throws SQLException {
        requireTransaction(connection);
        long row;
        try (PreparedStatement statement = connection.prepareStatement("INSERT INTO inventoryitems(type,accountid,itemid,inventorytype,position,quantity,cash) VALUES (?,?,?,?,?,?,FALSE)", Statement.RETURN_GENERATED_KEYS)) {
            statement.setInt(1, ITEM_TYPE);
            statement.setLong(2, accountId);
            statement.setInt(3, itemId);
            statement.setInt(4, type.getType());
            statement.setInt(5, nextPosition(connection, storage));
            statement.setInt(6, quantity);
            changedOne(statement);
            try (ResultSet key = statement.getGeneratedKeys()) {
                if (!key.next()) {
                    throw new SQLException("Missing inventory item ID");
                }
                row = key.getLong(1);
            }
        }
        link(connection, storage, row);
    }

    /** Moves a whole stored item into a free bag slot of the character. */
    public static void take(Connection connection, StoredItem item, long characterId, int slot) throws SQLException {
        requireTransaction(connection);
        unlink(connection, item);
        try (PreparedStatement statement = connection.prepareStatement("UPDATE inventoryitems SET characterid=?,type=1,position=? WHERE inventoryitemid=? AND characterid IS NULL")) {
            statement.setLong(1, characterId);
            statement.setInt(2, slot);
            statement.setLong(3, item.id);
            changedOne(statement);
        }
    }

    /** Takes a quantity out of a stored stack; the caller adds it to the bag. */
    public static void reduce(Connection connection, StoredItem item, int quantity) throws SQLException {
        requireTransaction(connection);
        if (quantity == item.quantity) {
            unlink(connection, item);
            try (PreparedStatement statement = connection.prepareStatement("DELETE FROM inventoryitems WHERE inventoryitemid=? AND characterid IS NULL")) {
                statement.setLong(1, item.id);
                changedOne(statement);
            }
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement("UPDATE inventoryitems SET quantity=? WHERE inventoryitemid=? AND characterid IS NULL")) {
            statement.setInt(1, item.quantity - quantity);
            statement.setLong(2, item.id);
            changedOne(statement);
        }
    }

    /** The Arrange button: every tab ordered by item ID. */
    public static void arrange(Connection connection, Stored storage) throws SQLException {
        requireTransaction(connection);
        storage.items.sort((a, b) -> a.type != b.type ? Integer.compare(a.type.getType(), b.type.getType())
                : a.itemId != b.itemId ? Integer.compare(a.itemId, b.itemId) : Integer.compare(b.quantity, a.quantity));
        try (PreparedStatement statement = connection.prepareStatement("UPDATE inventoryitems SET position=? WHERE inventoryitemid=? AND characterid IS NULL")) {
            int position = 1;
            for (StoredItem item : storage.items) {
                statement.setInt(1, position++);
                statement.setLong(2, item.id);
                statement.executeUpdate();
            }
        }
    }

    public static void setMeso(Connection connection, Stored storage, long meso) throws SQLException {
        requireTransaction(connection);
        try (PreparedStatement statement = connection.prepareStatement("UPDATE storages SET meso=? WHERE storageid=?")) {
            statement.setLong(1, meso);
            statement.setLong(2, storage.id);
            changedOne(statement);
        }
    }

    private static int nextPosition(Connection connection, Stored storage) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT COALESCE(MAX(i.position),0)+1 FROM storageitems s JOIN inventoryitems i ON i.inventoryitemid=s.inventoryitemid WHERE s.storageid=?")) {
            statement.setLong(1, storage.id);
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                return row.getInt(1);
            }
        }
    }

    private static void link(Connection connection, Stored storage, long itemRow) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("INSERT INTO storageitems(inventoryitemid,storageid) VALUES (?,?)")) {
            statement.setLong(1, itemRow);
            statement.setLong(2, storage.id);
            changedOne(statement);
        }
    }

    private static void unlink(Connection connection, StoredItem item) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM storageitems WHERE inventoryitemid=?")) {
            statement.setLong(1, item.id);
            changedOne(statement);
        }
    }

    private static void changedOne(PreparedStatement statement) throws SQLException {
        if (statement.executeUpdate() != 1) {
            throw new SQLException("Stored item changed concurrently");
        }
    }

    private static void requireTransaction(Connection connection) throws SQLException {
        if (connection.getAutoCommit()) {
            throw new SQLException("Storage changes require an explicit transaction");
        }
    }
}
