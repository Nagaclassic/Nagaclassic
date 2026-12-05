// Credits: NagasakiGG
package client;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import tools.DatabaseConnection;

/**
 * Account-scoped Cash Shop currency.
 */
public final class CashBalanceStore {

    private CashBalanceStore() {
    }

    public static int nx(long accountId) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return nx(connection, accountId, false);
        }
    }

    private static int nx(Connection connection, long accountId, boolean lock) throws SQLException {
        String query = "SELECT nxCredit FROM accounts WHERE id = ?" + (lock ? " FOR UPDATE" : "");
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setLong(1, accountId);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getInt(1) : 0;
            }
        }
    }

    static int debit(Connection connection, long accountId, int amount) throws SQLException {
        if (connection.getAutoCommit() || amount < 0) {
            throw new IllegalArgumentException("An explicit transaction and a nonnegative NX charge are required");
        }
        if (amount == 0) {
            return nx(connection, accountId, false);
        }
        try (PreparedStatement statement = connection.prepareStatement("UPDATE accounts SET nxCredit=nxCredit-? WHERE id=? AND nxCredit>=?")) {
            statement.setInt(1, amount);
            statement.setLong(2, accountId);
            statement.setInt(3, amount);
            return statement.executeUpdate() == 1 ? nx(connection, accountId, false) : -1;
        }
    }

    public static int grantToGm(long accountId, int amount) throws Exception {
        return DatabaseConnection.inTransaction(connection -> grantToGm(connection, accountId, amount));
    }

    static int grantToGm(Connection connection, long accountId, int amount) throws SQLException {
        if (connection.getAutoCommit() || amount <= 0) {
            throw new IllegalArgumentException("An explicit transaction and a positive NX grant are required");
        }
        GameRuntimeStore.lockGm(connection, accountId);
        int total = Math.addExact(nx(connection, accountId, true), amount);
        try (PreparedStatement statement = connection.prepareStatement("UPDATE accounts SET nxCredit=? WHERE id=?")) {
            statement.setInt(1, total);
            statement.setLong(2, accountId);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("NX account missing");
            }
        }
        return total;
    }
}
