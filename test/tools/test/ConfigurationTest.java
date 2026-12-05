// Credits: NagasakiGG
package tools.test;

import constants.ExpTable;
import constants.ServerConstants;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.Properties;
import net.server.Server;

/** Runs in an empty working directory to catch hidden dependencies on old config files. */
public final class ConfigurationTest {
    public static void main(String[] args) throws Exception {
        boolean custom = args.length > 0 && "custom".equals(args[0]);
        Path settings = null;
        try {
            if (Files.exists(Paths.get("config")) || Files.exists(Paths.get("server.properties"))) {
                throw new AssertionError("Run configuration checks in an empty directory");
            }
            if (custom) {
                Properties values = new Properties();
                values.setProperty("loginport", "18484");
                values.setProperty("channelport", "18485");
                values.setProperty("worldname0", "Configuration Test");
                values.setProperty("worldclientid0", "80");
                values.setProperty("channels0", "3");
                values.setProperty("exprate0", "2");
                values.setProperty("login.max.connections", "23");
                values.setProperty("channel.max.connections", "11");
                values.setProperty("login.socket.timeout.ms", "5000");
                values.setProperty("channel.socket.timeout.ms", "7000");
                values.setProperty("login.max.packet.bytes", "32768");
                values.setProperty("channel.max.packet.bytes", "524288");
                settings = Files.createTempFile("msc-config-test-", ".properties");
                try (OutputStream out = Files.newOutputStream(settings)) {
                    values.store(out, "Isolated configuration test; no database connection");
                }
                System.setProperty("server.properties", settings.toString());
            }
            ServerConstants.load();
            for (String role : new String[] { "login", "channel" }) {
                boolean channel = role.equals("channel");
                Properties config = ServerConstants.getServerConfig(role);
                equal(config.getProperty("port"), Integer.toString((custom ? 18484 : 8484) + (channel ? 1 : 0)));
                equal(config.getProperty("max.connections"), custom ? (channel ? "11" : "23") : (channel ? "5" : "16"));
                equal(config.getProperty("socket.timeout.ms"), custom ? (channel ? "7000" : "5000") : "600000");
                equal(config.getProperty("max.packet.bytes"), custom ? (channel ? "524288" : "32768") : (channel ? "1048576" : "65536"));
                equal(config.getProperty("classic.handshake.mode"), channel ? "normal" : "alternate");
                equal(config.getProperty("classic.heartbeat.interval.ms"), "20000");
                if (!channel) equal(config.getProperty("classic.local.select.channel.port"), custom ? "18485" : "8485");
                // Exercise the real transport validation and listener without connecting to a database.
                config.setProperty("port", "0");
                try (Server server = new Server(config)) {
                    if (server.port() <= 0) throw new AssertionError("Listener was not bound");
                }
                for (String[] invalid : new String[][] {
                    { ".max.connections", "0" }, { ".max.connections", "65" },
                    { ".socket.timeout.ms", "99" }, { ".socket.timeout.ms", "600001" },
                    { ".max.packet.bytes", "15" }, { ".max.packet.bytes", "1048577" },
                    { ".max.connections", "not-a-number" }
                }) {
                    Properties values = new Properties();
                    values.setProperty(role + invalid[0], invalid[1]);
                    try {
                        ServerConstants.validate(values);
                        throw new AssertionError("Accepted invalid " + role + invalid[0]);
                    } catch (IOException expected) {
                        if (!expected.getMessage().contains(role + invalid[0])) throw expected;
                    }
                }
            }
            if (!ServerConstants.DEFAULT_HOST.equals(ServerConstants.HOST)
                    || !ServerConstants.DEFAULT_DB_URL.equals(ServerConstants.DB_URL)
                    || !ServerConstants.DEFAULT_DB_USER.equals(ServerConstants.DB_USER)
                    || !ServerConstants.DEFAULT_DB_PASS.equals(ServerConstants.DB_PASS)
                    || ServerConstants.CHARACTER_START_MAP != 1L || ServerConstants.CHARACTER_START_PORTAL != 0
                    || ServerConstants.QUEST_1002_INITIAL_HP != 25 || ServerConstants.MONSTER_RESPAWN_INTERVAL_MS != 10000L
                    || ServerConstants.GM_CHARACTER_START_MAP != 900000000L || ServerConstants.GM_CHARACTER_START_PORTAL != 0
                    || ServerConstants.GM_CHARACTER_JOB != 800
                    || !"1:1002999,5:1042999,6:1062999,7:1072999,11:1322999".equals(ServerConstants.GM_CHARACTER_EQUIPMENT)
                    || !"logs/autoban.log".equals(ServerConstants.AUTOBAN_LOG)) {
                throw new AssertionError("Source default settings were not applied");
            }
            if (client.autoban.AutobanFactory.SHORT_ITEM_VAC.mode() != client.autoban.AutobanFactory.Mode.OFF
                    || client.autoban.AutobanFactory.ITEM_VAC.mode() != client.autoban.AutobanFactory.Mode.OFF
                    || client.autoban.AutobanFactory.MOB_COUNT.mode() != client.autoban.AutobanFactory.Mode.REJECT
                    || client.autoban.AutobanFactory.ATTACK_COUNT.mode() != client.autoban.AutobanFactory.Mode.REJECT
                    || client.autoban.AutobanFactory.MPCON.mode() != client.autoban.AutobanFactory.Mode.LOG
                    || client.autoban.AutobanFactory.GM_SKILL.mode() != client.autoban.AutobanFactory.Mode.BAN) {
                throw new AssertionError("Autoban source defaults were not applied");
            }
            if (custom) {
                equal(ServerConstants.WORLD_NAMES[0], "Configuration Test");
                if (ServerConstants.worldOfClientId(80) != 0 || ServerConstants.CHANNELS != 3 || ServerConstants.EXP_RATE != 2) {
                    throw new AssertionError("World settings were not loaded from server.properties");
                }
            }
            try {
                ServerConstants.getServerConfig("config/login.properties");
                throw new AssertionError("Accepted a removed profile-file argument");
            } catch (IllegalArgumentException expected) {
                // Only role names are accepted now.
            }
            StringBuilder table = new StringBuilder();
            for (int level = 1; level < 100; level++) {
                table.append(ExpTable.getExpNeededForLevel(level)).append('\n');
            }
            // Hash of every level 1..99 in the pre-migration Classic experience.properties.
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(table.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte value : hash) hex.append(String.format("%02x", value & 255));
            equal(hex.toString(), "65f30d0ca2937919a4b1ebf4389f40ed78a11821bcbbf29ba5207accd68d72fb");
            if (ExpTable.MAX_LEVEL != 100 || ExpTable.getExpNeededForLevel(99) != 9482161548L) {
                throw new AssertionError("Classic cap or 64-bit EXP changed");
            }
            for (int level : new int[] { -1, 0, 100, 200 }) {
                try {
                    ExpTable.getExpNeededForLevel(level);
                    throw new AssertionError("Accepted EXP requirement outside progression range");
                } catch (IllegalArgumentException expected) {
                    // No progression requirement at or beyond the natural cap.
                }
            }
            System.out.println("Configuration and all 99 EXP values passed (" + (custom ? "custom settings" : "packaged defaults") + ")");
        } finally {
            if (settings != null) Files.deleteIfExists(settings);
        }
    }

    private static void equal(String actual, String expected) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
