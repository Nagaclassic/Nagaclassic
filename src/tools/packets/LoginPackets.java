// Credits: NagasakiGG
package tools.packets;

import client.GameMasters;
import constants.ServerConstants;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import net.SendOpcode;
import net.server.handlers.login.ClassicLogin;
import tools.data.output.PacketWriter;

/**
 * Login server packets: login result, world and channel list, character list and redirect.
 */
public final class LoginPackets {

    private LoginPackets() {
    }

    // Native channel painter120CBD0 forwards this value as the CopyEx width.
    // Use one pixel for an idle local channel; zero can request the natural width.
    private static final int IDLE_CHANNEL_WIDTH = 1;

    /** Server heartbeat; the client answers with PONG. */
    public static byte[] getPing() {
        return new PacketWriter().opcode(SendOpcode.PING).bytes();
    }

    /** S2C 0x31 zero/no-data completion of the startup update check. */
    public static byte[] startupUpdateComplete() {
        return new PacketWriter().opcode(SendOpcode.STARTUP_UPDATE_COMPLETE).u8(0).bytes();
    }

    /** Selects the client's existing credential path before the optional DB login. */
    public static byte[] localLoginMode() {
        return new PacketWriter().opcode(SendOpcode.LOCAL_LOGIN_MODE).u8(0).bytes();
    }

    /** The original reader requires a nonempty string to return to the login stage. */
    public static byte[] returnToLogin(String message) {
        return new PacketWriter().opcode(SendOpcode.RETURN_TO_LOGIN).text(message).bytes();
    }

    public static byte[] result(int status, long accountId, String accountName) {
        return result(status, accountId, accountName, false);
    }

    public static byte[] result(int status, long accountId, String accountName, boolean gm) {
        if (status == BANNED) {
            // Status 2 carries the ban fields; without them the client reads past the packet.
            throw new IllegalArgumentException("Login status 2 needs getBan");
        }
        // 1BD0200: status, message, account-state, reserved DWORD.
        PacketWriter w = new PacketWriter().opcode(SendOpcode.LOGIN_STATUS).u8(status).text("").u8(0).u32(0);
        if (status != 0) {
            return w.bytes();
        }
        if (accountId < 1 || accountId > 0xffffffffL) {
            throw new IllegalArgumentException("Account ID outside client u32 range");
        }
        // Exact reader sequence of success branch at LABEL115. Defaults remain experimental.
        w.text(accountName).u64(0).u32(accountId).u8(0).u32(gm ? GameMasters.CLIENT_FLAG : 0).u32(0).u8(0).text("")
         .u32(0).u8(0).u8(0).u64(125911584000000000L).u64(0).u32(0).text("").u32(0).u8(0).u8(0).u8(0).u64(0).text("");
        return w.bytes();
    }

    /** LOGIN_STATUS status of a banned account (MoopleDEV getPermBan/getTempBan). */
    public static final int BANNED = 2;
    /**
     * Ban date for a permanent ban: 2080-01-01T00:00:00Z (year > 2079 triggers permanent text in 1B3C293).
     * Only a display value: the server keeps a permanent ban as accounts.banned.
     */
    public static final long PERMANENT_BAN_FILETIME = 151_157_664_000_000_000L;

    /** Windows FILETIME of a UTC instant. */
    public static long toFileTime(java.time.Instant instant) {
        return constants.ClassicFormulas.toFileTime(instant.toEpochMilli());
    }

    public static void sendWorldList(client.MapleClient c) throws java.io.IOException {
        for (int world = 0; world < ServerConstants.WORLD_CLIENT_IDS.length; world++) {
            c.announce(world(world), "local_world_list");
        }
        c.announce(endWorlds(), "world_list_complete");
    }

    /**
     * LOGIN_STATUS status 2 for client 18.11 (1B3BF80): status, login text (empty), account state, reserved DWORD,
     * then for status 2 the reason code (1B3C207), the ban date as FILETIME (1B3C21E) and the ban message
     * (1B3C22A), which the dialog shows. Reason 0 skips the dialog (1B3C230), so 1..127 (accounts.greason); the
     * Autoban uses 1. Other codes have own client meanings (21..60 become 12, 99/199 are password/PIN messages).
     * No account fields follow.
     */
    public static byte[] getBan(int reasonCode, long untilFileTime, String publicReason) {
        if (reasonCode < 1 || reasonCode > 127) {
            throw new IllegalArgumentException("Unsupported ban reason code");
        }
        if (publicReason == null) {
            throw new IllegalArgumentException("Missing public ban reason");
        }
        if (untilFileTime <= 0) {
            throw new IllegalArgumentException("Invalid ban FILETIME");
        }
        return new PacketWriter().opcode(SendOpcode.LOGIN_STATUS).u8(BANNED).text("").u8(0).u32(0)
                .u8(reasonCode).u64(untilFileTime).text(publicReason).bytes();
    }

