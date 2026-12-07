// Credits: NagasakiGG
package client.inventory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Stackable items (USE, SETUP and ETC tabs) in Moople's inventoryitems table: one row per occupied slot,
 * cash=FALSE, inventorytype 2..4, position 1..capacity. Every change runs in the caller's transaction and
 * returns the slot changes the client must be told about (INVENTORY_CHANGED operations 0, 1 and 3).
 */
public final class ItemStore {

    /** Slots per tab; the Classic client gets the same capacity for all six tabs. */
    public static final int CAPACITY = ItemFactory.EQUIP_SLOTS;

    private ItemStore() {
    }

    /** Thrown when the items do not fit; the caller rolls the transaction back. */
    public static final class FullInventoryException extends SQLException {

        public FullInventoryException(MapleInventoryType type) {
            super("Inventory tab is full: " + type);
        }
    }

    /** One occupied slot. */
    public static final class Stack {

        public final long id;
        public final MapleInventoryType type;
        public final int slot, itemId;
        public int quantity;

        Stack(long id, MapleInventoryType type, int slot, int itemId, int quantity) {
            this.id = id;
            this.type = type;
            this.slot = slot;
            this.itemId = itemId;
            this.quantity = quantity;
        }
    }

    /** One slot change, in the order the client applies them. */
    public static final class Change {

        public enum Kind {
            ADD, QUANTITY, REMOVE, MOVE
        }

        public final Kind kind;
        public final MapleInventoryType type;
        /** For MOVE: slot is the source, destination the target slot. */
        public final int slot, itemId, quantity, destination;

        Change(Kind kind, MapleInventoryType type, int slot, int itemId, int quantity) {
            this(kind, type, slot, itemId, quantity, 0);
        }

        private Change(Kind kind, MapleInventoryType type, int slot, int itemId, int quantity, int destination) {
            this.kind = kind;
            this.type = type;
            this.slot = slot;
            this.itemId = itemId;
            this.quantity = quantity;
            this.destination = destination;
        }

        /** An emptied slot of another store (e.g. a piece of equipment), for the same INVENTORY_CHANGED packet. */
        public static Change removed(MapleInventoryType type, int slot, int itemId) {
            return new Change(Kind.REMOVE, type, slot, itemId, 0);
        }

        /** A filled slot whose row another store moved here, e.g. out of the storage. */
        public static Change added(MapleInventoryType type, int slot, int itemId, int quantity) {
            return new Change(Kind.ADD, type, slot, itemId, quantity);
        }

        @Override
        public String toString() {
            return kind + " " + type + "#" + slot + (kind == Kind.MOVE ? "->" + destination : "") + " " + itemId + "x" + quantity;
        }
    }

    /** Supplies slotMax (Item.wz info/slotMax) and slots that something else already occupies. */
    public interface Rules {

        int slotMax(int itemId) throws SQLException;

        /** A slot used outside this table, e.g. Roger's tutorial apple in USE slot 1. */
        boolean reserved(Connection connection, long characterId, MapleInventoryType type, int slot) throws SQLException;
    }

    /** The stackable tab of an item ID, or null for equipment, cash and unknown IDs. */
    public static MapleInventoryType typeOf(int itemId) {
        switch (itemId / 1000000) {
            case 2:
                return MapleInventoryType.USE;
            case 3:
                return MapleInventoryType.SETUP;
            case 4:
                return MapleInventoryType.ETC;
            default:
                return null;
        }
    }

    /** MoopleDEV isThrowingStar; such a stack may be empty. */
    public static boolean isThrowingStar(int itemId) {
        return itemId / 10000 == 207;
    }

