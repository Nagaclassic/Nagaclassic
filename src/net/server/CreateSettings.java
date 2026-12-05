package net.server;

import constants.ServerConstants;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.Console;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import provider.MapleDataProviderFactory;
import provider.wz.WzImporter;

/**
 * MooppleDev settings creator, adapted to Classic World and read-only WZ import.
 * @author kevintjuh93
 * @author NagasakiGG
 */
public final class CreateSettings {

    private CreateSettings() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && (args[0].equals("--help") || args[0].equals("-h"))) {
            help();
            return;
        }
        Options options = Options.parse(args);
        Path settingsFile = options.output.resolve("server.properties");
        Properties settings = new Properties();
        try (InputStream input = CreateSettings.class.getResourceAsStream("/server-config/server.properties")) {
            if (input == null) {
                throw new IOException("Missing packaged server.properties; rebuild the JAR");
            }
            settings.load(input);
        }
        boolean existing = Files.exists(settingsFile);
        if (existing) {
            if (!Files.isRegularFile(settingsFile)) {
                throw new IOException("Settings path is not a readable file: " + settingsFile);
            }
            // Validate the actual file, not values silently filled from the defaults.
            settings.clear();
            try (InputStream input = Files.newInputStream(settingsFile)) {
                settings.load(input);
            }
        }
        for (Map.Entry<String, String> option : options.settings.entrySet()) {
            if (existing && !option.getValue().equals(settings.getProperty(option.getKey()))) {
                throw new IOException("Existing settings are preserved; edit " + settingsFile + " to change " + option.getKey());
            }
            settings.setProperty(option.getKey(), option.getValue());
        }
        Prompt prompt = new Prompt();
        if (options.source == null) {
            options.source = Paths.get(unquote(prompt.read("Please select your MapleStory folder (e.g., C:\\Nexon\\MapleStory)", null)));
            if (!existing) {
                ask(prompt, settings, "host", "Server host (Classic supports 127.0.0.1)", ServerConstants.DEFAULT_HOST);
                ask(prompt, settings, "db_url", "Database URL", ServerConstants.DEFAULT_DB_URL);
                ask(prompt, settings, "db_user", "Database user", ServerConstants.DEFAULT_DB_USER);
                ask(prompt, settings, "db_pass", "Database password", ServerConstants.DEFAULT_DB_PASS);
                ask(prompt, settings, "version", "Client version", Integer.toString(ServerConstants.DEFAULT_VERSION));
                ask(prompt, settings, "locale", "Client locale", Integer.toString(ServerConstants.DEFAULT_LOCALE));
                ask(prompt, settings, "worlds", "World count (Classic supports one world)", "1");
                ask(prompt, settings, "worldname0", "World name", "Local");
                ask(prompt, settings, "channels0", "Channel count (1-5)", Integer.toString(ServerConstants.DEFAULT_CHANNELS));
                ask(prompt, settings, "flag0", "World flag (0 none, 1 event, 2 new, 3 hot)", "0");
                ask(prompt, settings, "servermessage0", "Server message", "");
                ask(prompt, settings, "eventmessage0", "Event message", "");
                ask(prompt, settings, "whyamirecommended0", "Recommendation message (leave empty; unsupported)", "");
                ask(prompt, settings, "exprate0", "Experience rate", "1");
                ask(prompt, settings, "droprate0", "Drop rate (Classic currently supports 1)", "1");
                ask(prompt, settings, "mesorate0", "Meso rate (Classic currently supports 1)", "1");
                ask(prompt, settings, "bossdroprate0", "Boss drop rate (Classic currently supports 1)", "1");
                ask(prompt, settings, "gmserver", "GM-only server (Classic currently supports false)", "false");
                ask(prompt, settings, "java.heap.mb", "Java heap size in MB", "1024");
            }
            options.platform = prompt.read("Launcher platform (windows/linux)", options.platform);
        }
        if (!options.platform.equals("windows") && !options.platform.equals("linux")) {
            throw new IOException("Platform must be windows or linux");
        }
        if (!Files.isDirectory(options.source)) {
            throw new IOException("MapleStory folder is missing: " + options.source);
        }
        WzImporter.Result imported = null;
        MapleDataProviderFactory.ValidationSummary directSummary = null;
        if (options.data != null) {
            String data = options.data.toAbsolutePath().normalize().toString().replace('\\', '/');
            if (existing && !options.data.toAbsolutePath().normalize().equals(options.output.resolve(settings.getProperty("wzpath", "data/classic-xml")).toAbsolutePath().normalize())) {
                throw new IOException("--data-dir differs from preserved server.properties wzpath");
            }
            settings.setProperty("wzpath", data);
        } else {
            directSummary = MapleDataProviderFactory.validateWzSource(options.source);
            String wzSetting = formatWzPath(options.output, directSummary.resolvedRoot);
            if (!existing) {
                settings.setProperty("wzpath", wzSetting);
            }
        }
        ServerConstants.validate(settings);
        int heap = Integer.parseInt(settings.getProperty("java.heap.mb", "1024"));
        if (heap < 128 || heap > 32768) {
            throw new IOException("Java heap size must be 128..32768 MB");
        }
        Map<String, byte[]> resources = new LinkedHashMap<>();
        String opcodeSet = settings.getProperty("opcodes", "client-20261118").trim();
        resources.put("config/opcodes/" + opcodeSet + "/recv.properties", resource("/opcodes/" + opcodeSet + "/recv.properties"));
        resources.put("config/opcodes/" + opcodeSet + "/send.properties", resource("/opcodes/" + opcodeSet + "/send.properties"));
        String activeWzPath = settings.getProperty("wzpath", ServerConstants.DEFAULT_WZ_PATH);
        String launcher = options.platform.equals("windows") ? "launch_server.bat" : "launch_server.sh";
        resources.put(launcher, launcher(options.platform, heap, activeWzPath).getBytes(StandardCharsets.UTF_8));
        for (String name : resources.keySet()) {
            Path target = options.output.resolve(name);
            if (Files.exists(target) && (!Files.isRegularFile(target) || !Files.isReadable(target))) {
                throw new IOException("Existing setup file is not readable: " + target);
            }
        }
        if (options.data != null) {
            Path data = options.output.resolve(activeWzPath).normalize();
            imported = WzImporter.importData(options.source, data, System.out::println);
        }
        Files.createDirectories(options.output);
        if (!existing) {
            try (OutputStream output = Files.newOutputStream(settingsFile, StandardOpenOption.CREATE_NEW)) {
                settings.store(output, "MoopleEurope settings - kevintjuh93; Classic adaptation NagasakiGG");
            }
        }
        int created = existing ? 0 : 1;
        for (Map.Entry<String, byte[]> resource : resources.entrySet()) {
            Path target = options.output.resolve(resource.getKey());
            Files.createDirectories(target.getParent());
            try {
                Files.write(target, resource.getValue(), StandardOpenOption.CREATE_NEW);
                created++;
            } catch (FileAlreadyExistsException preserved) {
                /* Existing operator settings are retained. */
            }
        }
        if (imported != null) {
            System.out.println("NagaClassic setup ready: " + imported.archives + " WZ archives, " + imported.images + " IMG files.");
            System.out.println("Server data: " + imported.output + (imported.reused ? " (verified existing export)" : ""));
            if (imported.backup != null) {
                System.out.println("Previous data backup: " + imported.backup);
            }
            System.out.println("Graphics/audio payloads omitted: " + imported.omittedMedia);
            if (!imported.unsupportedPacks.isEmpty()) {
                System.out.println("Separate .ms packs were not imported: " + String.join(", ", imported.unsupportedPacks));
            }
        } else {
            System.out.println("NagaClassic setup ready (" + (directSummary.directWz ? "direct WZ" : "XML") + "): "
                    + directSummary.resolvedRoot + " (" + directSummary.archives + " archives, " + directSummary.images + " IMG entries).");
        }
        System.out.println("Created " + created + " files in " + options.output + "; existing settings and launchers preserved.");
        System.out.println("Configure the database with setup_database, then start " + launcher + " from the project directory.");
    }

    private static String formatWzPath(Path projectRoot, Path resolvedRoot) {
        Path base = projectRoot.toAbsolutePath().normalize();
        Path target = resolvedRoot.toAbsolutePath().normalize();
        Path chosen = target.startsWith(base) ? base.relativize(target) : target;
        String formatted = chosen.toString().replace('\\', '/');
        return formatted.isEmpty() ? "." : formatted;
    }

    private static void ask(Prompt prompt, Properties settings, String key, String label, String fallback) throws IOException {
        settings.setProperty(key, prompt.read(label, settings.getProperty(key, fallback)));
    }

    private static String unquote(String value) {
        return value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"") ? value.substring(1, value.length() - 1) : value;
    }

    private static byte[] resource(String name) throws IOException {
        try (InputStream input = CreateSettings.class.getResourceAsStream(name)) {
            if (input == null) {
                throw new IOException("Missing packaged default: " + name);
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    /**
     * MoopleEurope-style launcher: fixed heap and -Dwzpath, plus the Classic JDK 8 / secret-config
     * environment. Arguments pass through, e.g. "server login".
     */
    static String launcher(String platform, int heap, String wzpath) {
        if (platform.equals("windows")) {
            return "@echo off\r\n@title NagaClassic\r\nsetlocal DisableDelayedExpansion\r\ncd /d \"%~dp0\" || exit /b 1\r\n"
                    + "call tools\\java-env.bat || exit /b 1\r\n"
                    + "\"%MSCW_JAVA%\" -cp \"dist\\*;lib\\*\" -Xmx" + heap + "m \"-Dwzpath=" + wzpath + "\" net.server.Server %*\r\n"
                    + "exit /b %ERRORLEVEL%\r\n";
        }
        return "#!/bin/sh\nset -eu\ncd \"$(CDPATH= cd -- \"$(dirname -- \"$0\")\" && pwd)\"\n. ./tools/java-env.sh\n"
                + "exec \"$MSCW_JAVA\" -cp \"dist/*:lib/*\" -Xmx" + heap + "m \"-Dwzpath=" + wzpath + "\" net.server.Server \"$@\"\n";
    }

    private static final class Prompt {

        final Console console = System.console();
        final BufferedReader input = new BufferedReader(new InputStreamReader(System.in));

        String read(String label, String fallback) throws IOException {
            String question = label + (fallback == null ? "" : " [" + fallback + "]") + ": ";
            while (true) {
                String value;
                if (console != null) {
                    value = console.readLine("%s", question);
                } else {
                    System.out.print(question);
                    System.out.flush();
                    value = input.readLine();
                }
                if (value == null) {
                    throw new IOException("Setup cancelled: end of input");
                }
                value = value.trim();
                if (!value.isEmpty()) {
                    return value;
                }
                if (fallback != null) {
                    return fallback;
                }
                System.out.println("Please enter a MapleStory folder path.");
            }
        }
    }

    private static final class Options {

        Path source, data;

        Path output = Paths.get(".").toAbsolutePath().normalize();

        String platform = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win") ? "windows" : "linux";

        Map<String, String> settings = new LinkedHashMap<>();

        static Options parse(String[] args) {
            Options result = new Options();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (int index = 0; index < args.length; index += 2) {
                String key = args[index];
                if (index + 1 >= args.length || !seen.add(key) || args[index + 1].trim().isEmpty()) {
                    throw new IllegalArgumentException("Each option needs one nonempty value; see --help");
                }
                String value = args[index + 1];
                if (key.equals("--wz-dir")) {
                    result.source = Paths.get(value);
                } else if (key.equals("--data-dir")) {
                    result.data = Paths.get(value);
                } else if (key.equals("--output-dir")) {
                    result.output = Paths.get(value).toAbsolutePath().normalize();
                } else if (key.equals("--platform")) {
                    result.platform = value;
                } else if (key.equals("--host")) {
                    result.settings.put("host", value);
                } else if (key.equals("--version")) {
                    result.settings.put("version", value);
                } else if (key.equals("--locale")) {
                    result.settings.put("locale", value);
                } else if (key.equals("--world-name")) {
                    result.settings.put("worldname0", value);
                } else if (key.equals("--channels")) {
                    result.settings.put("channels0", value);
                } else if (key.equals("--heap")) {
                    result.settings.put("java.heap.mb", value);
                } else {
                    throw new IllegalArgumentException("Unknown option: " + key);
                }
            }
            return result;
        }
    }

    private static void help() {
        System.out.println("Usage: create_server [--wz-dir DIRECTORY] [--data-dir DIRECTORY] [--output-dir SETUP_ROOT]");
        System.out.println("Optional: --host ADDRESS --version NUMBER --locale NUMBER --world-name NAME --channels 1..5 --heap MB --platform windows|linux");
        System.out.println("Without --wz-dir, prompts for WZ and new server settings. With it, uses validated defaults without prompts.");
        System.out.println("Validates the WZ directory for direct reading (or exports XMLs when --data-dir is set), then creates server.properties, config/ and launch_server; existing files are preserved.");
    }
}
