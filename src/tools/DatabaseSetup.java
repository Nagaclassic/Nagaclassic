// Credits: NagasakiGG
package tools;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Imports the empty schema using an existing MySQL installation and credentials.
 */
public final class DatabaseSetup {

    private final Path mysql;
    private final Path secrets;

    private DatabaseSetup(Path mysql, Path secrets) {
        this.mysql = mysql;
        this.secrets = secrets;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            throw new IllegalArgumentException("Usage: DatabaseSetup PATH_TO_MYSQL_CLIENT");
        }
        Path mysql = Paths.get(args[0]).toAbsolutePath();
        if (!Files.isRegularFile(mysql)) {
            throw new IOException("MySQL client is unavailable");
        }
        Path admin = DatabaseConnection.getPrivatePath("mysql-admin.cnf").toAbsolutePath();
        new DatabaseSetup(mysql, admin.getParent()).setup();
    }

    private void setup() throws Exception {
        Path admin = secrets.resolve("mysql-admin.cnf");
        Path database = secrets.resolve("database.properties");
        if (!Files.isRegularFile(admin) || !Files.isRegularFile(database)) {
            throw new IOException("Provide mysql-admin.cnf and database.properties in the private configuration directory before setup: " + secrets);
        }
        String schema = new String(Files.readAllBytes(Paths.get("sql/nagaclassic_mscw.sql")), StandardCharsets.UTF_8);
        String count = execute(admin, "SELECT (SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA='"
                + DatabaseConnection.DATABASE_NAME + "') + (SELECT COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA='"
                + DatabaseConnection.DATABASE_NAME + "') + (SELECT COUNT(*) FROM information_schema.EVENTS WHERE EVENT_SCHEMA='"
                + DatabaseConnection.DATABASE_NAME + "');", "check empty schema").trim();
        if (!count.equals("0")) {
            throw new IOException("Database " + DatabaseConnection.DATABASE_NAME
                    + " is not empty. Setup does not overwrite existing databases; use an explicit migration instead.");
        }
        execute(admin, schema, "import nagaclassic_mscw.sql");
        DatabaseConnection.check();
        System.out.println("Database schema imported. Existing MySQL accounts and credentials were preserved.");
    }

    private String execute(Path defaults, String sql, String operation) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(mysql.toString());
        command.add("--defaults-extra-file=" + defaults);
        Collections.addAll(command, "--connect-timeout=5", "--batch", "--skip-column-names");
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        try (OutputStream input = process.getOutputStream()) {
            input.write(sql.getBytes(StandardCharsets.UTF_8));
        }
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        try (InputStream output = process.getInputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = output.read(buffer)) != -1) {
                if (result.size() < 65536) {
                    result.write(buffer, 0, Math.min(count, 65536 - result.size()));
                }
            }
        }
        int status = process.waitFor();
        // Do not echo administrator configuration or server error text into setup output.
        if (status != 0) {
            throw new IOException("MySQL failed during " + operation + " (exit " + status + "); verify the private administrator configuration and server log");
        }
        return new String(result.toByteArray(), StandardCharsets.UTF_8);
    }

}
