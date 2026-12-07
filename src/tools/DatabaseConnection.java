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

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import constants.ServerConstants;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.util.Objects;
import java.util.Properties;

/**
 * Shared JDBC access backed by HikariCP connection pooling. Callers own and close their connections.
 */
public final class DatabaseConnection {

    public static final String DATABASE_NAME = "nagaclassic_mscw";
    public static final int RETURN_GENERATED_KEYS = Statement.RETURN_GENERATED_KEYS;
    private static final Object POOL_LOCK = new Object();
    private static volatile boolean driverLoaded;
    private static volatile HikariDataSource dataSource;
    private static volatile ResolvedConfig cachedConfig;

    private DatabaseConnection() {
    }

    private static final class ResolvedConfig {
        final String sourceKey;
        final String url;
        final String user;
        final String password;
        final int maxPoolSize;
        final int minIdle;
        final long connectionTimeoutMs;
        final long idleTimeoutMs;
        final long maxLifetimeMs;

        ResolvedConfig(
                String sourceKey,
                String url,
                String user,
                String password,
                int maxPoolSize,
                int minIdle,
                long connectionTimeoutMs,
                long idleTimeoutMs,
                long maxLifetimeMs) {
            this.sourceKey = sourceKey;
            this.url = url;
            this.user = user;
            this.password = password;
            this.maxPoolSize = maxPoolSize;
            this.minIdle = minIdle;
            this.connectionTimeoutMs = connectionTimeoutMs;
            this.idleTimeoutMs = idleTimeoutMs;
            this.maxLifetimeMs = maxLifetimeMs;
        }

        boolean samePoolSettings(ResolvedConfig other) {
            return other != null
                    && Objects.equals(url, other.url)
                    && Objects.equals(user, other.user)
                    && Objects.equals(password, other.password)
                    && maxPoolSize == other.maxPoolSize
                    && minIdle == other.minIdle
                    && connectionTimeoutMs == other.connectionTimeoutMs
                    && idleTimeoutMs == other.idleTimeoutMs
                    && maxLifetimeMs == other.maxLifetimeMs;
        }
    }

    public static Connection getConnection() throws SQLException {
        return getPool().getConnection();
    }

    private static HikariDataSource getPool() throws SQLException {
        String sourceKey = configSourceKey();
        HikariDataSource currentPool = dataSource;
        ResolvedConfig currentConfig = cachedConfig;
        if (currentPool != null && !currentPool.isClosed()
                && currentConfig != null && currentConfig.sourceKey.equals(sourceKey)) {
            return currentPool;
        }
        synchronized (POOL_LOCK) {
            sourceKey = configSourceKey();
            currentPool = dataSource;
            currentConfig = cachedConfig;
            if (currentPool != null && !currentPool.isClosed()
                    && currentConfig != null && currentConfig.sourceKey.equals(sourceKey)) {
                return currentPool;
            }
            ResolvedConfig resolved = resolveConfig(sourceKey);
            if (currentPool != null && !currentPool.isClosed() && resolved.samePoolSettings(currentConfig)) {
                cachedConfig = resolved;
                return currentPool;
            }
            if (currentPool != null) {
                currentPool.close();
            }
            HikariConfig config = new HikariConfig();
            config.setPoolName("nagaclassic-pool");
            config.setJdbcUrl(resolved.url);
            config.setUsername(resolved.user);
            config.setPassword(resolved.password);
            config.setMaximumPoolSize(resolved.maxPoolSize);
            config.setMinimumIdle(resolved.minIdle);
            config.setConnectionTimeout(resolved.connectionTimeoutMs);
            config.setIdleTimeout(resolved.idleTimeoutMs);
            config.setMaxLifetime(resolved.maxLifetimeMs);
            config.setAutoCommit(true);
            HikariDataSource created = new HikariDataSource(config);
            cachedConfig = resolved;
            dataSource = created;
            return created;
        }
    }

    private static ResolvedConfig resolveConfig(String sourceKey) throws SQLException {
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
            return new ResolvedConfig(
                    sourceKey,
                    url,
                    user,
                    password == null ? "" : password,
                    ServerConstants.DB_POOL_MAX_SIZE,
                    Math.min(ServerConstants.DB_POOL_MIN_IDLE, ServerConstants.DB_POOL_MAX_SIZE),
                    ServerConstants.DB_POOL_CONNECTION_TIMEOUT_MS,
                    ServerConstants.DB_POOL_IDLE_TIMEOUT_MS,
                    ServerConstants.DB_POOL_MAX_LIFETIME_MS);
        } catch (IOException | ClassNotFoundException failure) {
            throw new SQLException("Cannot load the database configuration or JDBC driver", failure);
        }
    }

    private static String configSourceKey() {
        return Objects.toString(System.getProperty("server.properties"), "")
                + "|" + Objects.toString(System.getenv("MSCWP_SECRET_CONFIG_DIR"), "")
                + "|" + Objects.toString(ServerConstants.DB_URL, "")
                + "|" + Objects.toString(ServerConstants.DB_USER, "")
                + "|" + Objects.toString(ServerConstants.DB_PASS, "")
                + "|" + ServerConstants.DB_POOL_MAX_SIZE
                + "|" + ServerConstants.DB_POOL_MIN_IDLE
                + "|" + ServerConstants.DB_POOL_CONNECTION_TIMEOUT_MS
                + "|" + ServerConstants.DB_POOL_IDLE_TIMEOUT_MS
                + "|" + ServerConstants.DB_POOL_MAX_LIFETIME_MS;
    }

    /** Closes the active HikariCP connection pool. */
    public static void closePool() {
        synchronized (POOL_LOCK) {
            HikariDataSource pool = dataSource;
            dataSource = null;
            cachedConfig = null;
            if (pool != null) {
                pool.close();
            }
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
