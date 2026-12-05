// Credits: NagasakiGG
package client;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.ArrayList;
import java.util.List;
import tools.DatabaseConnection;

/**
 * A pending request or one reciprocal character friendship per pair.
 */
public final class ClassicBuddyStore {

    public static final String DEFAULT_GROUP = "Default Group";

    public static final class Contact {

        public final long id, account, requestedBy;
        public final String name, group;
        public final int level, job;
        public final boolean accepted;

        private Contact(ResultSet row) throws SQLException {
            id = row.getLong("id");
            account = row.getLong("account_id");
            name = row.getString("name");
            group = row.getString("group_name");
            level = row.getInt("level");
            job = row.getInt("job");
            requestedBy = row.getLong("requested_by");
            accepted = row.getBoolean("accepted");
        }
    }

    private ClassicBuddyStore() {
    }

    public static List<Contact> list(long owner) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return list(connection, owner);
        }
    }

    static List<Contact> list(Connection connection, long owner) throws SQLException {
        String sql = "SELECT c.id,c.accountid AS account_id,c.name,c.level,c.job, b.`group` AS" + " group_name,b.requestedby AS requested_by,NOT b.pending AS accepted FROM" + " buddies b JOIN characters c ON c.id=b.buddyid JOIN accounts a ON" + " a.id=c.accountid WHERE b.characterid=? AND NOT a.banned ORDER BY c.name";
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            query.setLong(1, owner);
            try (ResultSet rows = query.executeQuery()) {
                List<Contact> contacts = new ArrayList<>();
                while (rows.next()) {
                    contacts.add(new Contact(rows));
                }
                return contacts;
            }
        }
    }

    /** Only reciprocal accepted contacts may request each other's location. */
    public static Contact acceptedContact(long owner, String name) throws Exception {
        for (Contact contact : list(owner)) {
            if (contact.accepted && contact.name.equalsIgnoreCase(name)) {
                return contact;
            }
        }
        return null;
    }

    public static boolean request(long sender, long target, String group) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return request(connection, sender, target, group);
        }
    }

    static boolean request(Connection connection, long sender, long target, String group) throws SQLException {
        if (sender == target) {
            return false;
        }
        boolean ownTransaction = connection.getAutoCommit();
        if (ownTransaction) {
            connection.setAutoCommit(false);
        }
        Savepoint before = connection.setSavepoint();
        String sql = "INSERT IGNORE INTO buddies(characterid,buddyid,pending,`group`,requestedby)" + " VALUES (?,?,TRUE,?,?),(?,?,TRUE,?,?)";
        try {
            // Lock in a stable order so simultaneous reciprocal requests cannot leave half a pair.
            if (!lockPair(connection, sender, target)) {
                connection.rollback(before);
                return false;
            }
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setLong(1, sender);
                statement.setLong(2, target);
                statement.setString(3, group);
                statement.setLong(4, sender);
                statement.setLong(5, target);
                statement.setLong(6, sender);
                statement.setString(7, DEFAULT_GROUP);
                statement.setLong(8, sender);
                if (statement.executeUpdate() != 2) {
                    connection.rollback(before);
                    return false;
                }
            }
            if (ownTransaction) {
                connection.commit();
            }
            return true;
        } catch (SQLException | RuntimeException failure) {
            connection.rollback(before);
            throw failure;
        } finally {
            if (ownTransaction) {
                connection.rollback();
                connection.setAutoCommit(true);
            } else {
                connection.releaseSavepoint(before);
            }
        }
    }

    private static boolean lockPair(Connection connection, long first, long second) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("SELECT c.id FROM characters c JOIN accounts a ON a.id=c.accountid WHERE" + " c.id IN (?,?) AND NOT a.banned ORDER BY c.id FOR UPDATE")) {
            query.setLong(1, Math.min(first, second));
            query.setLong(2, Math.max(first, second));
            try (ResultSet rows = query.executeQuery()) {
                return rows.next() && rows.next();
            }
        }
    }

    /** Removes the contact pair in both directions (pending or accepted). */
    public static boolean remove(long owner, long buddy) throws Exception {
        if (owner == buddy) {
            return false;
        }
        try (Connection connection = DatabaseConnection.getConnection();
            PreparedStatement statement = connection.prepareStatement("DELETE FROM buddies WHERE (characterid=? AND buddyid=?) OR (characterid=? AND buddyid=?)")) {
            statement.setLong(1, owner);
            statement.setLong(2, buddy);
            statement.setLong(3, buddy);
            statement.setLong(4, owner);
            return statement.executeUpdate() > 0;
        }
    }

    public static boolean accept(long recipient, long sender) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return accept(connection, recipient, sender);
        }
    }

    static boolean accept(Connection connection, long recipient, long sender) throws SQLException {
        if (recipient == sender) {
            return false;
        }
        String sql = "UPDATE buddies b JOIN characters c ON c.id=b.requestedby JOIN accounts a ON" + " a.id=c.accountid SET b.pending=FALSE WHERE ((b.characterid=? AND" + " b.buddyid=?) OR (b.characterid=? AND b.buddyid=?)) AND b.requestedby=? AND" + " b.pending AND NOT a.banned";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, recipient);
            statement.setLong(2, sender);
            statement.setLong(3, sender);
            statement.setLong(4, recipient);
            statement.setLong(5, sender);
            return statement.executeUpdate() == 2;
        }
    }
}
