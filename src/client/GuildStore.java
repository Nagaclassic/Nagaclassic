// Credits: NagasakiGG
package client;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import tools.DatabaseConnection;

/**
 * Guild records (table guilds) and memberships (characters.guildid / guildrank). Changes run in the caller's
 * transaction and lock the rows they check, like MesoStore.
 */
public final class GuildStore {

    /** MoopleDEV guild ranks: 1 = master, 2 = jr. master, 3..5 = members. */
    public static final int RANK_MASTER = 1, RANK_MEMBER = 5;
    /** MSCW 3.0 (meowDB): a new guild has 20 places. */
    public static final int DEFAULT_CAPACITY = 20;

    public static final class Member {

        public final long id;
        public final String name;
        public final int job, level, rank;

        private Member(ResultSet row) throws SQLException {
            id = row.getLong("id");
            name = row.getString("name");
            job = row.getInt("job");
            level = row.getInt("level");
            rank = row.getInt("guildrank");
        }
    }

    public static final class Guild {

        public final int id, capacity, logoBG, logoBGColor, logo, logoColor;
        public final long leader, createdMillis;
        public final String name;
        public final List<Member> members;

        private Guild(ResultSet row, List<Member> members) throws SQLException {
            id = row.getInt("guildid");
            name = row.getString("name");
            leader = row.getLong("leader");
            capacity = row.getInt("capacity");
            logoBG = row.getInt("logoBG");
            logoBGColor = row.getInt("logoBGColor");
            logo = row.getInt("logo");
            logoColor = row.getInt("logoColor");
            createdMillis = row.getTimestamp("created").getTime();
            this.members = Collections.unmodifiableList(members);
        }
    }

    /** Outcome of a paid change: the new meso amount, or the client's guild result code (GuildPackets). */
    public static final class Change {

        public final int guildId, failure;
        public final long meso;

        private Change(int guildId, long meso, int failure) {
            this.guildId = guildId;
            this.meso = meso;
            this.failure = failure;
        }

        public boolean ok() {
            return failure == 0;
        }

        static Change failed(int failure) {
            return new Change(0, -1, failure);
        }
    }

    /** Client result codes (0x00AA/0x10 -> 0x142C51FA0). */
    public static final int NOT_ALLOWED = 1, ALREADY_IN_GUILD = 4, LEVEL_TOO_LOW = 5, NAME_TAKEN = 7, NAME_INVALID = 8,
            NOT_ENOUGH_MESOS = 9, MASTER_ONLY = 10, NOT_IN_GUILD = 16;

    private GuildStore() {
    }

