// Credits: NagasakiGG
package client;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import tools.DatabaseConnection;

/** Character-owned saved appearances; categories and slots follow the native beauty album. */
public final class BeautyAlbumStore {
    public static final int BASE_SLOTS = 3;

    public enum Action {
        SAVE, APPLY, DELETE;

        /** BEAUTY_ALBUM request code: 1 save, 2 apply, 3 delete; null for anything else. */
        public static Action fromCode(int code) {
            switch (code) {
                case 1: return SAVE;
                case 2: return APPLY;
                case 3: return DELETE;
                default: return null;
            }
        }
    }

    private BeautyAlbumStore() {
    }

    public static Map<Integer, Integer> list(long accountId, long characterId, int category) throws SQLException {
        if (!validOwner(accountId, characterId) || column(category) == null) return null;
        return access(accountId, characterId, category, -1, null);
    }

    public static Map<Integer, Integer> change(long accountId, long characterId, int category, int slot, Action action) throws SQLException {
        if (!validOwner(accountId, characterId) || column(category) == null
                || slot < 0 || slot >= BASE_SLOTS || action == null) return null;
        return access(accountId, characterId, category, slot, action);
    }

    private static Map<Integer, Integer> access(long accountId, long characterId, int category, int slot, Action action) throws SQLException {
        return DatabaseConnection.inOptionalTransaction(connection -> {
            Integer current = lockAppearance(connection, accountId, characterId, column(category));
            if (current == null) {
                return null;
            }
            Map<Integer, Integer> saved = read(connection, characterId, category);
            if (action == Action.SAVE) {
                if (saved.containsKey(slot)) {
                    return null;
                }
                validateAppearance(category, current);
                try (PreparedStatement statement = connection.prepareStatement("INSERT INTO characterbeautyalbum(characterid,category,slot,appearance) VALUES (?,?,?,?)")) {
                    statement.setLong(1, characterId);
                    statement.setInt(2, category);
                    statement.setInt(3, slot);
                    statement.setInt(4, current);
                    statement.executeUpdate();
                }
                saved.put(slot, current);
            } else {
                Integer appearance = saved.get(slot);
                if (appearance == null) {
                    return null;
                }
                if (action == Action.APPLY) {
                    try (PreparedStatement statement = connection.prepareStatement("UPDATE characters SET " + column(category) + "=? WHERE id=? AND accountid=?")) {
                        statement.setInt(1, appearance);
                        statement.setLong(2, characterId);
                        statement.setLong(3, accountId);
                        statement.executeUpdate();
                    }
                } else {
                    try (PreparedStatement statement = connection.prepareStatement("DELETE FROM characterbeautyalbum WHERE characterid=? AND category=? AND slot=?")) {
                        statement.setLong(1, characterId);
                        statement.setInt(2, category);
                        statement.setInt(3, slot);
                        statement.executeUpdate();
                    }
                    saved.remove(slot);
                }
            }
            return Collections.unmodifiableMap(saved);
        });
    }

    private static Integer lockAppearance(Connection connection, long accountId, long characterId, String column) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT banned FROM accounts WHERE id=? FOR UPDATE")) {
            statement.setLong(1, accountId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next() || row.getBoolean(1)) return null;
            }
        }
        try (PreparedStatement statement = connection.prepareStatement("SELECT " + column + " FROM characters WHERE id=? AND accountid=? FOR UPDATE")) {
            statement.setLong(1, characterId);
            statement.setLong(2, accountId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) return null;
                int appearance = row.getInt(1);
                if (row.wasNull()) throw new SQLException("Missing persisted appearance");
                return appearance;
            }
        }
    }

    private static Map<Integer, Integer> read(Connection connection, long characterId, int category) throws SQLException {
        Map<Integer, Integer> result = new TreeMap<>();
        try (PreparedStatement statement = connection.prepareStatement("SELECT slot,appearance FROM characterbeautyalbum WHERE characterid=? AND category=? ORDER BY slot FOR UPDATE")) {
            statement.setLong(1, characterId);
            statement.setInt(2, category);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    int slot = rows.getInt(1), appearance = rows.getInt(2);
                    if (rows.wasNull() || slot < 0 || slot >= BASE_SLOTS)
                        throw new SQLException("Invalid persisted beauty album slot");
                    validateAppearance(category, appearance);
                    result.put(slot, appearance);
                }
            }
        }
        return result;
    }

    private static void validateAppearance(int category, int value) throws SQLException {
        if (value < 0 || (category == 2 && value > 255))
            throw new SQLException("Invalid persisted beauty album appearance");
    }

    private static String column(int category) {
        switch (category) {
            case 0: return "hair";
            case 1: return "face";
            case 2: return "skincolor";
            default: return null;
        }
    }

    private static boolean validOwner(long accountId, long characterId) {
        return accountId > 0 && accountId <= 0xffffffffL && characterId > 0 && characterId <= 0xffffffffL;
    }
}
