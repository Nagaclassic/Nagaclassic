// Credits: NagasakiGG
package server.life;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import tools.DatabaseConnection;

/**
 * Monster drop tables from drop_data, cached per monster, as in MoopleDEV: itemid 0 is a meso drop of
 * minimum..maximum mesos. Global drops are not read (drop_data_global is empty and has no Classic
 * continent mapping).
 */
public final class MapleMonsterInformationProvider {

    private static final MapleMonsterInformationProvider instance = new MapleMonsterInformationProvider();
    private final Map<Integer, List<MonsterDropEntry>> drops = new ConcurrentHashMap<>();

    private MapleMonsterInformationProvider() {
    }

    public static MapleMonsterInformationProvider getInstance() {
        return instance;
    }

    /** The drops of today, in the server's local time; the cache holds the rows of every period. */
    public List<MonsterDropEntry> retrieveDrop(int monsterId) throws SQLException {
        return validOn(allDrops(monsterId), LocalDate.now());
    }

    static List<MonsterDropEntry> validOn(List<MonsterDropEntry> entries, LocalDate day) {
        List<MonsterDropEntry> valid = new ArrayList<>(entries);
        valid.removeIf(entry -> !entry.isValid(day));
        return valid;
    }

    private List<MonsterDropEntry> allDrops(int monsterId) throws SQLException {
        List<MonsterDropEntry> cached = drops.get(monsterId);
        if (cached != null) {
            return cached;
        }
        try (Connection connection = DatabaseConnection.getConnection()) {
            List<MonsterDropEntry> loaded = retrieveDrop(connection, monsterId);
            drops.put(monsterId, loaded);
            return loaded;
        }
    }

    static List<MonsterDropEntry> retrieveDrop(Connection connection, int monsterId) throws SQLException {
        List<MonsterDropEntry> result = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("SELECT itemid,chance,minimum_quantity,maximum_quantity,questid,valid_from,valid_until FROM drop_data"
                + " WHERE dropperid=? ORDER BY id")) {
            statement.setInt(1, monsterId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    int itemId = rows.getInt(1), chance = rows.getInt(2), minimum = rows.getInt(3), maximum = rows.getInt(4);
                    if (itemId < 0 || chance < 0 || minimum < 1 || maximum < minimum) {
                        throw new SQLException("Invalid drop_data row for monster " + monsterId + ": item " + itemId);
                    }
                    result.add(new MonsterDropEntry(itemId, chance, minimum, maximum, rows.getInt(5),
                            rows.getObject(6, LocalDate.class), rows.getObject(7, LocalDate.class)));
                }
            }
        }
        return Collections.unmodifiableList(result);
    }

    /** MoopleDEV clearDrops: reload drop_data on next use (e.g. after importing rows). */
    public void clearDrops() {
        drops.clear();
    }
}
