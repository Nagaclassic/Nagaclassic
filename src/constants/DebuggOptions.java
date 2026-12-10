// Credits: NagasakiGG
package constants;

import java.util.Properties;

/**
 * Internal debug and Classic protocol options. Rebuild the server after changes.
 * Operator settings (ports, worlds, database and connection limits) live in server.properties.
 */
public final class DebuggOptions {
    public static final boolean PACKET_CAPTURE = false;
    public static final boolean LOGIN_PACKET_DEBUG = false;
    public static final boolean CHANNEL_PACKET_DEBUG = false;
    public static final String LOGIN_CAPTURE_DIRECTORY = "logs/packets";
    public static final String CHANNEL_CAPTURE_DIRECTORY = "logs/channel-captures";

    public static final int HELLO_VERSION_FLAGS = 1;
    public static final int RECV_HEADER_VERSION = 0x00df;
    public static final int SEND_HEADER_VERSION = 0xfffe;
    public static final long HELLO_EXTRA = 1L;
    public static final String SUBVERSION = "0";
    public static final int CONNECTION_TYPE = 1;
    public static final int ALTERNATE_UNUSED_FLAG = 0;
    public static final int ALTERNATE_APP_SETTING = 0;
    public static final int HEARTBEAT_INTERVAL_MS = 20000;

    private DebuggOptions() {
    }

    /** In-memory transport settings; no login/channel properties files are loaded. */
    static Properties protocolSettings(boolean channel) {
        Properties values = new Properties();
        values.setProperty("packet.debug", Boolean.toString(channel ? CHANNEL_PACKET_DEBUG : LOGIN_PACKET_DEBUG));
        values.setProperty("capture.directory", channel ? CHANNEL_CAPTURE_DIRECTORY : LOGIN_CAPTURE_DIRECTORY);
        values.setProperty("classic.heartbeat.interval.ms", Integer.toString(HEARTBEAT_INTERVAL_MS));
        return values;
    }
}