    /**
     * MoopleDEV getPermBan: the ban dialog of a permanent ban. Unlike MoopleDEV (which always writes reason 0), the
     * reason is sent, because reason 0 suppresses the dialog of client 18.11; the x64 packet also carries the text.
     */
    public static byte[] getPermBan(int reason, String publicReason) {
        return getBan(reason, PERMANENT_BAN_FILETIME, publicReason);
    }

    /**
     * MoopleDEV getTempBan: status 2, greason (0x141B3C207), FILETIME (0x141B3C21E; year < 2079 @ 0x141B3C293 shows
     * SP[1998] UTC expiry) and message (empty -> client SP[5817]/SP[5818] @ 0x141B3C5B7).
     */
    public static byte[] getTempBan(long timestampTill, int reason, String publicReason) {
        return getBan(reason, toFileTime(java.time.Instant.ofEpochMilli(timestampTill)), publicReason);
    }

    private static String worldMessage(int index) {
        String event = ServerConstants.EVENT_MESSAGES[index];
        String server = ServerConstants.SERVER_MESSAGES[index];
        return server.isEmpty() ? event : event.isEmpty() ? server : event + "\n" + server;
    }

    public static byte[] world() {
        return world(0);
    }

    /**
     * WORLD_LIST for one configured world (MoopleDEV getServerList), one packet per world, then
     * {@link #endWorlds}. Native 1BD1CC0: u8 client world ID (1BD1D11, signed), name, flag, message, then
     * the channels (name, load, the same world ID, channel index, two flags).
     */
    public static byte[] world(int index) {
        ServerConstants.getProperties();
        int id = ServerConstants.WORLD_CLIENT_IDS[index];
        String name = ServerConstants.WORLD_NAMES[index];
        PacketWriter w = new PacketWriter().opcode(SendOpcode.WORLD_LIST).u8(id).text(name)
                                           .u8(ServerConstants.WORLD_FLAGS[index]).text(worldMessage(index)).u8(0)
                                           .u8(ClassicLogin.channelCount());
        for (int channel = 0; channel < ClassicLogin.channelCount(); channel++) {
            w.text(name + "-" + (channel + 1)).u32(IDLE_CHANNEL_WIDTH).u8(id).u8(channel).u8(0).u8(0);
        }
        return w.u16(0).u32(0).u8(0).bytes();
    }

    // Negative preferred-world identifier leaves the choice to the user.
    public static byte[] endWorlds() {
        return endWorlds(-1);
    }

    public static byte[] endWorlds(int selectedWorld) {
        return new PacketWriter().opcode(SendOpcode.WORLD_LIST).u8(255).u8(0).u8(0).u32(selectedWorld).bytes();
    }

    // Native1BD25A0: result,u16-string,world identifier,reserved DWORD.
    public static byte[] worldCheck(long world) {
        return new PacketWriter().opcode(SendOpcode.WORLD_CHECK_RESULT).u8(0).text("").u32(world).u32(0).bytes();
    }

    // 1BCB570: world ID, zero-count960560 list, channel count, then load/status.
    // Status0 marks each channel available and calls the native world/channel view.
    public static byte[] channelStatus(long world) {
        PacketWriter w = new PacketWriter().opcode(SendOpcode.CHANNEL_STATUS).u32(world).u32(0).u8(ClassicLogin.channelCount());
        for (int i = 0; i < ClassicLogin.channelCount(); i++) {
            w.u32(IDLE_CHANNEL_WIDTH).u8(0);
        }
        return w.bytes();
    }

    // Native1BD10B0: refresh account state and release selection wait without
    // the phase3 transition performed by1BD2A40. Live BC pairing under validation.
    public static byte[] worldAccount(long id, String name) {
        return worldAccount(id, name, false);
    }

    public static byte[] worldAccount(long id, String name, boolean gm) {
        return new PacketWriter().opcode(SendOpcode.WORLD_ACCOUNT).u8(0).text("").u32(id).u8(0)
                                 .u32(gm ? GameMasters.CLIENT_FLAG : 0).u32(0).u8(0).text("").u8(0).u8(0)
                                 .u64(125911584000000000L).text(name).u64(0).u32(0).u64(0).text("").u32(0).u8(0).u8(0)
                                 .u8(0).text("").bytes();
    }

