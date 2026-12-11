package client;

import client.inventory.InventoryStore;
import constants.ServerConstants;
import java.sql.*;
import java.util.*;
import server.maps.ClassicMaps;
import tools.DatabaseConnection;

/**
 * Typed local character persistence. Request blobs and migration tokens are never stored.
 */
public final class CharacterStore {

    private CharacterStore() {
    }

    public enum Failure {

        NAME_TAKEN,
        NO_SLOTS,
        DISABLED
    }

    public static final class StoreException extends SQLException {

        public final Failure reason;

        StoreException(Failure reason) {
            super(reason.name());
            this.reason = reason;
        }

        StoreException(Failure reason, SQLException cause) {
            super(reason.name(), cause);
            this.reason = reason;
        }
    }

    public static final class Stored {

        public final long id, accountId, map;
        public final String name;
        public final int level, gender, skin, face, hair, portal;
        public final boolean gameMaster;
        public final StatStore.Snapshot runtime;
        public final int strength, dexterity, intelligence, luck;
        public final Map<Integer, Integer> equipment, cashEquipment;

        private Stored(long id, long accountId, String name, int level, long map, int gender, int skin, int face, int hair, Map<Integer, Integer> equipment, Map<Integer, Integer> cashEquipment, StatStore.Snapshot runtime, boolean gameMaster, int portal) {
            this.id = id;
            this.accountId = accountId;
            this.name = name;
            this.level = level;
            this.map = map;
            this.gender = gender;
            this.skin = skin;
            this.face = face;
            this.hair = hair;
            this.runtime = runtime;
            this.strength = runtime.strength;
            this.dexterity = runtime.dexterity;
            this.intelligence = runtime.intelligence;
            this.luck = runtime.luck;
            this.gameMaster = gameMaster;
            this.portal = portal;
            this.equipment = Collections.unmodifiableMap(new TreeMap<Integer, Integer>(equipment));
            this.cashEquipment = Collections.unmodifiableMap(new TreeMap<Integer, Integer>(cashEquipment));
        }

        /** The same character without the GM flag (/gmoff for the rest of the connection). */
        public Stored withoutGameMaster() {
            return gameMaster ? new Stored(id, accountId, name, level, map, gender, skin, face, hair, equipment, cashEquipment, runtime, false, portal) : this;
        }

        public byte[] record() {
            return ClassicCharacterRecord.encode(id, accountId, name, gender, skin, face, hair, equipment, cashEquipment, runtime, map, portal);
        }
    }

    private static final String SELECT = "SELECT" + " c.id,c.accountid,c.name,c.level,c.`map`,c.gender,c.skincolor,c.face,c.hair,c.gm,c.spawnpoint" + " FROM characters c ";

    public static List<Stored> list(long accountId) throws Exception {
        try (Connection c = DatabaseConnection.getConnection()) {
            return list(c, accountId);
        }
    }

