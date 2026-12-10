// Credits: NagasakiGG
package constants;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Central server configuration and defaults (MoopleDEV / MoopleEurope style).
 * <p>
 * Edit the {@code DEFAULT_*} constants below to change compiled defaults, or override them
 * in {@code server.properties} / {@code config/database.properties} / JVM {@code -Dwzpath}.
 */
public final class ServerConstants {

    // =========================================================================
    // [1] Client & WZ Data
    // =========================================================================
    public static final int DEFAULT_VERSION = 100;
    public static final int DEFAULT_LOCALE = 1;
    public static final int DEFAULT_CLIENT_BUILD = 20261118;
    public static final String DEFAULT_WZ_PATH = "data/classic-xml";

    // =========================================================================
    // [2] Network, Ports & World Defaults
    // =========================================================================
    public static final String DEFAULT_HOST = "127.0.0.1";
    public static final int DEFAULT_LOGIN_PORT = 8484;
    public static final int DEFAULT_CHANNEL_PORT = 8485;
    public static final int DEFAULT_CHANNELS = 5;
    public static final String DEFAULT_WORLD_NAME = "Local";
    public static final String DEFAULT_EVENT_MESSAGE = "";
    public static final String DEFAULT_SERVER_MESSAGE = "Welcome to NagaClassic";

    // =========================================================================
    // [3] Database Defaults (overridable via server.properties / config/database.properties)
    // =========================================================================
    public static final String DEFAULT_DB_URL = "jdbc:mysql://127.0.0.1:3306/nagaclassic_mscw?sslMode=REQUIRED&allowPublicKeyRetrieval=false&connectionTimeZone=UTC";
    public static final String DEFAULT_DB_USER = "root";
    public static final String DEFAULT_DB_PASS = "";
    public static final int DEFAULT_DB_POOL_MAX_SIZE = 16;
    public static final int DEFAULT_DB_POOL_MIN_IDLE = 2;
    public static final long DEFAULT_DB_POOL_CONNECTION_TIMEOUT_MS = 10_000L;
    public static final long DEFAULT_DB_POOL_IDLE_TIMEOUT_MS = 300_000L;
    public static final long DEFAULT_DB_POOL_MAX_LIFETIME_MS = 1_800_000L;

    // =========================================================================
    // [4] Starter Character, Tutorial & Respawn Defaults
    // =========================================================================
    public static final long DEFAULT_CHARACTER_START_MAP = 1L;
    public static final int DEFAULT_CHARACTER_START_PORTAL = 0;
    public static final int DEFAULT_QUEST_1002_INITIAL_HP = 25;
    /** Cooldown of a wave spawn point; the respawn itself waits for the next global tick (ClassicFormulas.respawnDelay). */
    public static final long DEFAULT_MONSTER_RESPAWN_INTERVAL_MS = ClassicFormulas.WAVE_COOLDOWN_MS;

    // =========================================================================
    // [5] GM Character Defaults (accounts with gm > 0)
    // =========================================================================
    public static final long DEFAULT_GM_CHARACTER_START_MAP = 900_000_000L;
    public static final int DEFAULT_GM_CHARACTER_START_PORTAL = 0;
    public static final int DEFAULT_GM_CHARACTER_JOB = ClassicJobs.GAME_MASTER;
    public static final String DEFAULT_GM_CHARACTER_EQUIPMENT = "1:1002999,5:1042999,6:1062999,7:1072999,11:1322999";

    // =========================================================================
    // [6] Socket Limits & Autoban Log
    // =========================================================================
    public static final int DEFAULT_LOGIN_MAX_CONNECTIONS = 16;
    public static final int DEFAULT_CHANNEL_MAX_CONNECTIONS = 5;
    public static final int DEFAULT_SOCKET_TIMEOUT_MS = 600_000;
    public static final int DEFAULT_LOGIN_MAX_PACKET_BYTES = 65_536;
    public static final int DEFAULT_CHANNEL_MAX_PACKET_BYTES = 1_048_576;
    public static final String DEFAULT_AUTOBAN_LOG = "logs/autoban.log";

