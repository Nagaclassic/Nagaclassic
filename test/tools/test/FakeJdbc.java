// Credits: NagasakiGG
package tools.test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Savepoint;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Database fixture without a database: a scripted JDBC connection that records every statement with its
 * parameters and answers queries/updates from rules keyed by an SQL fragment (first match wins).
 */
final class FakeJdbc {

    final List<String> log = new ArrayList<>();
    private final Map<String, List<Object[]>> queries = new LinkedHashMap<>();
    /** Rules for one parameter value, checked before the general ones: fragment, value, rows. */
    private final List<Object[]> valueQueries = new ArrayList<>();
    private final Map<String, Integer> updates = new LinkedHashMap<>();

    FakeJdbc rows(String fragment, Object[]... rows) {
        List<Object[]> list = new ArrayList<>();
        for (Object[] row : rows) {
            list.add(row);
        }
        queries.put(fragment, list);
        return this;
    }

    /** As rows, only for statements with this number among their parameters. */
    FakeJdbc rowsFor(String fragment, long value, Object[]... rows) {
        valueQueries.add(new Object[] { fragment, value, java.util.Arrays.asList(rows) });
        return this;
    }

    private static boolean contains(Map<Integer, Object> parameters, long value) {
        for (Object parameter : parameters.values()) {
            if (parameter instanceof Number && ((Number) parameter).longValue() == value) {
                return true;
            }
        }
        return false;
    }

    FakeJdbc updates(String fragment, int count) {
        updates.put(fragment, count);
        return this;
    }

    Connection connection() {
        Connection[] self = new Connection[1];
        boolean[] autoCommit = { false };
        int[] isolation = { Connection.TRANSACTION_REPEATABLE_READ };
        self[0] = (Connection) Proxy.newProxyInstance(FakeJdbc.class.getClassLoader(), new Class<?>[] { Connection.class }, (proxy, method, args) -> {
            switch (method.getName()) {
                case "prepareStatement":
                    return statement(self[0], (String) args[0]);
                case "getAutoCommit":
                    return autoCommit[0];
                case "setAutoCommit":
                    autoCommit[0] = (Boolean) args[0];
                    return null;
                case "getTransactionIsolation":
                    return isolation[0];
                case "setTransactionIsolation":
                    isolation[0] = (Integer) args[0];
                    return null;
                case "setSavepoint":
                    log.add("SAVEPOINT");
                    return Proxy.newProxyInstance(FakeJdbc.class.getClassLoader(), new Class<?>[] { Savepoint.class }, (p, m, a) -> null);
                case "commit":
                case "rollback":
                case "releaseSavepoint":
                    log.add(method.getName().toUpperCase(java.util.Locale.ROOT));
                    return null;
                case "isValid":
                    return true;
                case "isClosed":
                    return false;
                default:
                    return defaultValue(method.getReturnType());
            }
        });
        return self[0];
    }

    @SuppressWarnings("unchecked")
    private PreparedStatement statement(Connection connection, String sql) {
        String text = sql.replaceAll("\\s+", " ").trim();
        Map<Integer, Object> parameters = new TreeMap<>();
        PreparedStatement[] self = new PreparedStatement[1];
        self[0] = (PreparedStatement) Proxy.newProxyInstance(FakeJdbc.class.getClassLoader(), new Class<?>[] { PreparedStatement.class }, (proxy, method, args) -> {
            String name = method.getName();
            if (name.startsWith("set") && args != null && args.length == 2 && args[0] instanceof Integer) {
                parameters.put((Integer) args[0], args[1]);
                return null;
            }
            switch (name) {
                case "executeUpdate": {
                    int count = 0;
                    for (Map.Entry<String, Integer> rule : updates.entrySet()) {
                        if (text.contains(rule.getKey())) {
                            count = rule.getValue();
                            break;
                        }
                    }
                    log.add("UPDATE " + text + " " + parameters.values() + " -> " + count);
                    return count;
                }
                case "executeQuery": {
                    List<Object[]> rows = new ArrayList<>();
                    boolean found = false;
                    for (Object[] rule : valueQueries) {
                        if (!found && text.contains((String) rule[0]) && contains(parameters, (Long) rule[1])) {
                            rows = (List<Object[]>) rule[2];
                            found = true;
                        }
                    }
                    for (Map.Entry<String, List<Object[]>> rule : queries.entrySet()) {
                        if (!found && text.contains(rule.getKey())) {
                            rows = rule.getValue();
                            break;
                        }
                    }
                    log.add("QUERY " + text + " " + parameters.values() + " -> " + rows.size() + " row(s)");
                    return resultSet(self[0], rows, columnIndices(text));
                }
                case "getGeneratedKeys":
                    return resultSet(self[0], java.util.Collections.singletonList(new Object[] { 77L }), java.util.Collections.emptyMap());
                case "getConnection":
                    return connection;
                default:
                    return defaultValue(method.getReturnType());
            }
        });
        return self[0];
    }

    private static Map<String, Integer> columnIndices(String sql) {
        String lower = sql.toLowerCase(java.util.Locale.ROOT);
        int select = lower.indexOf("select ");
        int from = lower.indexOf(" from ", select + 7);
        if (select < 0 || from < 0) {
            return java.util.Collections.emptyMap();
        }
        Map<String, Integer> indices = new LinkedHashMap<>();
        String[] parts = sql.substring(select + 7, from).split(",");
        for (int i = 0; i < parts.length; i++) {
            String item = parts[i].trim();
            int as = item.toLowerCase(java.util.Locale.ROOT).lastIndexOf(" as ");
            String label = as >= 0 ? item.substring(as + 4).trim() : item;
            int dot = label.lastIndexOf('.');
            if (dot >= 0) {
                label = label.substring(dot + 1);
            }
            label = label.replace("`", "").trim();
            indices.put(label.toLowerCase(java.util.Locale.ROOT), i + 1);
        }
        return indices;
    }

    private static ResultSet resultSet(PreparedStatement statement, List<Object[]> rows, Map<String, Integer> columns) {
        int[] index = { -1 };
        boolean[] wasNull = { false };
        return (ResultSet) Proxy.newProxyInstance(FakeJdbc.class.getClassLoader(), new Class<?>[] { ResultSet.class }, (proxy, method, args) -> {
            switch (method.getName()) {
                case "next":
                    return ++index[0] < rows.size();
                case "getStatement":
                    return statement;
                case "wasNull":
                    return wasNull[0];
                case "getLong":
                case "getInt":
                case "getString":
                case "getBoolean":
                case "getTimestamp": {
                    int col = args[0] instanceof Integer ? (Integer) args[0]
                            : columns.getOrDefault(args[0].toString().toLowerCase(java.util.Locale.ROOT), -1);
                    Object value = rows.get(index[0])[col - 1];
                    wasNull[0] = value == null;
                    if (value == null) {
                        return defaultValue(method.getReturnType());
                    }
                    if (method.getName().equals("getTimestamp")) {
                        return (java.sql.Timestamp) value;
                    }
                    if (method.getName().equals("getString")) {
                        return value.toString();
                    }
                    if (method.getName().equals("getBoolean")) {
                        return (Boolean) value;
                    }
                    long number = ((Number) value).longValue();
                    return method.getName().equals("getInt") ? (Object) (int) number : (Object) number;
                }
                default:
                    return defaultValue(method.getReturnType());
            }
        });
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        return null;
    }
}