    // 1BD2A40 success path, including zero-count1114C70/11137E0 collections.
    // Semantic defaults remain experimental until confirmed by the real client.
    public static byte[] characters(int world, int channel, List<byte[]> records, int slots) {
        // world is the internal world (characters.world); the packet carries its client ID.
        if (world < 0 || world >= ServerConstants.WORLD_CLIENT_IDS.length || channel < 0 || channel >= ClassicLogin.channelCount()) {
            throw new IllegalArgumentException("Unconfigured world/channel");
        }
        if (slots < 0 || slots > 255 || records.size() > slots) {
            throw new IllegalArgumentException("Account character slot limit");
        }
        PacketWriter w = new PacketWriter().opcode(SendOpcode.CHARACTER_LIST).u8(0).text("").u8(0)
                                           .u64(132537600000000000L).u32(ServerConstants.WORLD_CLIENT_IDS[world]).u32(channel).u32(0).u32(0).u32(0).u32(slots)
                                           .u8(0).u32(0).u32(0).u32(0).u8(records.size());
        for (byte[] record : records) {
            if (record.length < 455) {
                throw new IllegalArgumentException("Incomplete native character record");
            }
            w.raw(record);
        }
        // 1BD3242/3255: stage+DC and+E0. Create gate1BCA7C2 requires
        // +DC==1 and+E0!=0; zero values silently disable the original flow.
        return w.u8(1).u8(1).u32(slots).u8(0).u8(0).u8(0).u8(0).u8(0).u32(0).bytes();
    }

    public static byte[] creationFailure(int status) {
        if (status == 0) {
            throw new IllegalArgumentException("Failure status required");
        }
        return new PacketWriter().opcode(SendOpcode.CREATE_CHARACTER_RESULT).u8(status).bytes();
    }

    public static byte[] deletionResult(long characterId, boolean deleted) {
        // Native 1BD6B00: status 0 removes the ID; status 6 clears waiting and reports failure.
        return new PacketWriter().opcode(SendOpcode.DELETE_CHARACTER_RESULT).u32(characterId).u8(deleted ? 0 : 6).bytes();
    }

    public static byte[] creationOpenResult() {
        // Native1BDB960: status0, extra byte; transition to phase4. A8 pairing
        // inferred from native new-character flow, pending real UI validation.
        return new PacketWriter().opcode(SendOpcode.CHARACTER_CREATION_OPENED).u8(0).u8(0).bytes();
    }

    public static byte[] nameResult(String name, boolean exists) {
        // Original1BD60E0: string16 followed by status. Native table1BD6A78:
        // 0 -> availableName;122 -> alreadyUsedName. Availability is not reservation.
        return new PacketWriter().opcode(SendOpcode.CHARACTER_NAME_RESULT).text(name).u8(exists ? 122 : 0).bytes();
    }

    public static byte[] redirect(long characterId, int port, long token, long seed) {
        if (characterId < 1 || characterId > 0xffffffffL || port < 1 || port > 65535 || token < 0 || token > 0xffffffffL || seed < 0 || seed > 0xffffffffL) {
            throw new IllegalArgumentException("Invalid local redirect ID, port, token or seed");
        }
        ByteBuffer out = ByteBuffer.allocate(62).order(ByteOrder.LITTLE_ENDIAN);
        out.putShort((short) SendOpcode.CHANNEL_REDIRECT.getValue()).put((byte) 0).putShort((short) 0).put((byte) 0);
        out.put((byte) 1).put(new byte[] { 127, 0, 0, 1 }).putShort((short) port);
        // ID, A/B/C.
        out.putInt((int) characterId).putInt(0).putInt(0).putInt(0);
        // Flags, D, E.
        out.put((byte) 0).putInt(0).put((byte) 0);
        out.put((byte) 0).putInt(0).put((byte) 0).put((byte) 0).putLong(0);
        // Native 1BD9CF0..1BD9D5F transforms the four-byte token in-place.
        long encoded = (((token ^ 0xaaaabbbbL) - (seed >>> 7) - 916395085L) ^ seed) & 0xffffffffL;
        out.putInt((int) seed).putInt(4).putInt((int) encoded);
        if (out.position() != out.capacity()) {
            throw new AssertionError("Redirect layout size");
        }
        return out.array();
    }
}
