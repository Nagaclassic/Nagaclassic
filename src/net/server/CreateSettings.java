package net.server;

import constants.ServerConstants;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.Console;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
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
        Properties settings = ServerConstants.defaultSettings();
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
            if (existing && !option.getValue().equals(ServerConstants.withWorldAliases(settings).getProperty(ServerConstants.legacyKey(option.getKey())))) {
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
                ask(prompt, settings, "world.channels", "Channel count (1-5)", Integer.toString(ServerConstants.DEFAULT_CHANNELS));
                ask(prompt, settings, "world.flag", "World flag (0 none, 1 event, 2 new, 3 hot)", "0");
                ask(prompt, settings, "world.message", "Server message", ServerConstants.DEFAULT_SERVER_MESSAGE);
                ask(prompt, settings, "world.event.message", "Event message", "");
                ask(prompt, settings, "rate.exp", "Experience rate", "1");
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
        String launcher = options.platform.equals("windows") ? "launch_server.bat" : "launch_server.sh";
        resources.put(launcher, launcher(options.platform, heap).getBytes(StandardCharsets.UTF_8));
        for (String name : resources.keySet()) {
            Path target = options.output.resolve(name);
            if (Files.exists(target) && (!Files.isRegularFile(target) || !Files.isReadable(target))) {
                throw new IOException("Existing setup file is not readable: " + target);
            }
        }
        if (options.data != null) {
            Path data = options.output.resolve(settings.getProperty("wzpath", ServerConstants.DEFAULT_WZ_PATH)).normalize();
            imported = WzImporter.importData(options.source, data, System.out::println);
        }
        Files.createDirectories(options.output);
        if (!existing) {
            Files.write(settingsFile, layout(settings), StandardOpenOption.CREATE_NEW);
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

    private static final String[] SERVER_KEYS = {"version", "locale", "client.build", "host", "loginport", "channelport", "wzpath", "gmserver", "java.heap.mb"};

    private static final String[] WORLD_KEYS = {"world.channels", "world.flag", "world.message", "world.event.message"};

    private static final String[] RATE_KEYS = {"rate.exp", "rate.drop", "rate.meso", "rate.bossdrop"};

    private static final String[] LEGACY_WORLD_KEYS = {"channels", "flag", "servermessage", "eventmessage", "whyamirecommended"};

    private static final String[] LEGACY_RATE_KEYS = {"exprate", "droprate", "mesorate", "bossdroprate"};

    private static final String[] DATABASE_KEYS = {"db_url", "db_user", "db_pass"};

    /** server.properties grouped into short sections; keys without a section are kept at the end. */
    static byte[] layout(Properties settings) throws IOException {
        java.util.Set<String> left = new java.util.TreeSet<>(settings.stringPropertyNames());
        StringBuilder out = new StringBuilder();
        section(out, settings, left, "Server (wzpath: client WZ folder or XML export)", SERVER_KEYS);
        java.util.List<String> world = new java.util.ArrayList<>(java.util.Arrays.asList(WORLD_KEYS));
        java.util.List<String> rates = new java.util.ArrayList<>(java.util.Arrays.asList(RATE_KEYS));
        for (int i = 0; i < ServerConstants.WORLD_CLIENT_IDS.length; i++) {
            for (String key : LEGACY_WORLD_KEYS) {
                world.add(key + i);
            }
            for (String key : LEGACY_RATE_KEYS) {
                rates.add(key + i);
            }
        }
        section(out, settings, left, "World (world.flag: 0 none, 1 event, 2 new, 3 hot)", world.toArray(new String[0]));
        section(out, settings, left, "Rates (drop, meso and boss drop are fixed at 1 for now)", rates.toArray(new String[0]));
        section(out, settings, left, "Database", DATABASE_KEYS);
        section(out, settings, left, "Other", left.toArray(new String[0]));
        return out.toString().trim().concat(System.lineSeparator()).getBytes(StandardCharsets.ISO_8859_1);
    }

    private static void section(StringBuilder out, Properties settings, java.util.Set<String> left, String title, String[] keys) throws IOException {
        StringBuilder lines = new StringBuilder();
        for (String key : keys) {
            if (left.remove(key)) {
                lines.append(entry(key, settings.getProperty(key)));
            }
        }
        if (lines.length() > 0) {
            out.append("# ").append(title).append(System.lineSeparator()).append(lines).append(System.lineSeparator());
        }
    }

    /** One key=value line that Properties.load reads back unchanged; ':' and '=' in values stay readable. */
    private static String entry(String key, String value) {
        return escape(key, true) + "=" + escape(value, false) + System.lineSeparator();
    }

    private static String escape(String text, boolean key) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') {
                out.append("\\\\");
            } else if (c == '\t') {
                out.append("\\t");
            } else if (c == '\n') {
                out.append("\\n");
            } else if (c == '\r') {
                out.append("\\r");
            } else if (c == '\f') {
                out.append("\\f");
            } else if (c == ' ' && (key || i == 0)) {
                out.append("\\ ");
            } else if (key && "=:#!".indexOf(c) >= 0) {
                out.append('\\').append(c);
            } else if (c < 0x20 || c > 0x7e) {
                out.append(String.format("\\u%04X", (int) c));
            } else {
                out.append(c);
            }
        }
        return out.toString();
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
     * MoopleEurope-style launcher: fixed heap plus the Classic JDK 8 / secret-config environment. The WZ
     * folder comes only from server.properties (wzpath), so the launcher sets no -Dwzpath that would
     * override it. Arguments pass through, e.g. "server login".
     */
    static String launcher(String platform, int heap) {
        if (platform.equals("windows")) {
            return "@echo off\r\n@title NagaClassic\r\nsetlocal DisableDelayedExpansion\r\ncd /d \"%~dp0\" || exit /b 1\r\n"
                    + "call tools\\java-env.bat || exit /b 1\r\n"
                    + "\"%MSCW_JAVA%\" -cp \"dist\\*;lib\\*\" -Xmx" + heap + "m net.server.Server %*\r\n"
                    + "exit /b %ERRORLEVEL%\r\n";
        }
        return "#!/bin/sh\nset -eu\ncd \"$(CDPATH= cd -- \"$(dirname -- \"$0\")\" && pwd)\"\n. ./tools/java-env.sh\n"
                + "exec \"$MSCW_JAVA\" -cp \"dist/*:lib/*\" -Xmx" + heap + "m net.server.Server \"$@\"\n";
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
                } else if (key.equals("--channels")) {
                    result.settings.put("world.channels", value);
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
        System.out.println("Optional: --host ADDRESS --version NUMBER --locale NUMBER --channels 1..5 --heap MB --platform windows|linux");
        System.out.println("Without --wz-dir, prompts for WZ and new server settings. With it, uses validated defaults without prompts.");
        System.out.println("Validates the WZ directory for direct reading (or exports XMLs when --data-dir is set), then creates server.properties and launch_server; existing files are preserved.");
    }
}