    public static List<Stack> stacks(Connection connection, long characterId, boolean lock) throws SQLException {
        if (lock) {
            requireTransaction(connection);
        }
        List<Stack> result = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("SELECT inventoryitemid,inventorytype,position,itemid,quantity FROM inventoryitems"
                + " WHERE characterid=? AND cash=FALSE AND consumed=FALSE AND inventorytype BETWEEN 2 AND 4"
                + " ORDER BY inventorytype,position" + (lock ? " FOR UPDATE" : ""))) {
            statement.setLong(1, characterId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    MapleInventoryType type = MapleInventoryType.getByType((byte) rows.getInt(2));
                    int slot = rows.getInt(3), quantity = rows.getInt(5);
                    if (type == null || slot < 1 || slot > CAPACITY || (quantity < 1 && !(quantity == 0 && isThrowingStar(rows.getInt(4))))) {
                        throw new SQLException("Invalid stackable inventory row " + rows.getLong(1));
                    }
                    result.add(new Stack(rows.getLong(1), type, slot, rows.getInt(4), quantity));
                }
            }
        }
        return result;
    }

    /** Total quantity of an item over all slots. */
    public static int count(Connection connection, long characterId, int itemId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT COALESCE(SUM(quantity),0) FROM inventoryitems WHERE characterid=?"
                + " AND cash=FALSE AND consumed=FALSE AND inventorytype BETWEEN 2 AND 4 AND itemid=?")) {
            statement.setLong(1, characterId);
            statement.setInt(2, itemId);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    /**
     * MoopleDEV addById: fills existing stacks of the item up to slotMax, then the lowest free slots.
     * Throws FullInventoryException (nothing written yet) when the quantity does not fit.
     */
    public static List<Change> add(Connection connection, long accountId, long characterId, int itemId, int quantity, Rules rules) throws SQLException {
        MapleInventoryType type = typeOf(itemId);
        if (type == null || quantity <= 0) {
            throw new IllegalArgumentException("Not a stackable item grant: " + itemId + " x" + quantity);
        }
        int slotMax = rules.slotMax(itemId);
        if (slotMax <= 0) {
            throw new SQLException("Item has no slotMax: " + itemId);
        }
        lockCharacter(connection, characterId);
        List<Stack> stacks = stacks(connection, characterId, true);
        List<Change> changes = new ArrayList<>();
        int remaining = quantity;
        List<Stack> topUps = new ArrayList<>();
        for (Stack stack : stacks) {
            if (remaining == 0) {
                break;
            }
            if (stack.itemId == itemId && stack.quantity < slotMax) {
                int added = Math.min(remaining, slotMax - stack.quantity);
                stack.quantity += added;
                remaining -= added;
                topUps.add(stack);
            }
        }
        List<Integer> free = new ArrayList<>();
        if (remaining > 0) {
            boolean[] occupied = new boolean[CAPACITY + 1];
            for (Stack stack : stacks) {
                if (stack.type == type) {
                    occupied[stack.slot] = true;
                }
            }
            for (int slot = 1; slot <= CAPACITY && free.size() * (long) slotMax < remaining; slot++) {
                if (!occupied[slot] && !rules.reserved(connection, characterId, type, slot)) {
                    free.add(slot);
                }
            }
            if (free.size() * (long) slotMax < remaining) {
                throw new FullInventoryException(type);
            }
        }
        for (Stack stack : topUps) {
            setQuantity(connection, stack.id, stack.quantity);
            changes.add(new Change(Change.Kind.QUANTITY, type, stack.slot, itemId, stack.quantity));
        }
        for (int slot : free) {
            int amount = Math.min(remaining, slotMax);
            insert(connection, accountId, characterId, type, slot, itemId, amount);
            changes.add(new Change(Change.Kind.ADD, type, slot, itemId, amount));
            remaining -= amount;
        }
        return changes;
    }

    /** Whether the whole quantity would fit (MoopleDEV checkSpace), without writing anything. */
    public static boolean fits(Connection connection, long characterId, int itemId, int quantity, Rules rules) throws SQLException {
        MapleInventoryType type = typeOf(itemId);
        if (type == null || quantity <= 0) {
            return false;
        }
        int slotMax = rules.slotMax(itemId);
        long room = 0;
        boolean[] occupied = new boolean[CAPACITY + 1];
        for (Stack stack : stacks(connection, characterId, false)) {
            if (stack.type != type) {
                continue;
            }
            occupied[stack.slot] = true;
            if (stack.itemId == itemId && stack.quantity < slotMax) {
                room += slotMax - stack.quantity;
            }
        }
        for (int slot = 1; slot <= CAPACITY; slot++) {
            if (!occupied[slot] && !rules.reserved(connection, characterId, type, slot)) {
                room += slotMax;
            }
        }
        return room >= quantity;
    }

    /**
     * MoopleDEV removeById: takes the quantity from the item's stacks, lowest slot first. Returns null
     * (nothing written) when the character has fewer than quantity.
     */
    public static List<Change> remove(Connection connection, long characterId, int itemId, int quantity) throws SQLException {
        MapleInventoryType type = typeOf(itemId);
        if (type == null || quantity <= 0) {
            throw new IllegalArgumentException("Not a stackable item removal: " + itemId + " x" + quantity);
        }
        lockCharacter(connection, characterId);
        List<Stack> owned = new ArrayList<>();
        int total = 0;
        for (Stack stack : stacks(connection, characterId, true)) {
            if (stack.itemId == itemId && stack.quantity > 0) {
                owned.add(stack);
                total += stack.quantity;
            }
        }
        if (total < quantity) {
            return null;
        }
        List<Change> changes = new ArrayList<>();
        int remaining = quantity;
        for (Stack stack : owned) {
            if (remaining == 0) {
                break;
            }
            int taken = Math.min(remaining, stack.quantity);
            remaining -= taken;
            if (taken == stack.quantity) {
                delete(connection, stack.id);
                changes.add(new Change(Change.Kind.REMOVE, type, stack.slot, itemId, 0));
            } else {
                setQuantity(connection, stack.id, stack.quantity - taken);
                changes.add(new Change(Change.Kind.QUANTITY, type, stack.slot, itemId, stack.quantity - taken));
            }
        }
        return Collections.unmodifiableList(changes);
    }

    /** Allocates a dedicated free slot for one stack (e.g. a newly bought throwing star set). */
    public static Change addDedicatedSlot(Connection connection, long accountId, long characterId, int itemId, int quantity, Rules rules) throws SQLException {
        MapleInventoryType type = typeOf(itemId);
        if (type == null || quantity <= 0) {
            throw new IllegalArgumentException("Not a stackable item grant: " + itemId + " x" + quantity);
        }
        lockCharacter(connection, characterId);
        boolean[] occupied = new boolean[CAPACITY + 1];
        for (Stack stack : stacks(connection, characterId, true)) {
            if (stack.type == type) {
                occupied[stack.slot] = true;
            }
        }
        for (int slot = 1; slot <= CAPACITY; slot++) {
            if (!occupied[slot] && !rules.reserved(connection, characterId, type, slot)) {
                insert(connection, accountId, characterId, type, slot, itemId, quantity);
                return new Change(Change.Kind.ADD, type, slot, itemId, quantity);
            }
        }
        throw new FullInventoryException(type);
    }

    /** Updates the quantity of one existing stackable slot (e.g. recharging throwing stars). */
    public static Change setSlotQuantity(Connection connection, long characterId, MapleInventoryType type, int slot, int itemId, int quantity) throws SQLException {
        if (quantity < 0) {
            throw new IllegalArgumentException("Invalid slot quantity");
        }
        lockCharacter(connection, characterId);
        for (Stack stack : stacks(connection, characterId, true)) {
            if (stack.type == type && stack.slot == slot && stack.itemId == itemId) {
                setQuantity(connection, stack.id, quantity);
                return new Change(Change.Kind.QUANTITY, type, slot, itemId, quantity);
            }
        }
        return null;
    }

    /** Deletes an entire stackable slot regardless of quantity (e.g. selling a throwing star stack). */
    public static Stack deleteSlot(Connection connection, long characterId, MapleInventoryType type, int slot, int itemId) throws SQLException {
        lockCharacter(connection, characterId);
        for (Stack stack : stacks(connection, characterId, true)) {
            if (stack.type == type && stack.slot == slot && stack.itemId == itemId) {
                delete(connection, stack.id);
                return stack;
            }
        }
        return null;
    }

    /**
     * MoopleDEV removeFromSlot: takes quantity of the item in exactly this slot. Returns null (nothing
     * written) when the slot holds another item or too few.
     */
    public static Change removeFromSlot(Connection connection, long characterId, MapleInventoryType type, int slot, int itemId, int quantity) throws SQLException {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Invalid removal quantity");
        }
        lockCharacter(connection, characterId);
        for (Stack stack : stacks(connection, characterId, true)) {
            if (stack.type != type || stack.slot != slot) {
                continue;
            }
            if (stack.itemId != itemId || stack.quantity < quantity) {
                return null;
            }
            // MoopleDEV isRechargable: an emptied stack of throwing stars stays in its slot.
            if (stack.quantity == quantity && !isThrowingStar(itemId)) {
                delete(connection, stack.id);
                return new Change(Change.Kind.REMOVE, type, slot, itemId, 0);
            }
            setQuantity(connection, stack.id, stack.quantity - quantity);
            return new Change(Change.Kind.QUANTITY, type, slot, itemId, stack.quantity - quantity);
        }
        return null;
    }

    private static void insert(Connection connection, long accountId, long characterId, MapleInventoryType type, int slot, int itemId, int quantity) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("INSERT INTO inventoryitems(characterid,accountid,itemid,inventorytype,position,quantity,cash)"
                + " VALUES (?,?,?,?,?,?,FALSE)", Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, characterId);
            statement.setLong(2, accountId);
            statement.setInt(3, itemId);
            statement.setInt(4, type.getType());
            statement.setInt(5, slot);
            statement.setInt(6, quantity);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Stackable item was not stored");
            }
        }
    }

    /**
     * MoopleDEV MapleInventoryManipulator.move for a USE, SETUP or ETC stack inside its tab.
     * - Same item on the destination: merges up to slotMax.
     * - Otherwise: moves or swaps the two slots.
     * Returns null (nothing written) for an empty or reserved source, an invalid slot, or a reserved
     * destination.
     */
    public static List<Change> moveStack(Connection connection, long characterId, MapleInventoryType type, int src, int dst, Rules rules) throws SQLException {
        if (type != MapleInventoryType.USE && type != MapleInventoryType.SETUP && type != MapleInventoryType.ETC) {
            throw new IllegalArgumentException("Not a stackable tab");
        }
        if (src < 1 || src > CAPACITY || dst < 1 || dst > CAPACITY || src == dst) {
            return null;
        }
        lockCharacter(connection, characterId);
        if (rules.reserved(connection, characterId, type, src) || rules.reserved(connection, characterId, type, dst)) {
            return null;
        }
        Stack from = null, to = null;
        for (Stack stack : stacks(connection, characterId, true)) {
            if (stack.type == type && stack.slot == src) from = stack;
            if (stack.type == type && stack.slot == dst) to = stack;
        }
        if (from == null) {
            return null;
        }
        List<Change> changes = new ArrayList<>();
        if (to != null && to.itemId == from.itemId) {
            int slotMax = rules.slotMax(from.itemId);
            if (slotMax > 1 && to.quantity < slotMax) {
                int moved = Math.min(from.quantity, slotMax - to.quantity);
                setQuantity(connection, to.id, to.quantity + moved);
                if (moved == from.quantity) {
                    delete(connection, from.id);
                    changes.add(new Change(Change.Kind.REMOVE, type, src, from.itemId, 0));
                } else {
                    setQuantity(connection, from.id, from.quantity - moved);
                    changes.add(new Change(Change.Kind.QUANTITY, type, src, from.itemId, from.quantity - moved));
                }
                changes.add(new Change(Change.Kind.QUANTITY, type, dst, to.itemId, to.quantity + moved));
                return changes;
            }
        }
        if (to == null) {
            setPosition(connection, from.id, dst);
        } else {
            // inventory_position is unique: park the source on 0 while the slots are swapped.
            setPosition(connection, from.id, 0);
            setPosition(connection, to.id, src);
            setPosition(connection, from.id, dst);
        }
        changes.add(new Change(Change.Kind.MOVE, type, src, from.itemId, from.quantity, dst));
        return changes;
    }

    /** The stack in one slot of a tab, or null. */
    public static Stack stackAt(Connection connection, long characterId, MapleInventoryType type, int slot) throws SQLException {
        for (Stack stack : stacks(connection, characterId, !connection.getAutoCommit())) {
            if (stack.type == type && stack.slot == slot) return stack;
        }
        return null;
    }

    private static void setPosition(Connection connection, long id, int position) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("UPDATE inventoryitems SET position=? WHERE inventoryitemid=? AND cash=FALSE")) {
            statement.setInt(1, position);
            statement.setLong(2, id);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Stackable item changed concurrently");
            }
        }
    }

    private static void setQuantity(Connection connection, long id, int quantity) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("UPDATE inventoryitems SET quantity=? WHERE inventoryitemid=? AND cash=FALSE")) {
            statement.setInt(1, quantity);
            statement.setLong(2, id);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Stackable item changed concurrently");
            }
        }
    }

    private static void delete(Connection connection, long id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM inventoryitems WHERE inventoryitemid=? AND cash=FALSE")) {
            statement.setLong(1, id);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Stackable item changed concurrently");
            }
        }
    }

    private static void lockCharacter(Connection connection, long characterId) throws SQLException {
        requireTransaction(connection);
        try (PreparedStatement statement = connection.prepareStatement("SELECT id FROM characters WHERE id=? FOR UPDATE")) {
            statement.setLong(1, characterId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new SQLException("Character is missing");
                }
            }
        }
    }

    private static void requireTransaction(Connection connection) throws SQLException {
        if (connection.getAutoCommit()) {
            throw new SQLException("Inventory changes require an explicit transaction");
        }
    }
}
