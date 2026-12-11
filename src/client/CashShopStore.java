// Credits: NagasakiGG
package client;

import constants.ItemConstants;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import tools.DatabaseConnection;

/**
 * Account-scoped cash locker with atomic debit and delivery.
 */
public final class CashShopStore {

    public static final int LOCKER_LIMIT = 100;
    public static final int CASH_BAG_CAPACITY = 24;
    public static final int CASH_ITEMS = 5, CASH_EQUIPMENT = 6;
    public static final int WORN_OFFSET = 100, WORN_SLOTS = 31;
    public static final int SAFETY_CHARM = 5130000;
    private static final String COUNT_PURCHASES = "SELECT COUNT(*) FROM inventoryitems WHERE cash=TRUE AND purchasedby=? AND" + " purchasesn=?";
    private static final String ITEM_COLUMNS = "l.inventoryitemid,l.sn,l.itemid,l.quantity,l.giftFrom,l.expiration,l.petlife";
    private static final String UNCLAIMED = "l.cash=TRUE AND l.consumed=FALSE AND l.characterid IS NULL";

    private CashShopStore() {
    }

    public enum Rejection {

        FUNDS,
        RECIPIENT,
        FULL,
        LIMIT,
        ITEM,
        SLOT
    }

    public static final class Rejected extends Exception {

        public final Rejection reason;

        private Rejected(Rejection reason) {
            super(reason.name());
            this.reason = reason;
        }
    }

    public static final class Item {

        public final long id, accountId, expiresMs, petLifeMs;
        public final int serial, itemId, quantity;
        public final String sender;

        Item(long id, long accountId, int serial, int itemId, int quantity, String sender, long expiresMs, long petLifeMs) {
            this.id = id;
            this.accountId = accountId;
            this.serial = serial;
            this.itemId = itemId;
            this.quantity = quantity;
            this.sender = sender;
            this.expiresMs = expiresMs;
            this.petLifeMs = petLifeMs;
        }
    }

    public static final class Receipt {

        public final List<Item> items;
        public final int remainingNx;
        public final String recipient;

        Receipt(List<Item> items, int remainingNx, String recipient) {
            this.items = Collections.unmodifiableList(items);
            this.remainingNx = remainingNx;
            this.recipient = recipient;
        }
    }

    public static final class Product {

        private final int serial, itemId, quantity;
        private final long expiresMs, petLifeMs;

        public Product(int serial, int itemId, int quantity, long expiresMs) {
            this(serial, itemId, quantity, expiresMs, 0);
        }

        public Product(int serial, int itemId, int quantity, long expiresMs, long petLifeMs) {
            if (serial < 1 || itemId < 1 || quantity < 1 || quantity > 65535 || expiresMs < 0 || petLifeMs < 0) {
                throw new IllegalArgumentException("Invalid cash item");
            }
            this.serial = serial;
            this.itemId = itemId;
            this.quantity = quantity;
            this.expiresMs = expiresMs;
            this.petLifeMs = petLifeMs;
        }
    }

    public static final class BagItem {

        public final Item item;
        public final int type, slot;

        BagItem(Item item, int type, int slot) {
            this.item = item;
            this.type = type;
            this.slot = slot;
        }
    }

    public static final class CrateUse {

        public final long id;
        public final int slot, quantity;

        public CrateUse(long id, int slot, int quantity) {
            this.id = id;
            this.slot = slot;
            this.quantity = quantity;
        }
    }

    public static final class CrateReward {

        public final List<BagItem> sources, rewards;

        CrateReward(List<BagItem> sources, List<BagItem> rewards) {
            this.sources = Collections.unmodifiableList(sources);
            this.rewards = Collections.unmodifiableList(rewards);
        }
    }

