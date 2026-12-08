// Credits: NagasakiGG
package client;

import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.sql.*;
import java.sql.Timestamp;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import tools.DatabaseConnection;
import tools.PacketIO;

/**
 * Account authentication and local account creation.
 */
public final class AccountStore {

    private AccountStore() {
    }

    public static String hash(char[] password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, 210000, 256);
        try {
            return "pbkdf2-sha256$210000$" + PacketIO.hex(salt) + "$" + PacketIO.hex(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());
        } finally {
            spec.clearPassword();
        }
    }

    public static final class LoginResult {

        public final int status;
        public final long id;
        public final String name;
        /** Set for status 2 (banned, password correct); null otherwise. */
        public final BanInfo ban;

        LoginResult(int status, long id, String name) {
            this(status, id, name, null);
        }

        LoginResult(int status, long id, String name, BanInfo ban) {
            this.status = status;
            this.id = id;
            this.name = name;
            this.ban = ban;
        }
    }

    /** Neutral player text for a ban stored without accounts.banmessage (older bans). */
    public static final String DEFAULT_BAN_MESSAGE = "Your account has been banned.";
    /** accounts.banmessage VARCHAR(512). */
    public static final int MAX_BAN_MESSAGE = 512;

    /**
     * What the login shows of a ban (MoopleDEV getPermBan/getTempBan): the client reason code (accounts.greason; 0
     * of older bans is shown as the Autoban code 1, since 0 suppresses the client dialog), the public text
     * (accounts.banmessage, never the evidence in banreason) and whether it is permanent. Only permanent bans
     * (accounts.banned) exist; tempban is neither set nor evaluated.
     */
    public static final class BanInfo {

        public final int reasonCode;
        public final String publicMessage;
        public final boolean permanent;
        /** Epoch millis when a temporary ban expires (0 for permanent bans). */
        public final long untilMillis;

        BanInfo(int reasonCode, String publicMessage, boolean permanent) {
            this(reasonCode, publicMessage, permanent, 0L);
        }

        BanInfo(int reasonCode, String publicMessage, boolean permanent, long untilMillis) {
            this.reasonCode = reasonCode;
            this.publicMessage = publicMessage;
            this.permanent = permanent;
            this.untilMillis = untilMillis;
        }

        /** From the stored columns; never lifts the ban. */
        static BanInfo stored(int greason, String banmessage) {
            int code = greason >= 1 && greason <= 127 ? greason : 1;
            String message = banmessage == null || banmessage.trim().isEmpty() ? DEFAULT_BAN_MESSAGE : banmessage;
            return new BanInfo(code, message, true, 0L);
        }

        /** Active temporary block (accounts.tempban > now). */
        static BanInfo temporary(int greason, String banmessage, long untilMillis) {
            int code = greason >= 1 && greason <= 127 ? greason : 1;
            String message = banmessage == null || banmessage.trim().isEmpty() ? DEFAULT_BAN_MESSAGE : banmessage;
            return new BanInfo(code, message, false, untilMillis);
        }
    }

    public static LoginResult authenticate(String name, char[] password) throws Exception {
        if (!name.matches("[A-Za-z0-9_]{3,24}")) {
            return new LoginResult(5, 0, "");
        }
        try (Connection c = DatabaseConnection.getConnection()) {
            return authenticate(c, name, password);
        }
    }

    private static LoginResult authenticate(Connection c, String name, char[] password) throws Exception {
        try (PreparedStatement s = c.prepareStatement("SELECT id,name,password,banned,greason,banmessage,tempban FROM accounts WHERE name=?")) {
            s.setString(1, name);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    return new LoginResult(5, 0, "");
                }
                String stored = r.getString(3);
                String[] parts = stored.split("\\$");
                if (parts.length != 4 || !parts[0].equals("pbkdf2-sha256") || !parts[1].equals("210000") || parts[2].length() != 32) {
                    throw new SQLException("Unsupported account hash format");
                }
                boolean ok = MessageDigest.isEqual(stored.getBytes("UTF-8"), hash(password, PacketIO.unhex(parts[2])).getBytes("UTF-8"));
                if (!ok) {
                    return new LoginResult(4, 0, "");
                }
                // Ban details only after the right password; the account stays logged out.
                if (r.getBoolean(4)) {
                    return new LoginResult(tools.packets.LoginPackets.BANNED, 0, "", BanInfo.stored(r.getInt(5), r.getString(6)));
                }
                Timestamp tempban = r.getTimestamp(7);
                if (tempban != null) {
                    long untilMillis = tempban.getTime();
                    if (untilMillis > System.currentTimeMillis()) {
                        return new LoginResult(tools.packets.LoginPackets.BANNED, 0, "",
                                BanInfo.temporary(r.getInt(5), r.getString(6), untilMillis));
                    }
                    try (PreparedStatement clear = c.prepareStatement("UPDATE accounts SET tempban=NULL WHERE id=? AND banned=FALSE")) {
                        clear.setLong(1, r.getLong(1));
                        clear.executeUpdate();
                    }
                }
                return new LoginResult(0, r.getLong(1), r.getString(2));
            }
        }
    }

    /** Account name of an existing, not banned or temp-blocked account, or null (login transition after logout). */
    public static String activeName(long accountId) throws Exception {
        try (Connection c = DatabaseConnection.getConnection();
            PreparedStatement s = c.prepareStatement("SELECT name,banned,tempban FROM accounts WHERE id=?")) {
            s.setLong(1, accountId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next() || r.getBoolean(2)) {
                    return null;
                }
                Timestamp tempban = r.getTimestamp(3);
                if (tempban != null && tempban.getTime() > System.currentTimeMillis()) {
                    return null;
                }
                return r.getString(1);
            }
        }
    }

    /**
     * MoopleDEV autoban/ban: sets banned, the evidence (banreason, for administration), the player text
     * (banmessage, shown at login) and the client reason code (greason, 1..127) in one statement. Throws when the
     * account does not exist or the update fails; a ban is never reported as stored without the row.
     */
    public static void ban(long accountId, String reason, String message, int greason) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection()) {
            ban(c, accountId, reason, message, greason);
        }
    }

    static void ban(Connection c, long accountId, String reason, String message, int greason) throws SQLException {
        if (greason < 1 || greason > 127) throw new SQLException("greason must be a client ban reason 1..127");
        if (message == null || message.trim().isEmpty() || message.length() > MAX_BAN_MESSAGE) {
            throw new SQLException("Ban message must have 1.." + MAX_BAN_MESSAGE + " characters");
        }
        try (PreparedStatement s = c.prepareStatement("UPDATE accounts SET banned=1,banreason=?,banmessage=?,greason=? WHERE id=?")) {
            s.setString(1, reason);
            s.setString(2, message);
            s.setInt(3, greason);
            s.setLong(4, accountId);
            if (s.executeUpdate() != 1) throw new SQLException("Account " + accountId + " to ban not found");
        }
    }

    /** Temporary account block (/block @ 0x142060C90): stores tempban expiry, greason (1..16), evidence and message. */
    public static void tempBan(long accountId, String reason, String message, int greason, long untilMillis) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection()) {
            tempBan(c, accountId, reason, message, greason, untilMillis);
        }
    }

    static void tempBan(Connection c, long accountId, String reason, String message, int greason, long untilMillis) throws SQLException {
        if (greason < 1 || greason > 127) throw new SQLException("greason must be a client ban reason 1..127");
        if (message == null || message.trim().isEmpty() || message.length() > MAX_BAN_MESSAGE) {
            throw new SQLException("Ban message must have 1.." + MAX_BAN_MESSAGE + " characters");
        }
        if (untilMillis <= System.currentTimeMillis()) {
            throw new SQLException("Temporary block expiry must be in the future");
        }
        try (PreparedStatement s = c.prepareStatement("UPDATE accounts SET tempban=?,banreason=?,banmessage=?,greason=? WHERE id=?")) {
            s.setTimestamp(1, new Timestamp(untilMillis));
            s.setString(2, reason);
            s.setString(3, message);
            s.setInt(4, greason);
            s.setLong(5, accountId);
            if (s.executeUpdate() != 1) throw new SQLException("Account " + accountId + " to block not found");
        }
    }

    public static void createAccount(String name) throws Exception {
        if (name == null || !name.matches("[A-Za-z0-9_]{3,24}")) {
            throw new IllegalArgumentException("Account name must contain 3-24 letters, digits or underscores");
        }
        String envPassword = System.getenv("MSCWP_ACCOUNT_PASSWORD");
        char[] password;
        boolean generated = false;
        if (envPassword != null) {
            password = envPassword.toCharArray();
        } else if (System.console() != null) {
            password = System.console().readPassword("Local account password (12+ characters): ");
        } else {
            byte[] bytes = new byte[18];
            new SecureRandom().nextBytes(bytes);
            password = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).toCharArray();
            generated = true;
        }
        if (password == null || password.length < 12) {
            throw new IllegalArgumentException("Password must have at least 12 characters");
        }
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        try {
            try (Connection c = DatabaseConnection.getConnection();
                PreparedStatement s = c.prepareStatement("INSERT INTO accounts (name,password) VALUES (?,?)")) {
                s.setString(1, name);
                s.setString(2, hash(password, salt));
                s.executeUpdate();
            }
            if (generated) {
                Path credentials = DatabaseConnection.getPrivatePath("credentials.txt");
                if (!Files.exists(credentials)) {
                    throw new IOException("Protected credentials file missing; configure credentials.txt or" + " provide MSCWP_ACCOUNT_PASSWORD");
                }
                Files.write(credentials, ("\nLocal account: " + name + "\nPassword: " + new String(password) + "\n").getBytes("UTF-8"), StandardOpenOption.APPEND);
            }
            System.out.println("Created account " + name + (generated ? "; generated password saved in the configured private" + " credentials.txt" : "") + ".");
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    public static int characterSlots(long accountId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
                PreparedStatement statement = connection.prepareStatement("SELECT characterslots FROM accounts WHERE id=? AND banned=FALSE")) {
            statement.setLong(1, accountId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) throw new SQLException("Enabled account not found");
                return validateCharacterSlots(row.getInt(1));
            }
        }
    }

    static int validateCharacterSlots(int slots) throws SQLException {
        if (slots < 0 || slots > 255) throw new SQLException("Account character slots exceed the protocol range");
        return slots;
    }

    public static boolean characterNameExists(String name) throws Exception {
        try (Connection c = DatabaseConnection.getConnection();
            PreparedStatement s = c.prepareStatement("SELECT id FROM characters WHERE name=?")) {
            s.setString(1, name);
            try (ResultSet r = s.executeQuery()) {
                return r.next();
            }
        }
    }
}