    /** The account's characters of one world (MoopleDEV loadCharacters per world). */
    public static List<Stored> list(long accountId, int world) throws Exception {
        List<Stored> result = new ArrayList<>();
        try (Connection c = DatabaseConnection.getConnection(); PreparedStatement s = c.prepareStatement("SELECT id FROM characters WHERE accountid=? AND world=? ORDER BY id")) {
            s.setLong(1, accountId);
            s.setInt(2, world);
            java.util.Set<Long> ids = new java.util.HashSet<>();
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    ids.add(r.getLong(1));
                }
            }
            for (Stored character : list(c, accountId)) {
                if (ids.contains(character.id)) {
                    result.add(character);
                }
            }
        }
        return Collections.unmodifiableList(result);
    }

    public static Stored find(long accountId, long characterId) throws Exception {
        try (Connection c = DatabaseConnection.getConnection()) {
            return find(c, accountId, characterId);
        }
    }

    public static Stored findByName(String name) throws Exception {
        if (!name.matches("[A-Za-z0-9]{3,12}")) {
            throw new IllegalArgumentException("Invalid character name");
        }
        try (Connection c = DatabaseConnection.getConnection();
            PreparedStatement s = c.prepareStatement(SELECT + "WHERE c.name=?")) {
            s.setString(1, name);
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? read(r) : null;
            }
        }
    }

    public enum Appearance {

        SKIN,
        FACE,
        HAIR
    }

    public static void gmAppearance(long accountId, long characterId, Appearance field, int value) throws Exception {
        String column = field == Appearance.SKIN ? "skincolor" : field.name().toLowerCase(Locale.ROOT);
        String sql = "UPDATE characters c JOIN accounts a ON a.id=c.accountid SET c." + column + "=? WHERE c.id=? AND c.accountid=? AND a.banned=FALSE AND a.gm>0";
        try (Connection c = DatabaseConnection.getConnection();
            PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, value);
            s.setLong(2, characterId);
            s.setLong(3, accountId);
            s.executeUpdate();
        }
    }

    /**
     * Spends one {@code couponId} from the Cash tab and sets the hair or face in one transaction.
     *
     * @return the coupon stack after the use, or null when the character has no usable coupon
     */
    public static CashShopStore.BagItem useBeautyCoupon(long accountId, long characterId, int couponId, Appearance field, int value) throws Exception {
        if (field == Appearance.SKIN || value < 0) {
            throw new IllegalArgumentException("Beauty coupons change hair or face only");
        }
        return DatabaseConnection.inTransaction(c -> {
            CashShopStore.BagItem coupon = CashShopStore.consumeFirst(c, accountId, characterId, couponId, System.currentTimeMillis());
            if (coupon == null) {
                return null;
            }
            try (PreparedStatement s = c.prepareStatement("UPDATE characters SET " + field.name().toLowerCase(Locale.ROOT) + "=? WHERE id=? AND accountid=?")) {
                s.setInt(1, value);
                s.setLong(2, characterId);
                s.setLong(3, accountId);
                if (s.executeUpdate() != 1) {
                    throw new SQLException("Beauty coupon character is missing");
                }
            }
            return coupon;
        });
    }

    public static Stored move(long accountId, long characterId, long map, int portal) throws Exception {
        ClassicMaps.load(map).portal(portal);
        return DatabaseConnection.inTransaction(c -> move(c, accountId, characterId, map, portal));
    }

    static Stored move(Connection c, long accountId, long characterId, long map, int portal) throws SQLException {
        nativeId(accountId);
        nativeId(characterId);
        if (map < 0 || map > 0xffffffffL || portal < 0 || portal > 255) {
            throw new IllegalArgumentException("Invalid character location");
        }
        try (PreparedStatement s = c.prepareStatement("SELECT c.id FROM characters c JOIN accounts a ON a.id=c.accountid WHERE" + " c.id=? AND c.accountid=? AND a.banned=FALSE FOR UPDATE")) {
            s.setLong(1, characterId);
            s.setLong(2, accountId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    throw new SQLException("Character location owner is not enabled");
                }
            }
        }
        try (PreparedStatement s = c.prepareStatement("UPDATE characters SET `map`=?,spawnpoint=? WHERE id=? AND accountid=?")) {
            s.setLong(1, map);
            s.setInt(2, portal);
            s.setLong(3, characterId);
            s.setLong(4, accountId);
            s.executeUpdate();
        }
        return find(c, accountId, characterId);
    }

    public static Stored create(long accountId, String name, int gender, int skin, int face, int hair, Map<Integer, Integer> equipment, int strength, int dexterity, int intelligence, int luck) throws Exception {
        return create(accountId, 0, name, gender, skin, face, hair, equipment, strength, dexterity, intelligence, luck);
    }

    /** Creates a character in a world (characters.world, as in MoopleDEV). */
    public static Stored create(long accountId, int world, String name, int gender, int skin, int face, int hair, Map<Integer, Integer> equipment, int strength, int dexterity, int intelligence, int luck) throws Exception {
        return DatabaseConnection.inTransaction(c -> {
            Stored result = create(c, accountId, name, gender, skin, face, hair, equipment, strength, dexterity, intelligence, luck);
            if (world != 0) {
                try (PreparedStatement s = c.prepareStatement("UPDATE characters SET world=? WHERE id=?")) {
                    s.setInt(1, world);
                    s.setLong(2, result.id);
                    s.executeUpdate();
                }
            }
            return result;
        });
    }

    public static boolean delete(long accountId, long characterId) throws SQLException {
        return DatabaseConnection.inTransaction(c -> delete(c, accountId, characterId));
    }

    /** Caller owns the transaction; character-owned records are removed by foreign-key cascades. */
    static boolean delete(Connection c, long accountId, long characterId) throws SQLException {
        nativeId(accountId);
        nativeId(characterId);
        if (c.getAutoCommit()) {
            throw new SQLException("Character deletion requires an explicit transaction");
        }
        Savepoint savepoint = c.setSavepoint();
        try {
            try (PreparedStatement s = c.prepareStatement("SELECT banned FROM accounts WHERE id=? FOR UPDATE")) {
                s.setLong(1, accountId);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next() || r.getBoolean(1)) {
                        throw new StoreException(Failure.DISABLED);
                    }
                }
            }
            boolean owned;
            try (PreparedStatement s = c.prepareStatement("SELECT id FROM characters WHERE id=? AND accountid=? FOR UPDATE")) {
                s.setLong(1, characterId);
                s.setLong(2, accountId);
                try (ResultSet r = s.executeQuery()) {
                    owned = r.next();
                }
            }
            boolean deleted = false;
            // A guild master must hand over or dissolve the guild first (3.0.0 StringPool 5934).
            if (owned && !GuildStore.isLeader(c, characterId)) {
                try (PreparedStatement s = c.prepareStatement("DELETE FROM characters WHERE id=? AND accountid=?")) {
                    s.setLong(1, characterId);
                    s.setLong(2, accountId);
                    deleted = s.executeUpdate() == 1;
                }
            }
            c.releaseSavepoint(savepoint);
            return deleted;
        } catch (SQLException | RuntimeException failure) {
            DatabaseConnection.rollbackAndReleaseSavepoint(c, savepoint, failure);
            throw failure;
        }
    }

    static List<Stored> list(Connection c, long accountId) throws SQLException {
        nativeId(accountId);
        try (PreparedStatement s = c.prepareStatement(SELECT + "WHERE c.accountid=? ORDER BY c.id")) {
            s.setLong(1, accountId);
            List<Stored> result = new ArrayList<Stored>();
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    result.add(read(r));
                }
            }
            return Collections.unmodifiableList(result);
        }
    }

    static Stored find(Connection c, long accountId, long characterId) throws SQLException {
        nativeId(accountId);
        nativeId(characterId);
        try (PreparedStatement s = c.prepareStatement(SELECT + "WHERE c.accountid=? AND c.id=?")) {
            s.setLong(1, accountId);
            s.setLong(2, characterId);
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? read(r) : null;
            }
        }
    }

    /**
     * Caller owns transaction; this method never commits it. Failed writes roll back to its
     * savepoint.
     */
    static Stored create(Connection c, long accountId, String name, int gender, int skin, int face, int hair, Map<Integer, Integer> equipment, int strength, int dexterity, int intelligence, int luck) throws SQLException {
        nativeId(accountId);
        validate(name, gender, skin, face, hair);
        validateStats(strength, dexterity, intelligence, luck);
        Map<Integer, Integer> worn = validateEquipment(equipment);
        if (c.getAutoCommit()) {
            throw new SQLException("Character creation requires an explicit transaction");
        }
        Savepoint savepoint = c.setSavepoint();
        try {
            int slots;
            try (PreparedStatement s = c.prepareStatement("SELECT banned,characterslots FROM accounts WHERE id=? FOR UPDATE")) {
                s.setLong(1, accountId);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next() || r.getBoolean(1)) {
                        throw new StoreException(Failure.DISABLED);
                    }
                    slots = AccountStore.validateCharacterSlots(r.getInt(2));
                }
            }
            GameMasters.Role role = GameMasters.role(c, accountId);
            String startPrefix = role.gm ? "gm.character.start." : "character.start.";
            long startMap = startMap(startPrefix + "map");
            int startPortal = startPortal(startMap, startPrefix + "portal");
            int job = role.gm ? GameMasters.creationJob() : 0;
            if (role.gm) worn.putAll(GameMasters.outfit());
            // A locking read sees current committed rows, even if this transaction already has a
            // snapshot.
            try (PreparedStatement s = c.prepareStatement("SELECT id FROM characters WHERE accountid=? FOR UPDATE")) {
                s.setLong(1, accountId);
                int count = 0;
                try (ResultSet r = s.executeQuery()) {
                    while (r.next()) {
                        count++;
                    }
                }
                if (count >= slots) {
                    throw new StoreException(Failure.NO_SLOTS);
                }
            }
            long id;
            try (PreparedStatement s = c.prepareStatement("INSERT INTO" + " characters(accountid,name,`map`,gender,skincolor,face,hair,`str`,dex,`int`,luk,initialStr,initialDex,initialInt,initialLuk,gm,spawnpoint,job,rewardedLevel,rewardedAdvancement)" + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,1,0)", Statement.RETURN_GENERATED_KEYS)) {
                s.setLong(1, accountId);
                s.setString(2, name);
                s.setLong(3, startMap);
                s.setInt(4, gender);
                s.setInt(5, skin);
                s.setInt(6, face);
                s.setInt(7, hair);
                s.setInt(8, strength);
                s.setInt(9, dexterity);
                s.setInt(10, intelligence);
                s.setInt(11, luck);
                s.setInt(12, strength);
                s.setInt(13, dexterity);
                s.setInt(14, intelligence);
                s.setInt(15, luck);
                s.setBoolean(16, role.gm);
                s.setInt(17, startPortal);
                s.setInt(18, job);
                try {
                    if (s.executeUpdate() != 1) {
                        throw new SQLException("Character insert did not affect one row");
                    }
                } catch (SQLException failure) {
                    if (failure.getErrorCode() == 1062) {
                        throw new StoreException(Failure.NAME_TAKEN, failure);
                    }
                    throw failure;
                }
                try (ResultSet r = s.getGeneratedKeys()) {
                    if (!r.next()) {
                        throw new SQLException("Missing generated character ID");
                    }
                    id = r.getLong(1);
                    if (r.wasNull() || id < 1 || id > 0xffffffffL || r.next()) {
                        throw new SQLException("Generated character ID outside native range");
                    }
                }
            }
            InventoryStore.createWorn(c, accountId, id, worn);
            if (role.gm) {
                try {
                    SkillStore.maxSkills(c, accountId, id);
                } catch (java.io.IOException failure) {
                    throw new SQLException("Cannot load GM skill levels from WZ data", failure);
                }
            }
            Stored result = find(c, accountId, id);
            if (result == null) {
                throw new SQLException("Created character could not be read back");
            }
            // Validate the response record before committing a new character.
            result.record();
            c.releaseSavepoint(savepoint);
            return result;
        } catch (SQLException | RuntimeException failure) {
            DatabaseConnection.rollbackAndReleaseSavepoint(c, savepoint, failure);
            throw failure;
        }
    }

    private static Stored read(ResultSet r) throws SQLException {
        long id = r.getLong(1), account = r.getLong(2), map = r.getLong(5);
        String name = r.getString(3);
        int level = r.getInt(4), gender = r.getInt(6), skin = r.getInt(7), face = r.getInt(8), hair = r.getInt(9);
        boolean gm = r.getBoolean(10);
        int portal = r.getInt(11);
        StatStore.Snapshot runtime = StatStore.read(r.getStatement().getConnection(), id);
        try {
            nativeId(id);
            nativeId(account);
            validate(name, gender, skin, face, hair);
            if (runtime == null || level < 1 || map < 0 || map > 0xffffffffL || portal < 0 || portal > 255) {
                throw new IllegalArgumentException("Invalid persisted character state");
            }
            return new Stored(id, account, name, level, map, gender, skin, face, hair, InventoryStore.equipped(r.getStatement().getConnection(), id), cashEquipment(r.getStatement().getConnection(), account, id), runtime, gm, portal);
        } catch (IllegalArgumentException failure) {
            throw new SQLException("Invalid persisted character", failure);
        }
    }

    private static Map<Integer, Integer> cashEquipment(Connection connection, long accountId, long characterId) throws SQLException {
        Map<Integer, Integer> equipment = new TreeMap<>();
        for (CashShopStore.BagItem entry : CashShopStore.bag(connection, accountId, characterId, System.currentTimeMillis())) {
            if (entry.type != CashShopStore.CASH_EQUIPMENT || entry.slot <= CashShopStore.WORN_OFFSET) {
                continue;
            }
            int slot = entry.slot - CashShopStore.WORN_OFFSET;
            if (slot > CashShopStore.WORN_SLOTS || entry.item.itemId < 1 || equipment.put(slot, entry.item.itemId) != null) {
                throw new SQLException("Invalid persisted cash equipment slot");
            }
        }
        return equipment;
    }

    private static void nativeId(long id) {
        if (id < 1 || id > 0xffffffffL) {
            throw new IllegalArgumentException("ID outside native unsigned 32-bit range");
        }
    }

    private static void validate(String name, int gender, int skin, int face, int hair) {
        if (name == null || !name.matches("[A-Za-z0-9]{3,12}") || gender < 0 || gender > 1 || skin < 0 || skin > 255 || face < 0 || hair < 0) {
            throw new IllegalArgumentException("Invalid local character identity/appearance");
        }
    }

    private static long startMap(String key) throws SQLException {
        long fallback = "gm.character.start.map".equals(key) ? ServerConstants.GM_CHARACTER_START_MAP : ServerConstants.CHARACTER_START_MAP;
        String value = ServerConstants.getProperties().getProperty(key, Long.toString(fallback)).trim();
        try {
            long map = Long.parseLong(value);
            if (map < 0 || map > 0xffffffffL) throw new NumberFormatException();
            return map;
        } catch (NumberFormatException invalid) {
            throw new SQLException(key + " must be a configured unsigned map ID", invalid);
        }
    }

    private static int startPortal(long map, String key) throws SQLException {
        int fallback = "gm.character.start.portal".equals(key) ? ServerConstants.GM_CHARACTER_START_PORTAL : ServerConstants.CHARACTER_START_PORTAL;
        String value = ServerConstants.getProperties().getProperty(key, Integer.toString(fallback)).trim();
        try {
            int portal = Integer.parseInt(value);
            if (portal < 0 || portal > 255) throw new NumberFormatException();
            ClassicMaps.load(map).portal(portal);
            return portal;
        } catch (java.io.IOException | IllegalArgumentException invalid) {
            throw new SQLException("Configured character start map/portal is unavailable", invalid);
        }
    }

    private static void validateStats(int strength, int dexterity, int intelligence, int luck) {
        if (strength < 4 || strength > 12 || dexterity < 4 || dexterity > 12 || intelligence < 4 || intelligence > 12 || luck < 4 || luck > 12 || strength + dexterity + intelligence + luck != 25) {
            throw new IllegalArgumentException("Initial stats must each be 4-12 and total 25");
        }
    }

    private static Map<Integer, Integer> validateEquipment(Map<Integer, Integer> equipment) {
        if (equipment == null || equipment.size() > 31) {
            throw new IllegalArgumentException("Invalid appearance slots");
        }
        Map<Integer, Integer> sorted = new TreeMap<>();
        for (Map.Entry<Integer, Integer> entry : equipment.entrySet()) {
            Integer slot = entry.getKey(), item = entry.getValue();
            if (slot == null || item == null || slot < 1 || slot > 31 || item < 1) {
                throw new IllegalArgumentException("Invalid appearance item");
            }
            sorted.put(slot, item);
        }
        return sorted;
    }
}