    public static List<Item> locker(long accountId) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection();
            PreparedStatement statement = connection.prepareStatement("SELECT " + ITEM_COLUMNS + " FROM inventoryitems l WHERE l.cash=TRUE AND accountid=?" + " AND (expiration=0 OR expiration>?) AND " + UNCLAIMED + " ORDER BY l.inventoryitemid")) {
            statement.setLong(1, accountId);
            statement.setLong(2, System.currentTimeMillis());
            List<Item> items = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    items.add(item(rows, accountId));
                }
            }
            return items;
        }
    }

    public static List<BagItem> bag(CharacterStore.Stored character) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return bag(connection, character.accountId, character.id, System.currentTimeMillis());
        }
    }

    static List<BagItem> bag(Connection connection, long accountId, long characterId, long now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT " + ITEM_COLUMNS + ",l.inventorytype,l.position FROM inventoryitems l WHERE" + " l.cash=TRUE AND l.characterid=? AND l.accountid=? AND" + " l.consumed=FALSE AND (l.expiration=0 OR l.expiration>?) ORDER" + " BY l.inventorytype,l.position")) {
            statement.setLong(1, characterId);
            statement.setLong(2, accountId);
            statement.setLong(3, now);
            List<BagItem> items = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    items.add(new BagItem(item(rows, accountId), rows.getInt(8), rows.getInt(9)));
                }
            }
            return items;
        }
    }

    private static <T> T inTransaction(DatabaseConnection.TransactionTask<T, Rejected> action) throws Exception {
        return DatabaseConnection.inTransaction(Connection.TRANSACTION_READ_COMMITTED, action);
    }

    public static BagItem withdraw(CharacterStore.Stored character, long itemId, int templateId, int type, int slot) throws Exception {
        return inTransaction(connection -> withdraw(connection, character.accountId, character.id, itemId, templateId, type, slot, System.currentTimeMillis()));
    }

    static BagItem withdraw(Connection connection, long accountId, long characterId, long itemId, int templateId, int type, int slot, long now) throws SQLException, Rejected {
        if (connection.getAutoCommit()) {
            throw new IllegalArgumentException("Cash withdrawal needs a transaction");
        }
        checkSlot(type, slot);
        lockCharacter(connection, accountId, characterId);
        Item item;
        try (PreparedStatement statement = connection.prepareStatement("SELECT " + ITEM_COLUMNS + " FROM inventoryitems l WHERE l.cash=TRUE AND l.accountid=? AND" + " l.inventoryitemid=? AND l.consumed=FALSE AND (l.expiration=0 OR" + " l.expiration>?)")) {
            statement.setLong(1, accountId);
            statement.setLong(2, itemId);
            statement.setLong(3, now);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new Rejected(Rejection.ITEM);
                }
                item = item(row, accountId);
            }
        }
        if (item.itemId != templateId || inventoryType(templateId) != type) {
            throw new Rejected(Rejection.ITEM);
        }
        try (PreparedStatement statement = connection.prepareStatement("SELECT characterid,inventorytype,position FROM inventoryitems WHERE" + " cash=TRUE AND inventoryitemid=? AND characterid IS NOT NULL")) {
            statement.setLong(1, itemId);
            try (ResultSet row = statement.executeQuery()) {
                if (row.next()) {
                    if (row.getLong(1) == characterId && row.getInt(2) == type && row.getInt(3) == slot) {
                        return new BagItem(item, type, slot);
                    }
                    throw new Rejected(Rejection.ITEM);
                }
            }
        }
        clearExpired(connection, characterId, type, now);
        try (PreparedStatement statement = connection.prepareStatement("SELECT inventoryitemid FROM inventoryitems WHERE cash=TRUE AND" + " characterid=? AND inventorytype=? AND position=?")) {
            statement.setLong(1, characterId);
            statement.setInt(2, type);
            statement.setInt(3, slot);
            try (ResultSet row = statement.executeQuery()) {
                if (row.next()) {
                    throw new Rejected(Rejection.SLOT);
                }
            }
        }
        insertBagItem(connection, characterId, itemId, type, slot);
        return new BagItem(item, type, slot);
    }

    public static Item deposit(CharacterStore.Stored character, long itemId, int templateId, int type, int slot) throws Exception {
        return inTransaction(connection -> deposit(connection, character.accountId, character.id, itemId, templateId, type, slot, System.currentTimeMillis()));
    }

    static Item deposit(Connection connection, long accountId, long characterId, long itemId, int templateId, int type, int slot, long now) throws SQLException, Rejected {
        if (connection.getAutoCommit()) {
            throw new IllegalArgumentException("Cash deposit needs a transaction");
        }
        checkSlot(type, slot);
        lockCharacter(connection, accountId, characterId);
        Item transfer = findBagItem(connection, accountId, characterId, itemId, templateId, type, slot, now);
        if (count(connection, "SELECT COUNT(*) FROM inventoryitems l WHERE l.cash=TRUE AND accountid=? " + "AND (expiration=0 OR expiration>?) AND " + UNCLAIMED, accountId, now) >= LOCKER_LIMIT) {
            throw new Rejected(Rejection.FULL);
        }
        deleteBagItem(connection, characterId, itemId, type, slot);
        return transfer;
    }

    /** Opens one crate at {@code slot} in {@link #CASH_ITEMS} and grants {@code rewardItemId} into the cash bag of its inventory type. */
    public static CrateReward openCrate(long accountId, long characterId, int sourceItemId, int slot, int rewardItemId) throws Exception {
        return inTransaction(connection -> openCrate(connection, accountId, characterId, sourceItemId, slot, rewardItemId, System.currentTimeMillis()));
    }

    /** Transaction-scoped single-crate open from {@code slot} in {@link #CASH_ITEMS}; visible for tests. */
    public static CrateReward openCrate(Connection connection, long accountId, long characterId, int sourceItemId, int slot, int rewardItemId, long now) throws SQLException, Rejected {
        if (connection.getAutoCommit()) {
            throw new IllegalArgumentException("Crate opening needs a transaction");
        }
        checkSlot(CASH_ITEMS, slot);
        lockCharacter(connection, accountId, characterId);
        Item source = itemAt(connection, accountId, characterId, CASH_ITEMS, slot);
        if (source == null || source.itemId != sourceItemId || source.expiresMs > 0 && source.expiresMs <= now) {
            throw new Rejected(Rejection.ITEM);
        }
        return openCrate(connection, accountId, characterId, sourceItemId,
                Collections.singletonList(new CrateUse(source.id, slot, 1)),
                Collections.singletonList(rewardItemId), false, now);
    }

    public static CrateReward openCrate(CharacterStore.Stored character, int sourceItemId, List<CrateUse> uses,
            List<Integer> rewardItemIds, boolean fromLocker) throws Exception {
        return inTransaction(connection -> openCrate(connection, character.accountId, character.id, sourceItemId,
                uses, rewardItemIds, fromLocker, System.currentTimeMillis()));
    }

    static CrateReward openCrate(Connection connection, long accountId, long characterId, int sourceItemId,
            List<CrateUse> uses, List<Integer> rewardItemIds, boolean fromLocker, long now) throws SQLException, Rejected {
        if (connection.getAutoCommit()) {
            throw new IllegalArgumentException("Crate opening needs a transaction");
        }
        if (uses.isEmpty() || uses.size() > 5 || rewardItemIds.isEmpty() || rewardItemIds.size() > 5) {
            throw new Rejected(Rejection.ITEM);
        }
        Set<Long> serials = new HashSet<>();
        int total = 0;
        for (CrateUse use : uses) {
            if (!fromLocker) {
                checkSlot(CASH_ITEMS, use.slot);
            }
            if (use.id <= 0 || fromLocker && use.slot != 0 || !serials.add(use.id) || use.quantity < 1 || use.quantity > 5) {
                throw new Rejected(Rejection.ITEM);
            }
            total += use.quantity;
        }
        if (total != rewardItemIds.size()) {
            throw new Rejected(Rejection.ITEM);
        }
        Map<Integer, Integer> needed = new TreeMap<>();
        for (int reward : rewardItemIds) {
            int type = inventoryType(reward);
            if (type == 0) {
                throw new Rejected(Rejection.ITEM);
            }
            needed.merge(type, 1, Integer::sum);
        }
        lockCharacter(connection, accountId, characterId);
        List<Item> sources = new ArrayList<>(uses.size());
        for (CrateUse use : uses) {
            Item item = fromLocker ? lockLockerCrate(connection, accountId, use.id, sourceItemId, now)
                    : findBagItem(connection, accountId, characterId, use.id, sourceItemId, CASH_ITEMS, use.slot, now);
            if (use.quantity > item.quantity) {
                throw new Rejected(Rejection.ITEM);
            }
            sources.add(item);
        }
        List<BagItem> updated = new ArrayList<>(uses.size());
        for (int i = 0; i < uses.size(); i++) {
            CrateUse use = uses.get(i);
            if (fromLocker) {
                setRemainingQuantity(connection, sources.get(i), sources.get(i).quantity - use.quantity);
            } else {
                updated.add(decrementBagItem(connection, characterId, sources.get(i), CASH_ITEMS, use.slot, use.quantity));
            }
        }
        Map<Integer, Iterator<Integer>> slotsByType = new HashMap<>();
        for (Map.Entry<Integer, Integer> need : needed.entrySet()) {
            int type = need.getKey();
            clearExpired(connection, characterId, type, now);
            List<Integer> slots = freeSlots(connection, characterId, type);
            if (slots.size() < need.getValue()) {
                throw new Rejected(Rejection.FULL);
            }
            slotsByType.put(type, slots.iterator());
        }
        List<BagItem> rewards = new ArrayList<>(total);
        for (int i = 0; i < total; i++) {
            int type = inventoryType(rewardItemIds.get(i));
            Item reward = grantCrateItem(connection, accountId, rewardItemIds.get(i), type, now + CRATE_REWARD_DAYS * 86_400_000L);
            int slot = slotsByType.get(type).next();
            insertBagItem(connection, characterId, reward.id, type, slot);
            rewards.add(new BagItem(reward, type, slot));
        }
        return new CrateReward(updated, rewards);
    }

    private static Item lockLockerCrate(Connection connection, long accountId, long id, int template, long now) throws SQLException, Rejected {
        try (PreparedStatement statement = connection.prepareStatement("SELECT " + ITEM_COLUMNS + " FROM inventoryitems l WHERE "
                + UNCLAIMED + " AND l.accountid=? AND l.inventoryitemid=? AND l.itemid=? AND l.inventorytype=? AND l.position=0"
                + " AND (l.expiration=0 OR l.expiration>?) FOR UPDATE")) {
            statement.setLong(1, accountId);
            statement.setLong(2, id);
            statement.setInt(3, template);
            statement.setInt(4, CASH_ITEMS);
            statement.setLong(5, now);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new Rejected(Rejection.ITEM);
                }
                return item(row, accountId);
            }
        }
    }

    /** Crate rewards last 90 days, like the other limited cash items (owner decision, 11.12.2026; not in the WZ). */
    static final int CRATE_REWARD_DAYS = 90;

    private static Item grantCrateItem(Connection connection, long accountId, int templateId, int type, long expiresMs) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("INSERT INTO" + " inventoryitems(accountid,sn,itemid,quantity,expiration,cash,inventorytype,position)" + " VALUES (?,0,?,1,?,TRUE,?,0)", Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, accountId);
            statement.setInt(2, templateId);
            statement.setLong(3, expiresMs);
            statement.setInt(4, type);
            statement.executeUpdate();
            try (ResultSet key = statement.getGeneratedKeys()) {
                if (!key.next()) {
                    throw new SQLException("Crate item has no generated ID");
                }
                return new Item(key.getLong(1), accountId, 0, templateId, 1, "", expiresMs, 0);
            }
        }
    }

    /**
     * Gives a cash item or pet that was not bought: a new item in the first free cash bag slot, inside the caller's
     * transaction. expiresMs 0 is permanent. Rejected(FULL) when the bag has no free slot.
     */
    public static BagItem grantToBag(Connection connection, long accountId, long characterId, int itemId, int quantity, long expiresMs, long petLifeMs, long now)
            throws SQLException, Rejected {
        if (connection.getAutoCommit()) {
            throw new IllegalArgumentException("A cash item grant needs a transaction");
        }
        int type = inventoryType(itemId);
        if (type == 0 || quantity < 1 || quantity > 65535) {
            throw new Rejected(Rejection.ITEM);
        }
        lockCharacter(connection, accountId, characterId);
        clearExpired(connection, characterId, type, now);
        List<Integer> slots = freeSlots(connection, characterId, type);
        if (slots.isEmpty()) {
            throw new Rejected(Rejection.FULL);
        }
        long id;
        try (PreparedStatement statement = connection.prepareStatement("INSERT INTO inventoryitems(accountid,sn,itemid,quantity,expiration,petlife,cash,inventorytype,position)"
                + " VALUES (?,0,?,?,?,?,TRUE,?,0)", Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, accountId);
            statement.setInt(2, itemId);
            statement.setInt(3, quantity);
            statement.setLong(4, expiresMs);
            statement.setLong(5, petLifeMs);
            statement.setInt(6, type);
            statement.executeUpdate();
            try (ResultSet key = statement.getGeneratedKeys()) {
                if (!key.next()) {
                    throw new SQLException("Cash item has no generated ID");
                }
                id = key.getLong(1);
            }
        }
        insertBagItem(connection, characterId, id, type, slots.get(0));
        return new BagItem(new Item(id, accountId, 0, itemId, quantity, "", expiresMs, petLifeMs), type, slots.get(0));
    }

    private static List<Integer> freeSlots(Connection connection, long characterId, int type) throws SQLException {
        boolean[] used = new boolean[CASH_BAG_CAPACITY + 1];
        try (PreparedStatement statement = connection.prepareStatement("SELECT position FROM inventoryitems WHERE cash=TRUE AND characterid=? AND" + " inventorytype=? AND position BETWEEN 1 AND ?")) {
            statement.setLong(1, characterId);
            statement.setInt(2, type);
            statement.setInt(3, CASH_BAG_CAPACITY);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    used[rows.getInt(1)] = true;
                }
            }
        }
        List<Integer> free = new ArrayList<>();
        for (int slot = 1; slot <= CASH_BAG_CAPACITY; slot++) {
            if (!used[slot]) {
                free.add(slot);
            }
        }
        return free;
    }

    public static void moveEquipment(CharacterStore.Stored character, int source, int destination) throws Exception {
        inTransaction(connection -> {
            moveEquipment(connection, character.accountId, character.id, source, destination, System.currentTimeMillis());
            return null;
        });
    }

    static void moveEquipment(Connection connection, long accountId, long characterId, int source, int destination, long now) throws SQLException, Rejected {
        if (connection.getAutoCommit()) {
            throw new IllegalArgumentException("Cash equipment movement needs a transaction");
        }
        if (!equipmentPosition(source) || !equipmentPosition(destination) || source == destination) {
            throw new Rejected(Rejection.SLOT);
        }
        lockCharacter(connection, accountId, characterId);
        clearExpired(connection, characterId, CASH_EQUIPMENT, now);
        int from = Math.abs(source), to = Math.abs(destination);
        Item moving = itemAt(connection, accountId, characterId, CASH_EQUIPMENT, from);
        Item replaced = itemAt(connection, accountId, characterId, CASH_EQUIPMENT, to);
        if (moving == null || destination < 0 && destination != wornPosition(moving.itemId) || source < 0 && replaced != null && source != wornPosition(replaced.itemId)) {
            throw new Rejected(Rejection.ITEM);
        }
        deleteBagItem(connection, characterId, moving.id, CASH_EQUIPMENT, from);
        if (replaced != null) {
            deleteBagItem(connection, characterId, replaced.id, CASH_EQUIPMENT, to);
        }
        insertBagItem(connection, characterId, moving.id, CASH_EQUIPMENT, to);
        if (replaced != null) {
            insertBagItem(connection, characterId, replaced.id, CASH_EQUIPMENT, from);
        }
    }

    private static boolean equipmentPosition(int position) {
        return position >= 1 && position <= CASH_BAG_CAPACITY || position <= -WORN_OFFSET - 1 && position >= -WORN_OFFSET - WORN_SLOTS;
    }

    private static int wornPosition(int itemId) {
        switch (ItemConstants.category(itemId)) {
            case 100:
                // Cap
                return -101;
            case 101:
                // Face accessory
                return -102;
            case 102:
                // Eye accessory
                return -103;
            case 103:
                // Earrings
                return -104;
            case 104:
            case 105:
                // Top or overall
                return -105;
            case 106:
                return -106;
            case 107:
                return -107;
            case 108:
                return -108;
            case 109:
                // Shield
                return -110;
            case 110:
                // Cape
                return -109;
            case 170:
                // Cash weapon
                return -111;
            default:
                return 0;
        }
    }

    private static Item itemAt(Connection connection, long accountId, long characterId, int type, int slot) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT " + ITEM_COLUMNS + " FROM inventoryitems l WHERE l.cash=TRUE AND l.accountid=? AND" + " l.characterid=? AND l.inventorytype=? AND l.position=? AND" + " l.consumed=FALSE")) {
            statement.setLong(1, accountId);
            statement.setLong(2, characterId);
            statement.setInt(3, type);
            statement.setInt(4, slot);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? item(row, accountId) : null;
            }
        }
    }

    private static void clearExpired(Connection connection, long characterId, int type, long now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("UPDATE inventoryitems l SET l.characterid=NULL,l.position=0" + " WHERE l.cash=TRUE AND l.characterid=? AND l.inventorytype=?" + " AND l.expiration>0 AND l.expiration<=?")) {
            statement.setLong(1, characterId);
            statement.setInt(2, type);
            statement.setLong(3, now);
            statement.executeUpdate();
        }
    }

    static BagItem consume(Connection connection, long accountId, long characterId, int templateId, int slot, long now) throws SQLException, Rejected {
        if (connection.getAutoCommit()) {
            throw new IllegalArgumentException("Cash item use needs a transaction");
        }
        checkSlot(CASH_ITEMS, slot);
        lockCharacter(connection, accountId, characterId);
        Item item;
        try (PreparedStatement statement = connection.prepareStatement("SELECT " + ITEM_COLUMNS + " FROM inventoryitems l WHERE l.cash=TRUE AND l.accountid=? AND" + " l.itemid=? AND l.characterid=? AND l.inventorytype=? AND" + " l.position=? AND l.consumed=FALSE AND (l.expiration=0 OR" + " l.expiration>?)")) {
            statement.setLong(1, accountId);
            statement.setInt(2, templateId);
            statement.setLong(3, characterId);
            statement.setInt(4, CASH_ITEMS);
            statement.setInt(5, slot);
            statement.setLong(6, now);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new Rejected(Rejection.ITEM);
                }
                item = item(row, accountId);
            }
        }
        return decrementBagItem(connection, characterId, item, CASH_ITEMS, slot, 1);
    }

    /** Consumes one unit of the lowest-slot non-expired cash item matching {@code templateId}, or null when absent. */
    public static BagItem consumeFirst(Connection connection, long accountId, long characterId, int templateId, long now) throws SQLException {
        if (connection.getAutoCommit()) {
            throw new IllegalArgumentException("Cash item use needs a transaction");
        }
        try { lockCharacter(connection, accountId, characterId); } catch (Rejected unexpected) { throw new SQLException("Could not lock character for cash item " + templateId, unexpected); }
        Item item;
        int slot;
        try (PreparedStatement statement = connection.prepareStatement("SELECT " + ITEM_COLUMNS + ",l.position FROM inventoryitems l WHERE l.cash=TRUE AND l.accountid=? AND"
                + " l.itemid=? AND l.characterid=? AND l.inventorytype=? AND l.consumed=FALSE AND (l.expiration=0 OR l.expiration>?) ORDER BY l.position LIMIT 1")) {
            statement.setLong(1, accountId);
            statement.setInt(2, templateId);
            statement.setLong(3, characterId);
            statement.setInt(4, CASH_ITEMS);
            statement.setLong(5, now);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    return null;
                }
                item = item(row, accountId);
                slot = row.getInt(8);
            }
        }
        try {
            return decrementBagItem(connection, characterId, item, CASH_ITEMS, slot, 1);
        } catch (Rejected unexpected) {
            throw new SQLException("Could not consume cash item " + templateId, unexpected);
        }
    }

    private static BagItem decrementBagItem(Connection connection, long characterId, Item item, int type, int slot, int quantity) throws SQLException, Rejected {
        int remaining = item.quantity - quantity;
        if (remaining == 0) {
            deleteBagItem(connection, characterId, item.id, type, slot);
        }
        setRemainingQuantity(connection, item, remaining);
        Item updated = new Item(item.id, item.accountId, item.serial, item.itemId, remaining, item.sender, item.expiresMs, item.petLifeMs);
        return new BagItem(updated, type, slot);
    }

    private static void setRemainingQuantity(Connection connection, Item item, int remaining) throws SQLException, Rejected {
        // A spent final unit keeps the original purchase row for commodity limits.
        try (PreparedStatement statement = connection.prepareStatement("UPDATE inventoryitems SET quantity=?,consumed=? WHERE inventoryitemid=?" + " AND cash=TRUE")) {
            statement.setInt(1, Math.max(1, remaining));
            statement.setBoolean(2, remaining == 0);
            statement.setLong(3, item.id);
            if (statement.executeUpdate() != 1) {
                throw new Rejected(Rejection.ITEM);
            }
        }
    }

    private static Item findBagItem(Connection connection, long accountId, long characterId, long itemId, int templateId, int type, int slot, long now) throws SQLException, Rejected {
        try (PreparedStatement statement = connection.prepareStatement("SELECT " + ITEM_COLUMNS + " FROM inventoryitems l WHERE l.cash=TRUE AND l.accountid=? AND" + " l.inventoryitemid=? AND l.itemid=? AND l.characterid=? AND" + " l.inventorytype=? AND l.position=? AND l.consumed=FALSE AND" + " (l.expiration=0 OR l.expiration>?)")) {
            statement.setLong(1, accountId);
            statement.setLong(2, itemId);
            statement.setInt(3, templateId);
            statement.setLong(4, characterId);
            statement.setInt(5, type);
            statement.setInt(6, slot);
            statement.setLong(7, now);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new Rejected(Rejection.ITEM);
                }
                return item(row, accountId);
            }
        }
    }

    private static void deleteBagItem(Connection connection, long characterId, long itemId, int type, int slot) throws SQLException, Rejected {
        try (PreparedStatement statement = connection.prepareStatement("UPDATE inventoryitems SET characterid=NULL,position=0 WHERE characterid=?" + " AND inventorytype=? AND position=? AND inventoryitemid=? AND" + " cash=TRUE")) {
            statement.setLong(1, characterId);
            statement.setInt(2, type);
            statement.setInt(3, slot);
            statement.setLong(4, itemId);
            if (statement.executeUpdate() != 1) {
                throw new Rejected(Rejection.ITEM);
            }
        }
    }

    private static void insertBagItem(Connection connection, long characterId, long itemId, int type, int slot) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("UPDATE inventoryitems SET characterid=?,inventorytype=?,position=? WHERE" + " inventoryitemid=? AND cash=TRUE AND characterid IS NULL AND" + " consumed=FALSE")) {
            statement.setLong(1, characterId);
            statement.setInt(2, type);
            statement.setInt(3, slot);
            statement.setLong(4, itemId);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Cash locker item is unavailable");
            }
        }
    }

    private static void checkSlot(int type, int slot) throws Rejected {
        if ((type != CASH_ITEMS && type != CASH_EQUIPMENT) || slot < 1 || slot > CASH_BAG_CAPACITY) {
            throw new Rejected(Rejection.SLOT);
        }
    }

    private static int inventoryType(int templateId) {
        if (ItemConstants.isEquip(templateId)) {
            return CASH_EQUIPMENT;
        }
        return ItemConstants.isCash(templateId) ? CASH_ITEMS : 0;
    }

    private static Item item(ResultSet row, long accountId) throws SQLException {
        return new Item(row.getLong(1), accountId, row.getInt(2), row.getInt(3), row.getInt(4), row.getString(5), row.getLong(6), row.getLong(7));
    }

    public static Receipt purchase(CharacterStore.Stored buyer, String recipient, String giftMessage, int serial, int price, int limit, List<Product> products) throws Exception {
        return inTransaction(connection -> purchase(connection, buyer.accountId, buyer.name, recipient, giftMessage, serial, price, limit, products));
    }

    public static int purchasedCount(long buyer, int serial) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return count(connection, COUNT_PURCHASES, buyer, serial);
        }
    }

    static Receipt purchase(Connection connection, long buyer, String buyerName, String recipient, String message, int serial, int price, int limit, List<Product> products) throws SQLException, Rejected {
        if (connection.getAutoCommit() || buyer < 1 || serial < 1 || price < 0 || limit < 0 || products.isEmpty() || products.size() > LOCKER_LIMIT) {
            throw new IllegalArgumentException("Invalid cash purchase");
        }
        long owner = buyer;
        String canonicalRecipient = "";
        if (recipient != null) {
            try (PreparedStatement statement = connection.prepareStatement("SELECT accountid,name FROM characters WHERE name=?")) {
                statement.setString(1, recipient);
                try (ResultSet row = statement.executeQuery()) {
                    if (!row.next() || row.getLong(1) == buyer) {
                        throw new Rejected(Rejection.RECIPIENT);
                    }
                    owner = row.getLong(1);
                    canonicalRecipient = row.getString(2);
                }
            }
        }
        lockAccount(connection, Math.min(buyer, owner));
        if (buyer != owner) {
            lockAccount(connection, Math.max(buyer, owner));
        }
        if (count(connection, "SELECT COUNT(*) FROM inventoryitems l WHERE l.cash=TRUE AND" + " accountid=? AND (expiration=0 OR expiration>?) AND " + UNCLAIMED, owner, System.currentTimeMillis()) + products.size() > LOCKER_LIMIT) {
            throw new Rejected(Rejection.FULL);
        }
        if (limit > 0 && count(connection, COUNT_PURCHASES, buyer, serial) >= limit) {
            throw new Rejected(Rejection.LIMIT);
        }
        int remaining = CashBalanceStore.debit(connection, buyer, price);
        if (remaining < 0) {
            throw new Rejected(Rejection.FUNDS);
        }
        String sender = recipient == null ? "" : buyerName;
        List<Item> items = new ArrayList<>(products.size());
        try (PreparedStatement statement = connection.prepareStatement("INSERT INTO" + " inventoryitems(accountid,purchasedby,purchasesn,sn,itemid,quantity,giftFrom,giftMessage,expiration,petlife,cash,inventorytype,position)" + " VALUES (?,?,?,?,?,?,?,?,?,?,TRUE,?,0)", Statement.RETURN_GENERATED_KEYS)) {
            for (Product product : products) {
                statement.setLong(1, owner);
                statement.setLong(2, buyer);
                if (items.isEmpty()) {
                    statement.setInt(3, serial);
                } else {
                    statement.setNull(3, java.sql.Types.INTEGER);
                }
                statement.setInt(4, product.serial);
                statement.setInt(5, product.itemId);
                statement.setInt(6, product.quantity);
                statement.setString(7, sender);
                statement.setString(8, recipient == null ? "" : message);
                statement.setLong(9, product.expiresMs);
                statement.setLong(10, product.petLifeMs);
                statement.setInt(11, inventoryType(product.itemId));
                statement.executeUpdate();
                try (ResultSet key = statement.getGeneratedKeys()) {
                    if (!key.next()) {
                        throw new SQLException("Cash item has no generated ID");
                    }
                    items.add(new Item(key.getLong(1), owner, product.serial, product.itemId, product.quantity, sender, product.expiresMs, product.petLifeMs));
                }
            }
        }
        return new Receipt(items, remaining, canonicalRecipient);
    }

    private static void lockAccount(Connection connection, long id) throws SQLException, Rejected {
        try (PreparedStatement statement = connection.prepareStatement("SELECT banned FROM accounts WHERE id=? FOR UPDATE")) {
            statement.setLong(1, id);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next() || row.getBoolean(1)) {
                    throw new Rejected(Rejection.RECIPIENT);
                }
            }
        }
    }

    /** Shared by death/charm handling to keep the same account-before-character lock order. */
    static void lockCharacter(Connection connection, long accountId, long characterId) throws SQLException, Rejected {
        lockAccount(connection, accountId);
        try (PreparedStatement statement = connection.prepareStatement("SELECT id FROM characters WHERE id=? AND accountid=? FOR UPDATE")) {
            statement.setLong(1, characterId);
            statement.setLong(2, accountId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new Rejected(Rejection.RECIPIENT);
                }
            }
        }
    }

    private static int count(Connection connection, String sql, long account, long second) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, account);
            statement.setLong(2, second);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new SQLException("Cash locker count missing");
                }
                return row.getInt(1);
            }
        }
    }
}
