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
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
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
import java.util.Deque;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shared JDBC access with cached configuration and bounded idle connection pooling.
 * Callers still own and close their returned {@link Connection} instances.
 */
public final class DatabaseConnection {

    public static final String DATABASE_NAME = "nagaclassic_mscw";
    public static final int RETURN_GENERATED_KEYS = Statement.RETURN_GENERATED_KEYS;
    private static final int MAX_IDLE_CONNECTIONS = 16;
    private static final Deque<Connection> IDLE_POOL = new ConcurrentLinkedDeque<>();
    private static final Object CONFIG_LOCK = new Object();
    private static volatile boolean driverLoaded;
    private static volatile boolean shuttingDown;
    private static volatile ResolvedConfig cachedConfig;

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            shuttingDown = true;
            closePool();
        }, "db-pool-shutdown"));
    }

    private DatabaseConnection() {
    }

    private static final class ResolvedConfig {
        final String sourceKey;
        final String url;
        final String user;
        final String password;

        ResolvedConfig(String sourceKey, String url, String user, String password) {
            this.sourceKey = sourceKey;
            this.url = url;
            this.user = user;
            this.password = password;
        }

        boolean sameTarget(ResolvedConfig other) {
            return other != null
                    && Objects.equals(url, other.url)
                    && Objects.equals(user, other.user)
                    && Objects.equals(password, other.password);
        }
    }

    public static Connection getConnection() throws SQLException {
        ResolvedConfig config = resolveConfig();
        while (true) {
            Connection pooled = IDLE_POOL.pollFirst();
            if (pooled == null) {
                break;
            }
            if (isUsable(pooled)) {
                return wrapPooled(pooled, config);
            }
            closeQuietly(pooled);
        }
        Connection raw = DriverManager.getConnection(config.url, config.user, config.password);
        return wrapPooled(raw, config);
    }

    private static ResolvedConfig resolveConfig() throws SQLException {
        String sourceKey = configSourceKey();
        ResolvedConfig current = cachedConfig;
        if (current != null && current.sourceKey.equals(sourceKey)) {
            return current;
        }
        synchronized (CONFIG_LOCK) {
            sourceKey = configSourceKey();
            current = cachedConfig;
            if (current != null && current.sourceKey.equals(sourceKey)) {
                return current;
            }
            try {
                if (!driverLoaded) {
                    Class.forName("com.mysql.cj.jdbc.Driver");
                    driverLoaded = true;
                }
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
                ResolvedConfig resolved = new ResolvedConfig(sourceKey, url, user, password == null ? "" : password);
                if (current != null && !current.sameTarget(resolved)) {
                    drainPool();
                }
                cachedConfig = resolved;
                return resolved;
            } catch (IOException | ClassNotFoundException failure) {
                throw new SQLException("Cannot load the database configuration or JDBC driver", failure);
            }
        }
    }

    private static String configSourceKey() {
        return Objects.toString(System.getProperty("server.properties"), "")
                + "|" + Objects.toString(System.getenv("MSCWP_SECRET_CONFIG_DIR"), "")
                + "|" + Objects.toString(ServerConstants.DB_URL, "")
                + "|" + Objects.toString(ServerConstants.DB_USER, "")
                + "|" + Objects.toString(ServerConstants.DB_PASS, "");
    }

    private static Connection wrapPooled(Connection raw, ResolvedConfig config) {
        AtomicBoolean closed = new AtomicBoolean(false);
        int[] savedIsolation = new int[] { Integer.MIN_VALUE };
        boolean[] uncommittedTx = new boolean[] { false };
        return (Connection) Proxy.newProxyInstance(
                DatabaseConnection.class.getClassLoader(),
                new Class<?>[] { Connection.class },
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("equals".equals(name)) {
                        return args != null && args.length == 1 && proxy == args[0];
                    }
                    if ("hashCode".equals(name)) {
                        return System.identityHashCode(proxy);
                    }
                    if ("toString".equals(name)) {
                        return "PooledConnection(" + raw + ")";
                    }
                    if ("isClosed".equals(name)) {
                        return closed.get() || raw.isClosed();
                    }
                    if ("close".equals(name)) {
                        if (closed.compareAndSet(false, true)) {
                            releaseConnection(raw, config, uncommittedTx[0], savedIsolation[0]);
                        }
                        return null;
                    }
                    if (closed.get()) {
                        throw new SQLException("Connection is closed");
                    }
                    if ("setTransactionIsolation".equals(name) && args != null && args.length == 1
                            && args[0] instanceof Integer && savedIsolation[0] == Integer.MIN_VALUE) {
                        savedIsolation[0] = raw.getTransactionIsolation();
                    } else if ("setAutoCommit".equals(name) && args != null && args.length == 1 && args[0] instanceof Boolean) {
                        uncommittedTx[0] = !((Boolean) args[0]);
                    } else if ("commit".equals(name) || "rollback".equals(name) && (args == null || args.length == 0)) {
                        uncommittedTx[0] = false;
                    }
                    try {
                        return method.invoke(raw, args);
                    } catch (InvocationTargetException failure) {
                        throw failure.getTargetException();
                    }
                });
    }

    private static void releaseConnection(Connection raw, ResolvedConfig config, boolean uncommittedTx, int savedIsolation) {
        if (shuttingDown || !config.sameTarget(cachedConfig) || IDLE_POOL.size() >= MAX_IDLE_CONNECTIONS) {
            closeQuietly(raw);
            return;
        }
        try {
            if (raw.isClosed()) {
                return;
            }
            if (uncommittedTx) {
                raw.rollback();
            }
            if (uncommittedTx || !raw.getAutoCommit()) {
                raw.setAutoCommit(true);
            }
            if (savedIsolation != Integer.MIN_VALUE) {
                raw.setTransactionIsolation(savedIsolation);
            }
            raw.clearWarnings();
        } catch (SQLException ignored) {
            closeQuietly(raw);
            return;
        }
        if (shuttingDown || !config.sameTarget(cachedConfig) || IDLE_POOL.size() >= MAX_IDLE_CONNECTIONS) {
            closeQuietly(raw);
        } else {
            IDLE_POOL.offerFirst(raw);
        }
    }

    private static boolean isUsable(Connection connection) {
        try {
            return !connection.isClosed() && connection.isValid(1);
        } catch (SQLException ignored) {
            return false;
        }
    }

    private static void drainPool() {
        Connection pooled;
        while ((pooled = IDLE_POOL.pollFirst()) != null) {
            closeQuietly(pooled);
        }
    }

    /** Closes all idle pooled connections. */
    public static void closePool() {
        drainPool();
    }

    private static void closeQuietly(Connection connection) {
        try {
            connection.close();
        } catch (SQLException ignored) {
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
