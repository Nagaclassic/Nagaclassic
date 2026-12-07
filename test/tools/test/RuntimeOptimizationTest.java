// Credits: NagasakiGG
package tools.test;

import constants.ServerConstants;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import tools.DatabaseConnection;

/**
 * Verifies HikariCP connection pooling and pool configuration validation in {@link DatabaseConnection}.
 */
public final class RuntimeOptimizationTest {

    private static int checks;

    private RuntimeOptimizationTest() {
    }

    public static void main(String[] args) throws Exception {
        testPoolPropertyValidation();
        testHikariPoolReuseResetAndClose();
        System.out.println("RuntimeOptimizationTest PASSED (" + checks + " checks)");
    }

    private static void testPoolPropertyValidation() throws Exception {
        for (String[] invalid : new String[][] {
                { "db.pool.max.size", "0" },
                { "db.pool.max.size", "65" },
                { "db.pool.min.idle", "17" },
                { "db.pool.connection.timeout.ms", "200" },
                { "db.pool.idle.timeout.ms", "9999" },
                { "db.pool.max.lifetime.ms", "29999" }
        }) {
            Properties values = new Properties();
            values.setProperty(invalid[0], invalid[1]);
            boolean rejected = false;
            try {
                ServerConstants.validate(values);
            } catch (IOException expected) {
                rejected = true;
            }
            check(rejected, "rejected invalid " + invalid[0] + "=" + invalid[1]);
        }
    }

    private static void testHikariPoolReuseResetAndClose() throws Exception {
        final String prefix = "jdbc:nagahikari://";
        final AtomicInteger connectCount = new AtomicInteger();
        final List<PhysicalState> physicals = new ArrayList<>();

        Driver mockDriver = new Driver() {
            @Override
            public Connection connect(String url, Properties info) {
                if (url == null || !url.startsWith(prefix)) {
                    return null;
                }
                connectCount.incrementAndGet();
                PhysicalState state = new PhysicalState();
                physicals.add(state);
                state.proxy = (Connection) Proxy.newProxyInstance(
                        RuntimeOptimizationTest.class.getClassLoader(),
                        new Class<?>[] { Connection.class },
                        (proxy, method, args) -> {
                            switch (method.getName()) {
                                case "getAutoCommit":
                                    return state.autoCommit;
                                case "setAutoCommit":
                                    state.autoCommit = (Boolean) args[0];
                                    return null;
                                case "getTransactionIsolation":
                                    return state.isolation;
                                case "setTransactionIsolation":
                                    state.isolation = (Integer) args[0];
                                    return null;
                                case "isReadOnly":
                                    return state.readOnly;
                                case "setReadOnly":
                                    state.readOnly = (Boolean) args[0];
                                    return null;
                                case "getNetworkTimeout":
                                    return 0;
                                case "setNetworkTimeout":
                                    return null;
                                case "commit":
                                    state.commits++;
                                    return null;
                                case "rollback":
                                    state.rollbacks++;
                                    return null;
                                case "clearWarnings":
                                    return null;
                                case "isClosed":
                                    return state.physicallyClosed;
                                case "isValid":
                                    return !state.physicallyClosed && state.valid;
                                case "close":
                                    state.physicallyClosed = true;
                                    return null;
                                default:
                                    return null;
                            }
                        });
                return state.proxy;
            }

            @Override
            public boolean acceptsURL(String url) {
                return url != null && url.startsWith(prefix);
            }

            @Override
            public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
                return new DriverPropertyInfo[0];
            }

            @Override
            public int getMajorVersion() {
                return 1;
            }

            @Override
            public int getMinorVersion() {
                return 0;
            }

            @Override
            public boolean jdbcCompliant() {
                return false;
            }

            @Override
            public Logger getParentLogger() throws SQLFeatureNotSupportedException {
                throw new SQLFeatureNotSupportedException();
            }
        };

        DriverManager.registerDriver(mockDriver);
        Path propsFile = Files.createTempFile("msc-hikari-test-", ".properties");
        try {
            Properties props = new Properties();
            props.setProperty("db_url", prefix + "local");
            props.setProperty("db_user", "pooltest");
            props.setProperty("db_pass", "secret");
            props.setProperty("db.pool.max.size", "4");
            props.setProperty("db.pool.min.idle", "1");
            props.setProperty("db.pool.connection.timeout.ms", "2000");
            props.setProperty("db.pool.idle.timeout.ms", "60000");
            props.setProperty("db.pool.max.lifetime.ms", "120000");
            try (OutputStream out = Files.newOutputStream(propsFile)) {
                props.store(out, "HikariCP pool test");
            }
            System.setProperty("server.properties", propsFile.toString());

            Connection first = DatabaseConnection.getConnection();
            check(first.getClass().getName().startsWith("com.zaxxer.hikari.pool."), "connection is backed by HikariCP");
            check(ServerConstants.DB_POOL_MAX_SIZE == 4 && ServerConstants.DB_POOL_MIN_IDLE == 1, "pool settings loaded from server.properties");
            check(connectCount.get() == 1, "initial borrow opens 1 physical connection");
            first.setAutoCommit(false);
            first.close();
            check(first.isClosed(), "handle reports closed after close()");
            boolean threwAfterClose = false;
            try {
                first.setAutoCommit(true);
            } catch (SQLException expected) {
                threwAfterClose = true;
            }
            check(threwAfterClose, "closed Hikari handle rejects subsequent operations");
            check(!physicals.get(0).physicallyClosed, "physical connection stays open in Hikari pool");
            check(physicals.get(0).autoCommit, "autoCommit is restored on pool return");

            String ans = DatabaseConnection.inTransaction(Connection.TRANSACTION_READ_COMMITTED, c -> {
                check(c.getTransactionIsolation() == Connection.TRANSACTION_READ_COMMITTED, "isolation level applied inside transaction");
                return "ok";
            });
            check("ok".equals(ans), "inTransaction returns task result");
            check(connectCount.get() == 1, "Hikari pool reused connection across transaction");
            check(physicals.get(0).isolation == Connection.TRANSACTION_REPEATABLE_READ, "isolation level restored after transaction");
            check(physicals.get(0).commits == 1, "transaction committed cleanly");

            DatabaseConnection.closePool();
            check(physicals.get(0).physicallyClosed, "closePool shuts down HikariDataSource and closes physical connections");
        } finally {
            DatabaseConnection.closePool();
            DriverManager.deregisterDriver(mockDriver);
            Files.deleteIfExists(propsFile);
        }
    }

    private static void check(boolean condition, String label) {
        if (!condition) {
            throw new AssertionError("Failed: " + label);
        }
        checks++;
    }

    private static final class PhysicalState {
        Connection proxy;
        boolean autoCommit = true;
        int isolation = Connection.TRANSACTION_REPEATABLE_READ;
        boolean readOnly;
        int commits;
        int rollbacks;
        boolean valid = true;
        boolean physicallyClosed;
    }
}