    private static final long MAX_MAP_ID = 0xffffffffL;
    private static final int MAX_PORTAL_ID = 255;
    private static final int MAX_TUTORIAL_HP = 30_000;
    private static final long MAX_RESPAWN_INTERVAL_MS = 3_600_000L;
    private static final int MIN_PORT = 1, MAX_PORT = 65535;

    // Active runtime values (loaded from server.properties on startup, else defaults above)
    public static int VERSION = DEFAULT_VERSION;
    public static int LOCALE = DEFAULT_LOCALE;
    public static String HOST = DEFAULT_HOST;
    public static String[] WORLD_NAMES = { DEFAULT_WORLD_NAME };
    /** Client world signs (BtWorld/%d in UI.wz; Classic ships 80 and 81, others fall back to BtWorld/-1). */
    public static int[] WORLD_CLIENT_IDS = { 0 };
    public static int[] WORLD_FLAGS = { 0 };
    public static String[] EVENT_MESSAGES = { DEFAULT_EVENT_MESSAGE };
    public static String[] SERVER_MESSAGES = { DEFAULT_SERVER_MESSAGE };
    public static String DB_URL = DEFAULT_DB_URL;
    public static String DB_USER = DEFAULT_DB_USER;
    public static String DB_PASS = DEFAULT_DB_PASS;
    public static int DB_POOL_MAX_SIZE = DEFAULT_DB_POOL_MAX_SIZE;
    public static int DB_POOL_MIN_IDLE = DEFAULT_DB_POOL_MIN_IDLE;
    public static long DB_POOL_CONNECTION_TIMEOUT_MS = DEFAULT_DB_POOL_CONNECTION_TIMEOUT_MS;
    public static long DB_POOL_IDLE_TIMEOUT_MS = DEFAULT_DB_POOL_IDLE_TIMEOUT_MS;
    public static long DB_POOL_MAX_LIFETIME_MS = DEFAULT_DB_POOL_MAX_LIFETIME_MS;
    public static int CHANNELS = DEFAULT_CHANNELS;
    public static int LOGIN_PORT = DEFAULT_LOGIN_PORT;
    public static int CHANNEL_PORT = DEFAULT_CHANNEL_PORT;
    public static int EXP_RATE = 1;
    public static int DROP_RATE = 1;
    public static int MESO_RATE = 1;
    public static boolean GM_SERVER;
    public static int WORLD_FLAG;
    public static String EVENT_MESSAGE = DEFAULT_EVENT_MESSAGE;
    public static String SERVER_MESSAGE = DEFAULT_SERVER_MESSAGE;
    public static final int HELLO_VERSION_FLAGS = DebuggOptions.HELLO_VERSION_FLAGS;
    public static final int RECV_HEADER_VERSION = DebuggOptions.RECV_HEADER_VERSION;
    public static final int SEND_HEADER_VERSION = DebuggOptions.SEND_HEADER_VERSION;
    public static long CHARACTER_START_MAP = DEFAULT_CHARACTER_START_MAP;
    public static int CHARACTER_START_PORTAL = DEFAULT_CHARACTER_START_PORTAL;
    public static int QUEST_1002_INITIAL_HP = DEFAULT_QUEST_1002_INITIAL_HP;
    public static long MONSTER_RESPAWN_INTERVAL_MS = DEFAULT_MONSTER_RESPAWN_INTERVAL_MS;
    public static long GM_CHARACTER_START_MAP = DEFAULT_GM_CHARACTER_START_MAP;
    public static int GM_CHARACTER_START_PORTAL = DEFAULT_GM_CHARACTER_START_PORTAL;
    public static int GM_CHARACTER_JOB = DEFAULT_GM_CHARACTER_JOB;
    public static String GM_CHARACTER_EQUIPMENT = DEFAULT_GM_CHARACTER_EQUIPMENT;
    public static String AUTOBAN_LOG = DEFAULT_AUTOBAN_LOG;
    public static int CLIENT_BUILD = DEFAULT_CLIENT_BUILD;
    private static Properties settings;

    private ServerConstants() {
    }

