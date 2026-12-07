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
package tools.test;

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
 * Verifies JDBC connection pooling and config caching in {@link DatabaseConnection}.
 */
public final class RuntimeOptimizationTest {

    private static int checks;

    private RuntimeOptimizationTest() {
    }

    public static void main(String[] args) throws Exception {
        testDatabasePoolReuseResetAndEviction();
        System.out.println("RuntimeOptimizationTest PASSED (" + checks + " checks)");
    }

    private static void testDatabasePoolReuseResetAndEviction() throws Exception {
        final String prefix = "jdbc:nagapool://";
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
        Path propsFile = Files.createTempFile("msc-dbpool-test-", ".properties");
        try {
            Properties props = new Properties();
            props.setProperty("db_url", prefix + "local");
            props.setProperty("db_user", "pooltest");
            props.setProperty("db_pass", "secret");
            try (OutputStream out = Files.newOutputStream(propsFile)) {
                props.store(out, "Database pool test");
            }
            System.setProperty("server.properties", propsFile.toString());

            Connection first = DatabaseConnection.getConnection();
            check(connectCount.get() == 1, "first borrow opens 1 physical connection");
            first.setAutoCommit(false);
            first.close();
            check(first.isClosed(), "handle reports closed after close()");
            boolean threwAfterClose = false;
            try {
                first.setAutoCommit(true);
            } catch (SQLException expected) {
                threwAfterClose = true;
            }
            check(threwAfterClose, "closed handle rejects subsequent JDBC operations");
            check(!physicals.get(0).physicallyClosed, "physical connection stays open in pool");
            check(physicals.get(0).autoCommit, "autoCommit is reset to true on pool return");
            check(physicals.get(0).rollbacks == 1, "uncommitted work is rolled back on pool return");

            String ans = DatabaseConnection.inTransaction(Connection.TRANSACTION_READ_COMMITTED, c -> {
                check(c.getTransactionIsolation() == Connection.TRANSACTION_READ_COMMITTED, "isolation level applied inside transaction");
                return "ok";
            });
            check("ok".equals(ans), "inTransaction returns task result");
            check(connectCount.get() == 1, "pooled connection was reused without reconnect");
            check(physicals.get(0).isolation == Connection.TRANSACTION_REPEATABLE_READ, "isolation level restored on pool return");
            check(physicals.get(0).autoCommit, "autoCommit restored after transaction");
            check(physicals.get(0).commits == 1, "transaction committed cleanly");

            physicals.get(0).valid = false;
            try (Connection third = DatabaseConnection.getConnection()) {
                check(connectCount.get() == 2, "invalid pooled connection is evicted and replaced");
                check(physicals.get(0).physicallyClosed, "evicted invalid physical connection is closed");
                check(!third.isClosed(), "replacement pooled handle is open");
            }

            DatabaseConnection.closePool();
            check(physicals.get(1).physicallyClosed, "closePool closes idle pooled connections");
        } finally {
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
        int commits;
        int rollbacks;
        boolean valid = true;
        boolean physicallyClosed;
    }
}
