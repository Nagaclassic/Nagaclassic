// Credits: NagasakiGG
package client;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.DatabaseConnection;

/**
 * Function keys per character and preset (table keymap). Only keys that differ from the client default are stored,
 * so a character without rows gets the client's own default layout.
 */
public final class KeymapStore {

    public static final int QUICKSLOT_COUNT = 32;

    private KeymapStore() {
    }

    /** Preset index to (key index to binding), changed keys only. */
    public static Map<Integer, Map<Integer, MapleKeyBinding>> load(long characterId) throws SQLException {
        Map<Integer, Map<Integer, MapleKeyBinding>> presets = new TreeMap<>();
        try (Connection connection = DatabaseConnection.getConnection();
                PreparedStatement query = connection.prepareStatement("SELECT preset,`key`,type,action FROM keymap WHERE characterid=?")) {
            query.setLong(1, characterId);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    int preset = rows.getInt("preset"), key = rows.getInt("key");
                    if (preset >= MapleKeyBinding.PRESET_COUNT || key >= MapleKeyBinding.KEY_COUNT) {
                        continue;
                    }
                    presets.computeIfAbsent(preset, p -> new TreeMap<>()).put(key, new MapleKeyBinding(rows.getInt("type"), rows.getInt("action")));
                }
            }
        }
        return presets;
    }

    /** Applies the changed keys of one preset in one transaction; a key set back to its default loses its row. */
    public static void change(long characterId, int preset, Map<Integer, MapleKeyBinding> changes) throws SQLException {
        List<Integer> reset = new ArrayList<>();
        DatabaseConnection.runTransaction(connection -> {
            try (PreparedStatement upsert = connection.prepareStatement("INSERT INTO keymap(characterid,preset,`key`,type,action) VALUES (?,?,?,?,?)"
                    + " ON DUPLICATE KEY UPDATE type=VALUES(type),action=VALUES(action)");
                    PreparedStatement delete = connection.prepareStatement("DELETE FROM keymap WHERE characterid=? AND preset=? AND `key`=?")) {
                for (Map.Entry<Integer, MapleKeyBinding> change : changes.entrySet()) {
                    int key = change.getKey();
                    MapleKeyBinding binding = change.getValue();
                    if (binding.isDefault(key)) {
                        reset.add(key);
                        delete.setLong(1, characterId);
                        delete.setInt(2, preset);
                        delete.setInt(3, key);
                        delete.addBatch();
                    } else {
                        upsert.setLong(1, characterId);
                        upsert.setInt(2, preset);
                        upsert.setInt(3, key);
                        upsert.setInt(4, binding.getType());
                        upsert.setInt(5, binding.getAction());
                        upsert.addBatch();
                    }
                }
                if (reset.size() < changes.size()) {
                    upsert.executeBatch();
                }
                if (!reset.isEmpty()) {
                    delete.executeBatch();
                }
            }
        });
    }

    /** The 32 quick slot keys, or null while the character keeps the client default. */
    public static int[] loadQuickslots(long characterId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
                PreparedStatement query = connection.prepareStatement("SELECT slots FROM quickslot WHERE characterid=?")) {
            query.setLong(1, characterId);
            try (ResultSet rows = query.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                byte[] slots = rows.getBytes("slots");
                if (slots == null || slots.length != QUICKSLOT_COUNT * 4) {
                    return null;
                }
                int[] keys = new int[QUICKSLOT_COUNT];
                java.nio.ByteBuffer.wrap(slots).order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(keys);
                return keys;
            }
        }
    }

    public static void changeQuickslots(long characterId, int[] keys) throws SQLException {
        java.nio.ByteBuffer slots = java.nio.ByteBuffer.allocate(QUICKSLOT_COUNT * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (int key : keys) {
            slots.putInt(key);
        }
        try (Connection connection = DatabaseConnection.getConnection();
                PreparedStatement upsert = connection.prepareStatement("INSERT INTO quickslot(characterid,slots) VALUES (?,?) ON DUPLICATE KEY UPDATE slots=VALUES(slots)")) {
            upsert.setLong(1, characterId);
            upsert.setBytes(2, slots.array());
            upsert.executeUpdate();
        }
    }

    /** Returns {hpItemId, mpItemId} for Pet Auto Potions (0 when unset). */
    public static int[] loadAutoPotions(long characterId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
                PreparedStatement query = connection.prepareStatement("SELECT hp_item,mp_item FROM pet_autopotion WHERE characterid=?")) {
            query.setLong(1, characterId);
            try (ResultSet rows = query.executeQuery()) {
                if (!rows.next()) {
                    return new int[] { 0, 0 };
                }
                return new int[] { rows.getInt(1), rows.getInt(2) };
            }
        }
    }

    /** Persists one Pet Auto Potion slot (C2S 0x0199 mode 1 = HP, mode 2 = MP). */
    public static void changeAutoPotion(long characterId, boolean mp, int itemId) throws SQLException {
        String column = mp ? "mp_item" : "hp_item";
        String sql = "INSERT INTO pet_autopotion(characterid," + column + ") VALUES (?,?)"
                + " ON DUPLICATE KEY UPDATE " + column + "=VALUES(" + column + ")";
        try (Connection connection = DatabaseConnection.getConnection();
                PreparedStatement upsert = connection.prepareStatement(sql)) {
            upsert.setLong(1, characterId);
            upsert.setInt(2, itemId);
            upsert.executeUpdate();
        }
    }
}