    public static synchronized void load() throws IOException {
        if (settings != null) {
            return;
        }
        Path file = Paths.get(System.getProperty("server.properties", "server.properties"));
        Properties values = new Properties();
        if (Files.exists(file) || System.getProperty("server.properties") != null) {
            try (InputStream input = Files.newInputStream(file)) {
                values.load(input);
            }
        }
        // Without server.properties every setting takes its default from this class.
        validate(values);
        VERSION = number(values, "version", DEFAULT_VERSION, 1, 65535);
        LOCALE = number(values, "locale", DEFAULT_LOCALE, 0, 255);
        HOST = values.getProperty("host", DEFAULT_HOST).trim();
        int worlds = number(values, "worlds", 1, 1, 4);
        WORLD_CLIENT_IDS = new int[worlds];
        WORLD_NAMES = new String[worlds];
        WORLD_FLAGS = new int[worlds];
        EVENT_MESSAGES = new String[worlds];
        SERVER_MESSAGES = new String[worlds];
        for (int i = 0; i < worlds; i++) {
            WORLD_CLIENT_IDS[i] = number(values, "worldclientid" + i, i, 0, 127);
            WORLD_NAMES[i] = values.getProperty("worldname" + i, i == 0 ? DEFAULT_WORLD_NAME : "World " + i);
            WORLD_FLAGS[i] = number(values, "flag" + i, 0, 0, 3);
            EVENT_MESSAGES[i] = values.getProperty("eventmessage" + i, i == 0 ? DEFAULT_EVENT_MESSAGE : "");
            SERVER_MESSAGES[i] = values.getProperty("servermessage" + i, DEFAULT_SERVER_MESSAGE);
        }
        CHANNELS = number(values, "channels0", DEFAULT_CHANNELS, 1, 5);
        LOGIN_PORT = number(values, "loginport", DEFAULT_LOGIN_PORT, MIN_PORT, MAX_PORT);
        CHANNEL_PORT = number(values, "channelport", DEFAULT_CHANNEL_PORT, MIN_PORT, MAX_PORT);
        WORLD_FLAG = WORLD_FLAGS[0];
        EXP_RATE = number(values, "exprate0", 1, 1, 1000);
        DROP_RATE = number(values, "droprate0", 1, 1, 1000);
        MESO_RATE = number(values, "mesorate0", 1, 1, 1000);
        EVENT_MESSAGE = EVENT_MESSAGES[0];
        SERVER_MESSAGE = SERVER_MESSAGES[0];
        GM_SERVER = false;
        DB_URL = values.getProperty("db_url", DEFAULT_DB_URL);
        DB_USER = values.getProperty("db_user", DEFAULT_DB_USER);
        DB_PASS = values.getProperty("db_pass", DEFAULT_DB_PASS);
        DB_POOL_MAX_SIZE = number(values, "db.pool.max.size", DEFAULT_DB_POOL_MAX_SIZE, 1, 64);
        DB_POOL_MIN_IDLE = number(values, "db.pool.min.idle", Math.min(DEFAULT_DB_POOL_MIN_IDLE, DB_POOL_MAX_SIZE), 0, DB_POOL_MAX_SIZE);
        DB_POOL_CONNECTION_TIMEOUT_MS = longNumber(values, "db.pool.connection.timeout.ms", DEFAULT_DB_POOL_CONNECTION_TIMEOUT_MS, 250L, 60_000L);
        DB_POOL_IDLE_TIMEOUT_MS = longNumber(values, "db.pool.idle.timeout.ms", DEFAULT_DB_POOL_IDLE_TIMEOUT_MS, 10_000L, 3_600_000L);
        DB_POOL_MAX_LIFETIME_MS = longNumber(values, "db.pool.max.lifetime.ms", DEFAULT_DB_POOL_MAX_LIFETIME_MS, 30_000L, 7_200_000L);
        CHARACTER_START_MAP = longNumber(values, "character.start.map", DEFAULT_CHARACTER_START_MAP, 0L, MAX_MAP_ID);
        CHARACTER_START_PORTAL = number(values, "character.start.portal", DEFAULT_CHARACTER_START_PORTAL, 0, MAX_PORTAL_ID);
        QUEST_1002_INITIAL_HP = number(values, "quest.1002.initialHp", DEFAULT_QUEST_1002_INITIAL_HP, 1, MAX_TUTORIAL_HP);
        MONSTER_RESPAWN_INTERVAL_MS = longNumber(values, "monster.respawn.interval.ms", DEFAULT_MONSTER_RESPAWN_INTERVAL_MS, 1L, MAX_RESPAWN_INTERVAL_MS);
        GM_CHARACTER_START_MAP = longNumber(values, "gm.character.start.map", DEFAULT_GM_CHARACTER_START_MAP, 0L, MAX_MAP_ID);
        GM_CHARACTER_START_PORTAL = number(values, "gm.character.start.portal", DEFAULT_GM_CHARACTER_START_PORTAL, 0, MAX_PORTAL_ID);
        GM_CHARACTER_JOB = number(values, "gm.character.job", DEFAULT_GM_CHARACTER_JOB, 0, 65535);
        GM_CHARACTER_EQUIPMENT = values.getProperty("gm.character.equipment", DEFAULT_GM_CHARACTER_EQUIPMENT).trim();
        AUTOBAN_LOG = values.getProperty("autoban.log", DEFAULT_AUTOBAN_LOG).trim();
        CLIENT_BUILD = number(values, "client.build", DEFAULT_CLIENT_BUILD, 20000101, 99991231);
        client.autoban.AutobanFactory.configure(values);
        settings = values;
    }

