package client;

import constants.ItemConstants;
import java.security.SecureRandom;
import java.io.IOException;
import constants.ClassicJobs;
import constants.ServerConstants;
import provider.MapleData;
import provider.MapleDataTool;
import server.MapleItemInformationProvider;
import java.sql.*;
import java.util.*;
import tools.DatabaseConnection;

/**
 * Local operator provisioning; authoritative permissions never come from a client.
 */
public final class GameMasters {

    public static final int CLIENT_FLAG = 0x10;

    private GameMasters() {
    }

    static final class Role {

        final boolean gm;

        Role(boolean gm) {
            this.gm = gm;
        }
    }

    static Role role(Connection c, long id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT gm FROM accounts WHERE id=? FOR UPDATE")) {
            s.setLong(1, id);
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? new Role(r.getBoolean(1)) : new Role(false);
            }
        }
    }

    public static boolean enabled(long id) throws Exception {
        try (Connection c = DatabaseConnection.getConnection();
            PreparedStatement s = c.prepareStatement("SELECT gm FROM accounts WHERE id=? AND banned=FALSE")) {
            s.setLong(1, id);
            try (ResultSet r = s.executeQuery()) {
                return r.next() && r.getBoolean(1);
            }
        }
    }

    static int creationJob() throws SQLException {
        try {
            int job = Integer.parseInt(ServerConstants.getProperties().getProperty("gm.character.job", Integer.toString(ServerConstants.GM_CHARACTER_JOB)).trim());
            if (job < 0 || job > 65535 || !ClassicJobs.available().containsKey(job)) {
                throw new IllegalArgumentException("GM job is absent from the installed Classic job catalog");
            }
            return job;
        } catch (IllegalArgumentException invalid) {
            throw new SQLException("Configure a valid gm.character.job", invalid);
        }
    }

    static Map<Integer, Integer> outfit() throws SQLException {
        String configured = ServerConstants.getProperties().getProperty("gm.character.equipment", ServerConstants.GM_CHARACTER_EQUIPMENT);
        if (configured == null) throw new SQLException("Configure gm.character.equipment as slot:item pairs");
        Map<Integer, Integer> outfit = new TreeMap<>();
        try {
            if (configured.trim().isEmpty()) return outfit;
            for (String entry : configured.split(",", -1)) {
                String[] pair = entry.trim().split(":", -1);
                if (pair.length != 2) throw new IllegalArgumentException("Expected slot:item");
                int slot = Integer.parseInt(pair[0].trim()), item = Integer.parseInt(pair[1].trim());
                String group, islot;
                switch (slot) {
                    case 1: group = "Cap"; islot = "Cp"; break;
                    case 5: group = ItemConstants.isLongcoat(item) ? "Longcoat" : "Coat"; islot = "Ma"; break;
                    case 6: group = "Pants"; islot = "Pn"; break;
                    case 7: group = "Shoes"; islot = "So"; break;
                    case 11: group = "Weapon"; islot = "Wp"; break;
                    default: throw new IllegalArgumentException("Unsupported GM creation equipment slot");
                }
                MapleItemInformationProvider items = MapleItemInformationProvider.getInstance();
                if (item < 1000000 || item > 1999999 || !items.hasCharacterAsset(group, item)) {
                    throw new IOException("GM outfit asset is absent");
                }
                MapleData info = items.getEquipInfo(group, item);
                if (info == null || !islot.equals(MapleDataTool.getValueText(info, "islot", "")) || MapleDataTool.getValueInt(info, "cash", 0) != 0 || outfit.put(slot, item) != null) {
                    throw new IllegalArgumentException("GM outfit must contain distinct matching ordinary equipment slots");
                }
            }
            return outfit;
        } catch (IOException | IllegalArgumentException invalid) {
            throw new SQLException("Invalid gm.character.equipment; verify installed WZ assets and slot:item pairs", invalid);
        }
    }

    public static void provision(String name) throws Exception {
        String supplied = System.getenv("MSCWP_ACCOUNT_PASSWORD");
        if (name == null || !name.matches("[A-Za-z0-9_]{3,24}") || supplied == null || supplied.length() < 7) {
            throw new IllegalArgumentException("Explicit local GM name and MSCWP_ACCOUNT_PASSWORD of at least7 characters" + " required");
        }
        char[] password = supplied.toCharArray();
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        try {
            DatabaseConnection.runTransaction(c -> {
                long id = 0;
                try (PreparedStatement s = c.prepareStatement("SELECT id FROM accounts WHERE name=? FOR UPDATE")) {
                    s.setString(1, name);
                    try (ResultSet r = s.executeQuery()) {
                        if (r.next()) {
                            id = r.getLong(1);
                        }
                    }
                }
                if (id == 0) {
                    try (PreparedStatement s = c.prepareStatement("INSERT INTO accounts(name,password) VALUES(?,?)", Statement.RETURN_GENERATED_KEYS)) {
                        s.setString(1, name);
                        s.setString(2, AccountStore.hash(password, salt));
                        s.executeUpdate();
                        try (ResultSet r = s.getGeneratedKeys()) {
                            if (!r.next()) {
                                throw new SQLException("Missing GM account ID");
                            }
                            id = r.getLong(1);
                        }
                    }
                } else if (AccountStore.authenticate(name, password).status != 0) {
                    throw new SQLException("Existing account must be enabled and match the explicitly supplied" + " password");
                }
                try (PreparedStatement s = c.prepareStatement("UPDATE accounts SET gm=TRUE WHERE id=?")) {
                    s.setLong(1, id);
                    s.executeUpdate();
                }
                System.out.println("GM account permissions granted: " + name + ".");
            });
        } finally {
            Arrays.fill(password, '\0');
            Arrays.fill(salt, (byte) 0);
        }
    }
}