    public static int guildId(long characterId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT guildid FROM characters WHERE id=?")) {
            s.setLong(1, characterId);
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? r.getInt(1) : 0;
            }
        }
    }

    public static int guildRank(long characterId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT guildrank FROM characters WHERE id=? AND guildid<>0")) {
            s.setLong(1, characterId);
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? r.getInt(1) : 0;
            }
        }
    }

    /** The guild with its members, or null. */
    public static Guild load(int guildId) throws SQLException {
        if (guildId <= 0) {
            return null;
        }
        try (Connection c = DatabaseConnection.getConnection()) {
            List<Member> members = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT id, name, job, level, guildrank FROM characters WHERE guildid=? ORDER BY guildrank, id")) {
                s.setInt(1, guildId);
                try (ResultSet r = s.executeQuery()) {
                    while (r.next()) {
                        members.add(new Member(r));
                    }
                }
            }
            try (PreparedStatement s = c.prepareStatement("SELECT * FROM guilds WHERE guildid=?")) {
                s.setInt(1, guildId);
                try (ResultSet r = s.executeQuery()) {
                    return r.next() ? new Guild(r, members) : null;
                }
            }
        }
    }

    /** MoopleDEV createGuild + gainMeso(-fee): the founder becomes rank 1 of the new guild. */
    public static Change create(Connection c, long founderId, String name, long fee, int minLevel) throws SQLException {
        int world, level, current;
        try (PreparedStatement s = c.prepareStatement("SELECT world, level, guildid FROM characters WHERE id=? FOR UPDATE")) {
            s.setLong(1, founderId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    throw new SQLException("Character is missing");
                }
                world = r.getInt(1);
                level = r.getInt(2);
                current = r.getInt(3);
            }
        }
        if (current != 0) {
            return Change.failed(ALREADY_IN_GUILD);
        }
        if (level < minLevel) {
            return Change.failed(LEVEL_TOO_LOW);
        }
        try (PreparedStatement s = c.prepareStatement("SELECT 1 FROM guilds WHERE world=? AND name=? FOR UPDATE")) {
            s.setInt(1, world);
            s.setString(2, name);
            try (ResultSet r = s.executeQuery()) {
                if (r.next()) {
                    return Change.failed(NAME_TAKEN);
                }
            }
        }
        long meso = MesoStore.gainMeso(c, founderId, -fee);
        if (meso < 0) {
            return Change.failed(NOT_ENOUGH_MESOS);
        }
        int guildId;
        try (PreparedStatement s = c.prepareStatement(
                "INSERT INTO guilds (world, name, leader, capacity) VALUES (?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
            s.setInt(1, world);
            s.setString(2, name);
            s.setLong(3, founderId);
            s.setInt(4, DEFAULT_CAPACITY);
            s.executeUpdate();
            try (ResultSet keys = s.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("Guild ID was not generated");
                }
                guildId = keys.getInt(1);
            }
        } catch (SQLIntegrityConstraintViolationException taken) {
            // A concurrent founder inserted the same name after the check above; the caller rolls back.
            return Change.failed(NAME_TAKEN);
        }
        try (PreparedStatement s = c.prepareStatement("UPDATE characters SET guildid=?, guildrank=? WHERE id=?")) {
            s.setInt(1, guildId);
            s.setInt(2, RANK_MASTER);
            s.setLong(3, founderId);
            s.executeUpdate();
        }
        return new Change(guildId, meso, 0);
    }

    /** MoopleDEV setGuildEmblem: only the master may change it; the fee is paid by the master. */
    public static Change changeEmblem(Connection c, long characterId, int logoBG, int logoBGColor, int logo, int logoColor, long fee)
            throws SQLException {
        int guildId;
        try (PreparedStatement s = c.prepareStatement("SELECT guildid FROM characters WHERE id=? FOR UPDATE")) {
            s.setLong(1, characterId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    throw new SQLException("Character is missing");
                }
                guildId = r.getInt(1);
            }
        }
        if (guildId == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        try (PreparedStatement s = c.prepareStatement("SELECT leader FROM guilds WHERE guildid=? FOR UPDATE")) {
            s.setInt(1, guildId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    return Change.failed(NOT_IN_GUILD);
                }
                if (r.getLong(1) != characterId) {
                    return Change.failed(MASTER_ONLY);
                }
            }
        }
        long meso = MesoStore.gainMeso(c, characterId, -fee);
        if (meso < 0) {
            return Change.failed(NOT_ENOUGH_MESOS);
        }
        try (PreparedStatement s = c.prepareStatement(
                "UPDATE guilds SET logoBG=?, logoBGColor=?, logo=?, logoColor=? WHERE guildid=?")) {
            s.setInt(1, logoBG);
            s.setInt(2, logoBGColor);
            s.setInt(3, logo);
            s.setInt(4, logoColor);
            s.setInt(5, guildId);
            s.executeUpdate();
        }
        return new Change(guildId, meso, 0);
    }

    /** Whether the character leads a guild (it cannot be deleted then). */
    static boolean isLeader(Connection c, long characterId) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT 1 FROM guilds WHERE leader=? FOR UPDATE")) {
            s.setLong(1, characterId);
            try (ResultSet r = s.executeQuery()) {
                return r.next();
            }
        }
    }
}