    /**
     * The settings create_server writes to a new server.properties (MoopleDEV writes its ini the same way
     * from code): the operator-facing keys with their defaults from this class.
     */
    public static Properties defaultSettings() {
        Properties values = new Properties();
        values.setProperty("version", Integer.toString(DEFAULT_VERSION));
        values.setProperty("locale", Integer.toString(DEFAULT_LOCALE));
        values.setProperty("wzpath", DEFAULT_WZ_PATH);
        values.setProperty("loginport", Integer.toString(DEFAULT_LOGIN_PORT));
        values.setProperty("channelport", Integer.toString(DEFAULT_CHANNEL_PORT));
        values.setProperty("worlds", "1");
        values.setProperty("worldname0", DEFAULT_WORLD_NAME);
        values.setProperty("channels0", Integer.toString(DEFAULT_CHANNELS));
        values.setProperty("flag0", "0");
        values.setProperty("servermessage0", DEFAULT_SERVER_MESSAGE);
        values.setProperty("eventmessage0", DEFAULT_EVENT_MESSAGE);
        values.setProperty("whyamirecommended0", "");
        values.setProperty("exprate0", "1");
        values.setProperty("droprate0", "1");
        values.setProperty("mesorate0", "1");
        values.setProperty("bossdroprate0", "1");
        values.setProperty("gmserver", "false");
        values.setProperty("java.heap.mb", "1024");
        values.setProperty("db.pool.max.size", Integer.toString(DEFAULT_DB_POOL_MAX_SIZE));
        values.setProperty("db.pool.min.idle", Integer.toString(DEFAULT_DB_POOL_MIN_IDLE));
        values.setProperty("db.pool.connection.timeout.ms", Long.toString(DEFAULT_DB_POOL_CONNECTION_TIMEOUT_MS));
        values.setProperty("db.pool.idle.timeout.ms", Long.toString(DEFAULT_DB_POOL_IDLE_TIMEOUT_MS));
        values.setProperty("db.pool.max.lifetime.ms", Long.toString(DEFAULT_DB_POOL_MAX_LIFETIME_MS));
        values.setProperty("client.build", Integer.toString(DEFAULT_CLIENT_BUILD));
        return values;
    }

