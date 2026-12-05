/*
	This file is part of the OdinMS Maple Story Server
    Copyright (C) 2008 Patrick Huy <patrick.huy@frz.cc>
		       Matthias Butz <matze@odinms.de>
		       Jan Christian Meyer <vimes@odinms.de>

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as
    published by the Free Software Foundation version 3 as published by
    the Free Software Foundation. You may not use, modify or distribute
    this program under any other version of the GNU Affero General Public
    License.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
// Credits: NagasakiGG
package tools;

import constants.ServerConstants;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.util.Properties;

/**
 * Shared JDBC access. Callers own and close their connections.
 */
public final class DatabaseConnection {

    public static final String DATABASE_NAME = "nagaclassic_mscw";
    public static final int RETURN_GENERATED_KEYS = Statement.RETURN_GENERATED_KEYS;

    private DatabaseConnection() {
    }

    public static Connection getConnection() throws SQLException {
        try {
            ServerConstants.load();
            Properties privateSettings = new Properties();
            Path file = getPrivatePath("database.properties");
            if (Files.isRegularFile(file)) {
                try (InputStream input = Files.newInputStream(file)) {
                    privateSettings.load(input);
                }
            }
            Properties props = ServerConstants.getProperties();
            String url = firstNonEmpty(props.getProperty("db_url"), privateSettings.getProperty("jdbc.url"), ServerConstants.DB_URL);
            String user = firstNonEmpty(props.getProperty("db_user"), privateSettings.getProperty("jdbc.user"), ServerConstants.DB_USER);
            String password = props.getProperty("db_pass");
            if (password == null || password.isEmpty()) {
                password = privateSettings.getProperty("jdbc.password");
            }
            if (password == null || password.isEmpty()) {
                password = ServerConstants.DB_PASS;
            }
            if (url == null || user == null) {
                throw new SQLException("Configure ServerConstants DB constants, server.properties or database.properties");
            }
            Class.forName("com.mysql.cj.jdbc.Driver");
            return DriverManager.getConnection(url, user, password);
        } catch (IOException | ClassNotFoundException failure) {
            throw new SQLException("Cannot load the database configuration or JDBC driver", failure);
        }
    }

    private static String firstNonEmpty(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.trim().isEmpty()) {
                return candidate.trim();
            }
        }
        return null;
    }

    public static Path getPrivatePath(String filename) throws IOException {
        String directory = System.getenv("MSCWP_SECRET_CONFIG_DIR");
        Path pointer = Paths.get("config/secret-directory.local.txt");
        if ((directory == null || directory.trim().isEmpty()) && Files.isRegularFile(pointer)) {
            directory = new String(Files.readAllBytes(pointer), StandardCharsets.UTF_8).trim();
        }
        if (directory == null || directory.trim().isEmpty()) {
            return Paths.get("config", filename);
        }
        Path root = Paths.get(directory.trim());
        if (!root.isAbsolute()) {
            throw new IOException("The private configuration directory must be absolute");
        }
        return root.resolve(filename);
    }

    public interface TransactionTask<T, E extends Exception> {

        T run(Connection connection) throws SQLException, E;
    }

    public interface VoidTransactionTask<E extends Exception> {

        void run(Connection connection) throws SQLException, E;
    }

    public static <T, E extends Exception> T inTransaction(TransactionTask<T, E> task) throws SQLException, E {
        return inTransaction(0, task);
    }

    public static <T, E extends Exception> T inTransaction(int isolationLevel, TransactionTask<T, E> task) throws SQLException, E {
        try (Connection connection = getConnection()) {
            if (isolationLevel != 0) {
                connection.setTransactionIsolation(isolationLevel);
            }
            connection.setAutoCommit(false);
            try {
                T result = task.run(connection);
                connection.commit();
                return result;
            } catch (Throwable failure) {
                rollbackQuietly(connection, failure);
                throw failure;
            }
        }
    }

    /** Commits when {@code task} returns a non-null result, or rolls back cleanly when it returns {@code null}. */
    public static <T, E extends Exception> T inOptionalTransaction(TransactionTask<T, E> task) throws SQLException, E {
        try (Connection connection = getConnection()) {
            connection.setAutoCommit(false);
            try {
                T result = task.run(connection);
                if (result == null) {
                    connection.rollback();
                } else {
                    connection.commit();
                }
                return result;
            } catch (Throwable failure) {
                rollbackQuietly(connection, failure);
                throw failure;
            }
        }
    }

    public static <E extends Exception> void runTransaction(VoidTransactionTask<E> task) throws SQLException, E {
        inTransaction(connection -> {
            task.run(connection);
            return null;
        });
    }

    public static void rollbackQuietly(Connection connection, Throwable failure) {
        if (connection == null) {
            return;
        }
        try {
            connection.rollback();
        } catch (SQLException rollback) {
            failure.addSuppressed(rollback);
        }
    }

    public static void rollbackSavepointQuietly(Connection connection, Savepoint savepoint, Throwable failure) {
        if (connection == null || savepoint == null) {
            return;
        }
        try {
            connection.rollback(savepoint);
        } catch (SQLException rollback) {
            failure.addSuppressed(rollback);
        }
    }

    public static void rollbackAndReleaseSavepoint(Connection connection, Savepoint savepoint, Throwable failure) {
        rollbackSavepointQuietly(connection, savepoint, failure);
        if (connection != null && savepoint != null) {
            try {
                connection.releaseSavepoint(savepoint);
            } catch (SQLException release) {
                failure.addSuppressed(release);
            }
        }
    }

    public static void requireTransaction(Connection connection) throws SQLException {
        if (connection.getAutoCommit()) {
            throw new IllegalStateException("Explicit transaction required");
        }
    }

    public static void check() throws SQLException {
        try (Connection connection = getConnection();
            Statement statement = connection.createStatement();
            ResultSet result = statement.executeQuery("SELECT DATABASE(), VERSION(), CURRENT_USER(), @@port")) {
            result.next();
            if (!DATABASE_NAME.equals(result.getString(1))) {
                throw new SQLException("The selected database must be " + DATABASE_NAME);
            }
            System.out.println("DB OK: " + result.getString(1) + " MySQL " + result.getString(2) + " as " + result.getString(3) + " on port " + result.getInt(4));
        }
    }
}
