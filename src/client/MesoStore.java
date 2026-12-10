package client;

import java.sql.*;
import tools.DatabaseConnection;

/**
 * Character meso (MoopleDEV gainMeso), always inside the caller's transaction.
 */
public final class MesoStore {

    private MesoStore() {
    }

    /** characters.meso is a signed INT, as in MoopleDEV. */
    public static final long MAX_MESO = Integer.MAX_VALUE;

    public static long meso(Connection c, long characterId) throws SQLException {
        try (PreparedStatement statement = c.prepareStatement("SELECT meso FROM characters WHERE id=?")) {
            statement.setLong(1, characterId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new SQLException("Character is missing");
                }
                return row.getLong(1);
            }
        }
    }

    public static long meso(long characterId) throws Exception {
        try (Connection c = DatabaseConnection.getConnection()) {
            return meso(c, characterId);
        }
    }

    /**
     * MoopleDEV gainMeso inside the caller's transaction: returns the new amount, or -1 (nothing written)
     * when the result would be negative or exceed MAX_MESO.
     */
    public static long gainMeso(Connection c, long characterId, long gain) throws SQLException {
        if (c.getAutoCommit()) {
            throw new SQLException("Meso changes require an explicit transaction");
        }
        long current;
        try (PreparedStatement statement = c.prepareStatement("SELECT meso FROM characters WHERE id=? FOR UPDATE")) {
            statement.setLong(1, characterId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new SQLException("Character is missing");
                }
                current = row.getLong(1);
            }
        }
        long result = current + gain;
        if (result < 0 || result > MAX_MESO) {
            return -1;
        }
        try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET meso=? WHERE id=?")) {
            statement.setLong(1, result);
            statement.setLong(2, characterId);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Character is missing");
            }
        }
        return result;
    }
}