    /** Validates settings without changing the running server configuration. */
    public static void validate(Properties values) throws IOException {
        int worlds = number(values, "worlds", 1, 1, 4);
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (int i = 0; i < worlds; i++) {
            if (!ids.add(number(values, "worldclientid" + i, i, 0, 127))) {
                throw new IOException("worldclientid" + i + " is used twice");
            }
            number(values, "flag" + i, 0, 0, 3);
            String worldNameKey = "worldname" + i;
            if (values.getProperty(worldNameKey, i == 0 ? DEFAULT_WORLD_NAME : "World " + i).trim().isEmpty()) {
                throw new IOException(worldNameKey + " must not be empty");
            }
            for (String key : new String[] { worldNameKey, "eventmessage" + i, "servermessage" + i }) {
                if (values.getProperty(key, "").getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 1024) {
                    throw new IOException(key + " exceeds the supported message length");
                }
            }
        }
        number(values, "channels0", DEFAULT_CHANNELS, 1, 5);
        number(values, "client.build", DEFAULT_CLIENT_BUILD, 20000101, 99991231);
        for (String role : new String[] { "login", "channel" }) {
            boolean channel = "channel".equals(role);
            number(values, role + ".max.connections", channel ? DEFAULT_CHANNEL_MAX_CONNECTIONS : DEFAULT_LOGIN_MAX_CONNECTIONS, 1, 64);
            number(values, role + ".socket.timeout.ms", DEFAULT_SOCKET_TIMEOUT_MS, 100, DEFAULT_SOCKET_TIMEOUT_MS);
            number(values, role + ".max.packet.bytes", channel ? DEFAULT_CHANNEL_MAX_PACKET_BYTES : DEFAULT_LOGIN_MAX_PACKET_BYTES, 16, DEFAULT_CHANNEL_MAX_PACKET_BYTES);
        }
        client.autoban.AutobanFactory.parse(values);
        if (values.getProperty("autoban.log", DEFAULT_AUTOBAN_LOG).trim().isEmpty()) {
            throw new IOException("autoban.log must not be empty");
        }
        longNumber(values, "character.start.map", DEFAULT_CHARACTER_START_MAP, 0L, MAX_MAP_ID);
        number(values, "character.start.portal", DEFAULT_CHARACTER_START_PORTAL, 0, MAX_PORTAL_ID);
        number(values, "quest.1002.initialHp", DEFAULT_QUEST_1002_INITIAL_HP, 1, MAX_TUTORIAL_HP);
        longNumber(values, "monster.respawn.interval.ms", DEFAULT_MONSTER_RESPAWN_INTERVAL_MS, 1L, MAX_RESPAWN_INTERVAL_MS);
        longNumber(values, "gm.character.start.map", DEFAULT_GM_CHARACTER_START_MAP, 0L, MAX_MAP_ID);
        number(values, "gm.character.start.portal", DEFAULT_GM_CHARACTER_START_PORTAL, 0, MAX_PORTAL_ID);
        number(values, "gm.character.job", DEFAULT_GM_CHARACTER_JOB, 0, 65535);
        number(values, "version", DEFAULT_VERSION, 1, 65535);
        number(values, "locale", DEFAULT_LOCALE, 0, 255);
        number(values, "exprate0", 1, 1, 1000);
        number(values, "java.heap.mb", 1024, 128, 32768);
        number(values, "droprate0", 1, 1, 1);
        number(values, "mesorate0", 1, 1, 1);
        number(values, "bossdroprate0", 1, 1, 1);
        int login = number(values, "loginport", DEFAULT_LOGIN_PORT, MIN_PORT, MAX_PORT);
        int channel = number(values, "channelport", DEFAULT_CHANNEL_PORT, MIN_PORT, MAX_PORT);
        if (login == channel) {
            throw new IOException("loginport and channelport must differ");
        }
        if (!values.getProperty("host", DEFAULT_HOST).trim().equals(DEFAULT_HOST)) {
            throw new IOException("The current Classic redirect and migration support host=" + DEFAULT_HOST);
        }
        if (!values.getProperty("gmserver", "false").trim().equals("false")) {
            throw new IOException("gmserver=true is not implemented for the Classic login flow");
        }
        if (!values.getProperty("whyamirecommended0", "").isEmpty()) {
            throw new IOException("World recommendations are not implemented for the Classic protocol");
        }
        if (values.getProperty("wzpath", DEFAULT_WZ_PATH).trim().isEmpty()) {
            throw new IOException("wzpath must not be empty");
        }
        int maxPoolSize = number(values, "db.pool.max.size", DEFAULT_DB_POOL_MAX_SIZE, 1, 64);
        number(values, "db.pool.min.idle", Math.min(DEFAULT_DB_POOL_MIN_IDLE, maxPoolSize), 0, maxPoolSize);
        longNumber(values, "db.pool.connection.timeout.ms", DEFAULT_DB_POOL_CONNECTION_TIMEOUT_MS, 250L, 60_000L);
        longNumber(values, "db.pool.idle.timeout.ms", DEFAULT_DB_POOL_IDLE_TIMEOUT_MS, 10_000L, 3_600_000L);
        longNumber(values, "db.pool.max.lifetime.ms", DEFAULT_DB_POOL_MAX_LIFETIME_MS, 30_000L, 7_200_000L);
    }

