// Credits: NagasakiGG
package provider.wz;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * export_wz.bat: exports the client's WZ archives (read-only) to the server data directory
 * (default data/classic-xml, the wzpath of server.properties) with WzImporter, which writes
 * import-manifest.xml (source, date, SHA-256 of every archive and exported image). The previous data
 * directory is moved to a time-stamped folder in the backup directory outside the project.
 *
 * Usage: WzExport CLIENT_DIR [OUTPUT_DIR] [BACKUP_DIR]
 */
public final class WzExport {

    private WzExport() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 1 || args.length > 3) {
            System.err.println("Usage: WzExport CLIENT_DIR [OUTPUT_DIR] [BACKUP_DIR]");
            System.exit(2);
        }
        Path client = Paths.get(args[0]);
        Path output = Paths.get(args.length > 1 ? args[1] : "data/classic-xml").toAbsolutePath().normalize();
        Path backupRoot = args.length > 2 && !args[2].isEmpty() ? Paths.get(args[2]).toAbsolutePath().normalize() : null;
        Path project = Paths.get("").toAbsolutePath().normalize();
        if (backupRoot != null && backupRoot.startsWith(project)) {
            throw new IOException("The backup directory must be outside the project: " + backupRoot);
        }
        WzImporter.Result result = WzImporter.importData(client, output, System.out::println);
        System.out.println((result.reused ? "Unchanged, reused " : "Exported ") + result.images + " images from " + result.archives
                           + " archives of " + result.source + " to " + result.output);
        if (!result.unsupportedPacks.isEmpty()) {
            System.out.println("Not exported (.ms outside Data/Packs): " + result.unsupportedPacks);
        }
        if (result.backup != null) {
            if (backupRoot == null) {
                System.out.println("Previous data kept at " + result.backup);
            } else {
                Files.createDirectories(backupRoot);
                Path target = backupRoot.resolve(output.getFileName() + "-" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()));
                Files.move(result.backup, target);
                System.out.println("Previous data moved to " + target);
            }
        }
    }
}
