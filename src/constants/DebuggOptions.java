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

    public static final String LOGIN_PROTOCOL = "classic-alternate-experimental";
    public static final String LOGIN_HANDSHAKE = "alternate";
    public static final String LOGIN_STARTUP_RESPONSE = "no-update";
    public static final String LOGIN_MODE = "local";
    public static final String LOGIN_RESPONSE = "local-experimental";
    public static final String CHANNEL_PROTOCOL = "classic-static-experimental";
    public static final String CHANNEL_HANDSHAKE = "normal";
    public static final String CHANNEL_RESPONSE = "authenticate-only";
    public static final String CHANNEL_FIELD_RESPONSE = "basic-experimental";
    public static final String CHANNEL_LOGOUT_RESPONSE = "return-to-login-experimental";

    private DebuggOptions() {
    }

    /** In-memory transport settings; no login/channel properties files are loaded. */
    static Properties protocolSettings(boolean channel) {
        Properties values = new Properties();
        values.setProperty("packet.debug", Boolean.toString(channel ? CHANNEL_PACKET_DEBUG : LOGIN_PACKET_DEBUG));
        values.setProperty("capture.directory", channel ? CHANNEL_CAPTURE_DIRECTORY : LOGIN_CAPTURE_DIRECTORY);
        values.setProperty("protocol.profile", channel ? CHANNEL_PROTOCOL : LOGIN_PROTOCOL);
        values.setProperty("classic.handshake.mode", channel ? CHANNEL_HANDSHAKE : LOGIN_HANDSHAKE);
        values.setProperty("classic.version.flags", Integer.toString(HELLO_VERSION_FLAGS));
        values.setProperty("classic.extra", Long.toString(HELLO_EXTRA));
        values.setProperty("classic.subversion", SUBVERSION);
        values.setProperty("classic.connection.type.candidate", Integer.toString(CONNECTION_TYPE));
        values.setProperty("classic.heartbeat.interval.ms", Integer.toString(HEARTBEAT_INTERVAL_MS));
        if (channel) {
            values.setProperty("classic.channel.response", CHANNEL_RESPONSE);
            values.setProperty("classic.channel.field.response", CHANNEL_FIELD_RESPONSE);
            values.setProperty("classic.channel.logout.response", CHANNEL_LOGOUT_RESPONSE);
        } else {
            values.setProperty("classic.startup.response", LOGIN_STARTUP_RESPONSE);
            values.setProperty("classic.login.mode", LOGIN_MODE);
            values.setProperty("classic.login.response", LOGIN_RESPONSE);
            values.setProperty("classic.alternate.unused.flag", Integer.toString(ALTERNATE_UNUSED_FLAG));
            values.setProperty("classic.alternate.app.setting.candidate", Integer.toString(ALTERNATE_APP_SETTING));
        }
        return values;
    }
}