    /** Internal world (index) of a client world ID, or -1 when it is not configured. */
    public static int worldOfClientId(long clientId) {
        for (int i = 0; i < WORLD_CLIENT_IDS.length; i++) {
            if (WORLD_CLIENT_IDS[i] == clientId) {
                return i;
            }
        }
        return -1;
    }

    private static int number(Properties values, String key, int fallback, int minimum, int maximum) throws IOException {
        try {
            int value = Integer.parseInt(values.getProperty(key, Integer.toString(fallback)).trim());
            if (value < minimum || value > maximum) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException invalid) {
            throw new IOException(key + " must be between " + minimum + " and " + maximum);
        }
    }

    private static long longNumber(Properties values, String key, long fallback, long minimum, long maximum) throws IOException {
        try {
            long value = Long.parseLong(values.getProperty(key, Long.toString(fallback)).trim());
            if (value < minimum || value > maximum) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException invalid) {
            throw new IOException(key + " must be between " + minimum + " and " + maximum);
        }
    }

    /** Client build date used by existing packet-format gates, independent of opcode storage. */
    public static int getClientBuild() {
        ensureLoaded();
        return CLIENT_BUILD;
    }

    private static void ensureLoaded() {
        try {
            load();
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot load server.properties: " + failure.getMessage(), failure);
        }
    }

    public static Properties getProperties() {
        ensureLoaded();
        Properties copy = new Properties();
        copy.putAll(settings);
        return copy;
    }

    public static Path getWzPath() {
        ensureLoaded();
        return Paths.get(System.getProperty("wzpath", settings.getProperty("wzpath", DEFAULT_WZ_PATH)))
                    .toAbsolutePath().normalize();
    }

    /** Combines compiled role behavior with the operator's server.properties. */
    public static Properties getServerConfig(String role) throws IOException {
        if (!"login".equals(role) && !"channel".equals(role)) {
            throw new IllegalArgumentException("Unknown server role: " + role + "; use login or channel");
        }
        load();
        boolean channel = "channel".equals(role);
        Properties profile = DebuggOptions.protocolSettings(channel);
        profile.setProperty("role", role);
        profile.setProperty("bind", HOST);
        profile.setProperty("port", Integer.toString(channel ? CHANNEL_PORT : LOGIN_PORT));
        profile.setProperty("max.connections", Integer.toString(number(settings, role + ".max.connections", channel ? DEFAULT_CHANNEL_MAX_CONNECTIONS : DEFAULT_LOGIN_MAX_CONNECTIONS, 1, 64)));
        profile.setProperty("socket.timeout.ms", Integer.toString(number(settings, role + ".socket.timeout.ms", DEFAULT_SOCKET_TIMEOUT_MS, 100, DEFAULT_SOCKET_TIMEOUT_MS)));
        profile.setProperty("max.packet.bytes", Integer.toString(number(settings, role + ".max.packet.bytes", channel ? DEFAULT_CHANNEL_MAX_PACKET_BYTES : DEFAULT_LOGIN_MAX_PACKET_BYTES, 16, DEFAULT_CHANNEL_MAX_PACKET_BYTES)));
        if (!channel) {
            profile.setProperty("classic.local.select.channel.port", Integer.toString(CHANNEL_PORT));
        }
        return profile;
    }
}
