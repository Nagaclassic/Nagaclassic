// Credits: NagasakiGG
package client.inventory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.DatabaseConnection;

/**
 * Ordinary equipment in Moople's inventoryitems/inventoryequipment tables.
 */
public final class InventoryStore {

    private InventoryStore() {
    }

    public static final class FullInventoryException extends SQLException {

        public FullInventoryException() {
            super("Equipment bag is full");
        }
    }

    public static final class Equipment {

        public final long id;
        public final int itemId, equipSlot;
        private int position;

        Equipment(long id, int itemId, int equipSlot, int position) {
            this.id = id;
            this.itemId = itemId;
            this.equipSlot = equipSlot;
            this.position = position;
        }

        public int position() {
            return position;
        }
    }

    public static List<Equipment> equipment(Connection connection, long characterId, boolean lock) throws SQLException {
        if (lock) {
            requireTransaction(connection);
        }
        List<Equipment> result = new ArrayList<>();
        String sql = "SELECT i.inventoryitemid,i.itemid,e.equipposition,i.position,i.quantity FROM" + " inventoryitems i LEFT JOIN inventoryequipment e ON" + " e.inventoryitemid=i.inventoryitemid WHERE i.characterid=? AND i.cash=FALSE" + " AND i.inventorytype=1 AND i.consumed=FALSE ORDER BY i.position" + (lock ? " FOR UPDATE" : "");
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, characterId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    int item = rows.getInt(2), slot = rows.getInt(3), position = rows.getInt(4);
                    if (item < 1000000 || item > 1999999 || slot < 1 || slot > 31 || rows.getInt(5) != 1 || position == 0 || position < -31 || position > 24 || (position < 0 && -position != slot)) {
                        throw new SQLException("Invalid persisted ordinary equipment");
                    }
                    result.add(new Equipment(rows.getLong(1), item, slot, position));
                }
            }
        }
        return result;
    }

    public static Map<Integer, Integer> equipped(Connection connection, long characterId) throws SQLException {
        Map<Integer, Integer> result = new TreeMap<>();
        for (Equipment item : equipment(connection, characterId, false)) {
            if (item.position < 0 && result.put(-item.position, item.itemId) != null) {
                throw new SQLException("Duplicate worn equipment position");
            }
        }
        return Collections.unmodifiableMap(result);
    }

    public static void createWorn(Connection connection, long accountId, long characterId, Map<Integer, Integer> items) throws SQLException {
        requireTransaction(connection);
        for (Map.Entry<Integer, Integer> entry : items.entrySet()) {
            insertEquipment(connection, accountId, characterId, -entry.getKey(), entry.getValue(), entry.getKey());
        }
    }

    public static long insertEquipment(Connection connection, long accountId, long characterId, int position, int itemId, int equipSlot) throws SQLException {
        requireTransaction(connection);
        if (itemId < 1000000 || itemId > 1999999 || equipSlot < 1 || equipSlot > 31 || position == 0 || position < -31 || position > 24 || (position < 0 && -position != equipSlot)) {
            throw new IllegalArgumentException("Invalid ordinary equipment identity or position");
        }
        long id;
        try (PreparedStatement statement = connection.prepareStatement("INSERT INTO" + " inventoryitems(characterid,accountid,itemid,inventorytype,position,quantity,cash)" + " VALUES (?,?,?,1,?,1,FALSE)", Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, characterId);
            statement.setLong(2, accountId);
            statement.setInt(3, itemId);
            statement.setInt(4, position);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Equipment item insert failed");
            }
            try (ResultSet row = statement.getGeneratedKeys()) {
                if (!row.next()) {
                    throw new SQLException("Missing inventory item ID");
                }
                id = row.getLong(1);
            }
        }
        try (PreparedStatement statement = connection.prepareStatement("INSERT INTO inventoryequipment(inventoryitemid,equipposition) VALUES" + " (?,?)")) {
            statement.setLong(1, id);
            statement.setInt(2, equipSlot);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Equipment attributes insert failed");
            }
        }
        return id;
    }

    /** Removes one piece of ordinary equipment (its attributes row cascades), inside the caller's transaction. */
    public static void deleteEquipment(Connection connection, long characterId, long inventoryItemId) throws SQLException {
        requireTransaction(connection);
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM inventoryitems WHERE inventoryitemid=? AND characterid=?"
                + " AND cash=FALSE AND inventorytype=1")) {
            statement.setLong(1, inventoryItemId);
            statement.setLong(2, characterId);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Equipment changed concurrently");
            }
        }
    }

    public static int firstFreeBag(List<Equipment> items) {
        boolean[] occupied = new boolean[25];
        for (Equipment item : items) {
            if (item.position > 0) {
                occupied[item.position] = true;
            }
        }
        for (int slot = 1; slot <= 24; slot++) {
            if (!occupied[slot]) {
                return slot;
            }
        }
        return 0;
    }

    /** Moves or swaps existing ordinary equipment; position zero is never a drop request. */
    public static boolean moveEquipment(long accountId, long characterId, int from, int to) throws SQLException {
        if (!validMove(accountId, characterId, from, to)) return false;
        return DatabaseConnection.inTransaction(connection -> moveEquipment(connection, accountId, characterId, from, to));
    }

    /** Caller owns commit/rollback; a failed swap rolls back only this operation. */
    public static boolean moveEquipment(Connection connection, long accountId, long characterId, int from, int to) throws SQLException {
        requireTransaction(connection);
        if (!validMove(accountId, characterId, from, to)) return false;
        Savepoint point = connection.setSavepoint();
        try {
            boolean enabled;
            try (PreparedStatement statement = connection.prepareStatement("SELECT banned FROM accounts WHERE id=? FOR UPDATE")) {
                statement.setLong(1, accountId);
                try (ResultSet row = statement.executeQuery()) {
                    enabled = row.next() && !row.getBoolean(1);
                }
            }
            if (!enabled) {
                connection.releaseSavepoint(point);
                return false;
            }
            boolean owned;
            try (PreparedStatement statement = connection.prepareStatement("SELECT accountid FROM characters WHERE id=? FOR UPDATE")) {
                statement.setLong(1, characterId);
                try (ResultSet row = statement.executeQuery()) {
                    owned = row.next() && row.getLong(1) == accountId;
                }
            }
            if (!owned) {
                connection.releaseSavepoint(point);
                return false;
            }
            Equipment source = null, destination = null;
            for (Equipment item : equipment(connection, characterId, true)) {
                if (item.position == from) source = item;
                if (item.position == to) destination = item;
            }
            // A ring may be worn at any ring body part (ClassicEquipment.bodyParts); the worn part is saved.
            if (source == null || (to < 0 && !ClassicEquipment.fits(source.itemId, -to))
                    || (destination != null && from < 0 && !ClassicEquipment.fits(destination.itemId, -from))) {
                connection.releaseSavepoint(point);
                return false;
            }
            if (to < 0) {
                bodyPart(connection, source, -to);
            }
            if (destination != null && from < 0) {
                bodyPart(connection, destination, -from);
            }
            if (destination == null) {
                move(connection, characterId, source, to);
            } else {
                // Free the destination without replacing either item or its attributes.
                move(connection, characterId, source, 0);
                move(connection, characterId, destination, from);
                move(connection, characterId, source, to);
            }
            connection.releaseSavepoint(point);
            return true;
        } catch (SQLException | RuntimeException failure) {
            DatabaseConnection.rollbackAndReleaseSavepoint(connection, point, failure);
            throw failure;
        }
    }

    private static boolean validMove(long accountId, long characterId, int from, int to) {
        return accountId > 0 && accountId <= 0xffffffffL && characterId > 0 && characterId <= 0xffffffffL
                && from != to && from != 0 && to != 0 && from >= -31 && from <= 24 && to >= -31 && to <= 24;
    }

    /**
     * Caller holds account/character locks and owns the savepoint for the entire outfit.
     */
    public static int equipSet(Connection connection, long accountId, long characterId, Map<Integer, Integer> outfit) throws SQLException {
        requireTransaction(connection);
        List<Equipment> items = equipment(connection, characterId, true);
        int displaced = 0;
        for (Map.Entry<Integer, Integer> desired : outfit.entrySet()) {
            Equipment worn = null, bagged = null;
            for (Equipment item : items) {
                if (item.position == -desired.getKey()) {
                    worn = item;
                }
                if (bagged == null && item.position > 0 && item.equipSlot == desired.getKey() && item.itemId == desired.getValue()) {
                    bagged = item;
                }
            }
            if (worn != null && worn.itemId == desired.getValue()) {
                continue;
            }
            int free = bagged == null ? firstFreeBag(items) : bagged.position;
            if (worn != null && free == 0) {
                throw new FullInventoryException();
            }
            // Position zero is reserved only during this locked, caller-owned transaction.
            if (bagged != null) {
                move(connection, characterId, bagged, 0);
            }
            if (worn != null) {
                move(connection, characterId, worn, free);
                displaced++;
            }
            if (bagged != null) {
                move(connection, characterId, bagged, -desired.getKey());
            } else {
                long id = insertEquipment(connection, accountId, characterId, -desired.getKey(), desired.getValue(), desired.getKey());
                items.add(new Equipment(id, desired.getValue(), desired.getKey(), -desired.getKey()));
            }
        }
        return displaced;
    }

    private static void move(Connection connection, long characterId, Equipment item, int position) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("UPDATE inventoryitems SET position=? WHERE inventoryitemid=? AND" + " characterid=? AND cash=FALSE AND inventorytype=1 AND consumed=FALSE")) {
            statement.setInt(1, position);
            statement.setLong(2, item.id);
            statement.setLong(3, characterId);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Equipment move failed");
            }
            item.position = position;
        }
    }

    private static void bodyPart(Connection connection, Equipment item, int part) throws SQLException {
        if (item.equipSlot == part) {
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement("UPDATE inventoryequipment SET equipposition=? WHERE inventoryitemid=?")) {
            statement.setInt(1, part);
            statement.setLong(2, item.id);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Equipment body part update failed");
            }
        }
    }

    /** Item flag bytes (inventoryequipment.locked) of ordinary equipment by position, nonzero only. */
    public static Map<Integer, Integer> flags(Connection connection, long characterId) throws SQLException {
        Map<Integer, Integer> result = new TreeMap<>();
        try (PreparedStatement statement = connection.prepareStatement("SELECT i.position,e.locked FROM inventoryitems i JOIN inventoryequipment e ON"
                + " e.inventoryitemid=i.inventoryitemid WHERE i.characterid=? AND i.cash=FALSE AND i.inventorytype=1 AND i.consumed=FALSE AND e.locked<>0")) {
            statement.setLong(1, characterId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.put(rows.getInt(1), rows.getInt(2) & 255);
                }
            }
        }
        return result;
    }

    /**
     * Binds the equipment worn at the body part (MoopleDEV equip trade block): sets
     * {@link ClassicEquipment#FLAG_EQUIP_BOUND}. Returns whether it was newly bound.
     */
    public static boolean bindWorn(Connection connection, long characterId, int bodyPart) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("UPDATE inventoryequipment e JOIN inventoryitems i ON e.inventoryitemid=i.inventoryitemid"
                + " SET e.locked=e.locked|? WHERE i.characterid=? AND i.position=? AND i.cash=FALSE AND i.inventorytype=1 AND i.consumed=FALSE AND (e.locked&?)=0")) {
            statement.setInt(1, ClassicEquipment.FLAG_EQUIP_BOUND);
            statement.setLong(2, characterId);
            statement.setInt(3, -bodyPart);
            statement.setInt(4, ClassicEquipment.FLAG_EQUIP_BOUND);
            return statement.executeUpdate() == 1;
        }
    }

    /**
     * Binds everything the character wears, e.g. its starting equipment; an item marked with the former flag 0x20 is
     * bound too. Returns the number of changed items.
     */
    public static int bindAllWorn(long characterId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
            PreparedStatement statement = connection.prepareStatement("UPDATE inventoryequipment e JOIN inventoryitems i ON e.inventoryitemid=i.inventoryitemid"
                + " SET e.locked=(e.locked&~32)|? WHERE i.characterid=? AND i.cash=FALSE AND i.inventorytype=1 AND i.consumed=FALSE"
                + " AND ((i.position<0 AND (e.locked&?)=0) OR (e.locked&32)<>0)")) {
            statement.setInt(1, ClassicEquipment.FLAG_EQUIP_BOUND);
            statement.setLong(2, characterId);
            statement.setInt(3, ClassicEquipment.FLAG_EQUIP_BOUND);
            return statement.executeUpdate();
        }
    }

    /**
     * The stored item flag byte (inventoryequipment.locked) of the equipment worn at the body part, or -1 when
     * nothing is worn there.
     */
    public static int wornFlag(Connection connection, long characterId, int bodyPart) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT e.locked FROM inventoryitems i JOIN inventoryequipment e ON"
                + " e.inventoryitemid=i.inventoryitemid WHERE i.characterid=? AND i.position=? AND i.cash=FALSE AND i.inventorytype=1 AND i.consumed=FALSE")) {
            statement.setLong(1, characterId);
            statement.setInt(2, -bodyPart);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getInt(1) & 255 : -1;
            }
        }
    }

    /** Binds the worn equipment; returns its item ID if it was newly bound, else 0. */
    public static int bindWorn(long characterId, int bodyPart) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            if (!bindWorn(connection, characterId, bodyPart)) {
                return 0;
            }
            Integer itemId = equipped(connection, characterId).get(bodyPart);
            return itemId == null ? 0 : itemId;
        }
    }

    private static void requireTransaction(Connection connection) throws SQLException {
        DatabaseConnection.requireTransaction(connection);
    }
}
