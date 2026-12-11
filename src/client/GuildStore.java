// Credits: NagasakiGG
package client;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import tools.DatabaseConnection;

/**
 * Guild records (table guilds) and memberships (characters.guildid / guildrank). Changes run in the caller's
 * transaction and lock the rows they check, like MesoStore.
 */
public final class GuildStore {

    /** MoopleDEV guild ranks: 1 = master, 2 = jr. master, 3..5 = members. */
    public static final int RANK_MASTER = 1, RANK_MEMBER = 5, RANKS = 5;
    /** MSCW 3.0 (meowDB): a new guild has 20 places, Mariel adds 5 at a time up to 200. */
    public static final int DEFAULT_CAPACITY = 20, CAPACITY_STEP = 5, MAX_CAPACITY = 200;

    /** Rank permission bits in the order of the client's rank grid (0x1430FB208). */
    public static final int PERM_INVITE = 0x01, PERM_RANKS = 0x04, PERM_EMBLEM = 0x08, PERM_EXPEL = 0x10,
            PERM_NOTICE = 0x20, PERM_MANAGEMENT = 0x2000;
    public static final int PERM_ALL = PERM_INVITE | PERM_RANKS | PERM_EMBLEM | PERM_EXPEL | PERM_NOTICE | PERM_MANAGEMENT;

    /** Name given to a dormant guild; founders cannot choose it (it would never count as dormant again). */
    public static final String DORMANT_NAME = "Dormant[0-9]{5}";

    /** Client result codes (0x00AA/0x10 -> 0x142C51FA0). */
    public static final int NOT_ALLOWED = 1, GUILD_FULL = 2, NOT_ONLINE = 3, ALREADY_IN_GUILD = 4, LEVEL_TOO_LOW = 5,
            NAME_TAKEN = 7, NAME_INVALID = 8, NOT_ENOUGH_MESOS = 9, MASTER_ONLY = 10, HAS_MEMBERS = 11, NOT_FOUND = 12,
            TRY_AGAIN = 13, CANNOT_PROCESS = 14, NOT_IN_GUILD = 16, NOT_TO_MEMBER = 17, RANK_NAME_TAKEN = 18,
            TEXT_INVALID = 21;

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
        public final long leader, createdMillis, tagExpiresMillis, lastActiveMillis;
        public final String name, description;
        public final List<String> rankTitles, notices;
        private final int[] rankPerms = new int[RANKS];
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
            List<String> titles = new ArrayList<>();
            for (int rank = 1; rank <= RANKS; rank++) {
                titles.add(row.getString("rank" + rank + "title"));
                rankPerms[rank - 1] = row.getInt("rank" + rank + "perms");
            }
            rankTitles = Collections.unmodifiableList(titles);
            List<String> texts = new ArrayList<>();
            for (int i = 1; i <= 3; i++) {
                texts.add(row.getString("notice" + i));
            }
            notices = Collections.unmodifiableList(texts);
            description = row.getString("description");
            Timestamp tag = row.getTimestamp("tagExpires");
            tagExpiresMillis = tag == null ? 0 : tag.getTime();
            lastActiveMillis = row.getTimestamp("lastActive").getTime();
            createdMillis = row.getTimestamp("created").getTime();
            this.members = Collections.unmodifiableList(members);
        }

        /** Permission word of rank 1..5. */
        public int rankPerms(int rank) {
            return rankPerms[rank - 1];
        }

        public Member member(long characterId) {
            for (Member member : members) {
                if (member.id == characterId) {
                    return member;
                }
            }
            return null;
        }

        public boolean tagActive(long nowMillis) {
            return tagExpiresMillis > nowMillis;
        }
    }

    /** What other players see of a character's guild: name, emblem and the paid Guild Tag that shows them. */
    public static final class NameTag {

        public static final NameTag NONE = new NameTag(0, "", 0, 0, 0, 0, 0);

        public final int guildId, logoBG, logoBGColor, logo, logoColor;
        public final String name;
        public final long tagExpiresMillis;

        private NameTag(int guildId, String name, int logoBG, int logoBGColor, int logo, int logoColor, long tagExpiresMillis) {
            this.guildId = guildId;
            this.name = name;
            this.logoBG = logoBG;
            this.logoBGColor = logoBGColor;
            this.logo = logo;
            this.logoColor = logoColor;
            this.tagExpiresMillis = tagExpiresMillis;
        }

        public static NameTag of(Guild guild) {
            return guild == null ? NONE : new NameTag(guild.id, guild.name, guild.logoBG, guild.logoBGColor, guild.logo,
                    guild.logoColor, guild.tagExpiresMillis);
        }

        public boolean shown(long nowMillis) {
            return guildId != 0 && tagExpiresMillis > nowMillis;
        }
    }

    /** Outcome of a change: the guild, the new meso amount (-1 = unchanged), or the client's result code. */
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

        static Change done(int guildId) {
            return new Change(guildId, -1, 0);
        }
    }

    /** The acting character's locked membership and guild row. */
    private static final class Actor {

        final long id;
        final int guildId, rank, level, world;
        long leader;
        int capacity, perms;

        Actor(long id, int guildId, int rank, int level, int world) {
            this.id = id;
            this.guildId = guildId;
            this.rank = rank;
            this.level = level;
            this.world = world;
        }

        boolean may(int permission) {
            return rank == RANK_MASTER || (perms & permission) == permission;
        }
    }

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

    /** Locks the character and, if it has one, its guild row. */
    private static Actor actor(Connection c, long characterId) throws SQLException {
        Actor actor;
        try (PreparedStatement s = c.prepareStatement(
                "SELECT guildid, guildrank, level, world FROM characters WHERE id=? FOR UPDATE")) {
            s.setLong(1, characterId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    throw new SQLException("Character is missing");
                }
                actor = new Actor(characterId, r.getInt(1), r.getInt(2), r.getInt(3), r.getInt(4));
            }
        }
        if (actor.guildId == 0) {
            return actor;
        }
        int rank = Math.max(RANK_MASTER, Math.min(RANKS, actor.rank));
        try (PreparedStatement s = c.prepareStatement(
                "SELECT leader, capacity, rank" + rank + "perms FROM guilds WHERE guildid=? FOR UPDATE")) {
            s.setInt(1, actor.guildId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    return new Actor(characterId, 0, RANK_MEMBER, actor.level, actor.world);
                }
                actor.leader = r.getLong(1);
                actor.capacity = r.getInt(2);
                actor.perms = r.getInt(3);
            }
        }
        return actor;
    }

    /** Locks another member of the guild and returns its rank, or 0 if it is not a member. */
    private static int memberRank(Connection c, int guildId, long characterId) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT guildid, guildrank FROM characters WHERE id=? FOR UPDATE")) {
            s.setLong(1, characterId);
            try (ResultSet r = s.executeQuery()) {
                return r.next() && r.getInt(1) == guildId ? r.getInt(2) : 0;
            }
        }
    }

    private static int memberCount(Connection c, int guildId) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM characters WHERE guildid=?")) {
            s.setInt(1, guildId);
            try (ResultSet r = s.executeQuery()) {
                r.next();
                return r.getInt(1);
            }
        }
    }

    private static void setMembership(Connection c, long characterId, int guildId, int rank) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("UPDATE characters SET guildid=?, guildrank=? WHERE id=?")) {
            s.setInt(1, guildId);
            s.setInt(2, rank);
            s.setLong(3, characterId);
            s.executeUpdate();
        }
    }

    /** MoopleDEV createGuild + gainMeso(-fee): the founder becomes rank 1 of the new guild. */
    public static Change create(Connection c, long founderId, String name, long fee, int minLevel) throws SQLException {
        Actor founder = actor(c, founderId);
        if (founder.guildId != 0) {
            return Change.failed(ALREADY_IN_GUILD);
        }
        if (founder.level < minLevel) {
            return Change.failed(LEVEL_TOO_LOW);
        }
        try (PreparedStatement s = c.prepareStatement("SELECT guildid FROM guilds WHERE world=? AND name=? FOR UPDATE")) {
            s.setInt(1, founder.world);
            s.setString(2, name);
            try (ResultSet r = s.executeQuery()) {
                // A dormant guild gives up its name (meowDB).
                if (r.next() && !renameIfDormant(c, r.getInt(1), System.currentTimeMillis())) {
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
            s.setInt(1, founder.world);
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
        setMembership(c, founderId, guildId, RANK_MASTER);
        return new Change(guildId, meso, 0);
    }

    /** Emblem change by the master or a rank with the emblem permission; all zero removes the emblem. */
    public static Change changeEmblem(Connection c, long characterId, int logoBG, int logoBGColor, int logo, int logoColor, long fee)
            throws SQLException {
        Actor actor = actor(c, characterId);
        if (actor.guildId == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        if (!actor.may(PERM_EMBLEM)) {
            return Change.failed(NOT_ALLOWED);
        }
        long meso = -1;
        if (fee > 0) {
            meso = MesoStore.gainMeso(c, characterId, -fee);
            if (meso < 0) {
                return Change.failed(NOT_ENOUGH_MESOS);
            }
        }
        try (PreparedStatement s = c.prepareStatement(
                "UPDATE guilds SET logoBG=?, logoBGColor=?, logo=?, logoColor=? WHERE guildid=?")) {
            s.setInt(1, logoBG);
            s.setInt(2, logoBGColor);
            s.setInt(3, logo);
            s.setInt(4, logoColor);
            s.setInt(5, actor.guildId);
            s.executeUpdate();
        }
        return new Change(actor.guildId, meso, 0);
    }

    /** Whether the inviter may invite into its guild now (permission and a free place). */
    public static Change checkInvite(Connection c, long inviterId) throws SQLException {
        Actor actor = actor(c, inviterId);
        if (actor.guildId == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        if (!actor.may(PERM_INVITE)) {
            return Change.failed(NOT_ALLOWED);
        }
        if (memberCount(c, actor.guildId) >= actor.capacity) {
            return Change.failed(GUILD_FULL);
        }
        return Change.done(actor.guildId);
    }

    /** An accepted invitation: the character joins with the lowest rank if there is room. */
    public static Change join(Connection c, long characterId, int guildId, int minLevel) throws SQLException {
        Actor actor = actor(c, characterId);
        if (actor.guildId != 0) {
            return Change.failed(ALREADY_IN_GUILD);
        }
        if (actor.level < minLevel) {
            return Change.failed(LEVEL_TOO_LOW);
        }
        int capacity;
        try (PreparedStatement s = c.prepareStatement("SELECT capacity FROM guilds WHERE guildid=? FOR UPDATE")) {
            s.setInt(1, guildId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    return Change.failed(NOT_FOUND);
                }
                capacity = r.getInt(1);
            }
        }
        if (memberCount(c, guildId) >= capacity) {
            return Change.failed(GUILD_FULL);
        }
        setMembership(c, characterId, guildId, RANK_MEMBER);
        return Change.done(guildId);
    }

    /** The master must hand over the guild or dissolve it instead. */
    public static Change leave(Connection c, long characterId) throws SQLException {
        Actor actor = actor(c, characterId);
        if (actor.guildId == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        if (actor.leader == characterId) {
            return Change.failed(NOT_ALLOWED);
        }
        setMembership(c, characterId, 0, RANK_MEMBER);
        return Change.done(actor.guildId);
    }

    /** Only a lower rank can be expelled (client texts SP 353..355). */
    public static Change expel(Connection c, long actorId, long targetId) throws SQLException {
        Actor actor = actor(c, actorId);
        if (actor.guildId == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        if (!actor.may(PERM_EXPEL)) {
            return Change.failed(NOT_ALLOWED);
        }
        int rank = memberRank(c, actor.guildId, targetId);
        if (rank == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        if (rank <= actor.rank || targetId == actor.leader) {
            return Change.failed(NOT_TO_MEMBER);
        }
        setMembership(c, targetId, 0, RANK_MEMBER);
        return Change.done(actor.guildId);
    }

    /** Promote or demote a lower rank by one step, never to the actor's own rank (only the master sets rank 2). */
    public static Change changeRank(Connection c, long actorId, long targetId, int newRank) throws SQLException {
        Actor actor = actor(c, actorId);
        if (actor.guildId == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        if (!actor.may(PERM_RANKS)) {
            return Change.failed(NOT_ALLOWED);
        }
        int rank = memberRank(c, actor.guildId, targetId);
        if (rank == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        if (newRank < 2 || newRank > RANKS || Math.abs(newRank - rank) != 1 || rank <= actor.rank || newRank <= actor.rank) {
            return Change.failed(NOT_TO_MEMBER);
        }
        setMembership(c, targetId, actor.guildId, newRank);
        return Change.done(actor.guildId);
    }

    /** The master hands the guild to a member and becomes rank 2. */
    public static Change transferMaster(Connection c, long actorId, long targetId) throws SQLException {
        Actor actor = actor(c, actorId);
        if (actor.guildId == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        if (actor.leader != actorId) {
            return Change.failed(MASTER_ONLY);
        }
        if (targetId == actorId || memberRank(c, actor.guildId, targetId) == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        try (PreparedStatement s = c.prepareStatement("UPDATE guilds SET leader=? WHERE guildid=?")) {
            s.setLong(1, targetId);
            s.setInt(2, actor.guildId);
            s.executeUpdate();
        }
        setMembership(c, actorId, actor.guildId, 2);
        setMembership(c, targetId, actor.guildId, RANK_MASTER);
        return Change.done(actor.guildId);
    }

    /** Rank titles (empty = the client's default, distinct otherwise) and permissions; rank 1 keeps all. */
    public static Change setRanks(Connection c, long actorId, String[] titles, int[] perms) throws SQLException {
        Actor actor = actor(c, actorId);
        if (actor.guildId == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        if (!actor.may(PERM_MANAGEMENT)) {
            return Change.failed(NOT_ALLOWED);
        }
        for (int i = 0; i < RANKS; i++) {
            for (int j = i + 1; j < RANKS; j++) {
                if (!titles[i].isEmpty() && titles[i].equalsIgnoreCase(titles[j])) {
                    return Change.failed(RANK_NAME_TAKEN);
                }
            }
        }
        StringBuilder sql = new StringBuilder("UPDATE guilds SET ");
        for (int rank = 1; rank <= RANKS; rank++) {
            sql.append("rank").append(rank).append("title=?, rank").append(rank).append("perms=?, ");
        }
        sql.setLength(sql.length() - 2);
        sql.append(" WHERE guildid=?");
        try (PreparedStatement s = c.prepareStatement(sql.toString())) {
            int index = 1;
            for (int i = 0; i < RANKS; i++) {
                s.setString(index++, titles[i]);
                s.setInt(index++, i == 0 ? PERM_ALL : perms[i] & PERM_ALL);
            }
            s.setInt(index, actor.guildId);
            s.executeUpdate();
        }
        return Change.done(actor.guildId);
    }

    /** The three notices and the guild description. */
    public static Change setNotices(Connection c, long actorId, String[] notices, String description) throws SQLException {
        Actor actor = actor(c, actorId);
        if (actor.guildId == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        if (!actor.may(PERM_NOTICE)) {
            return Change.failed(NOT_ALLOWED);
        }
        try (PreparedStatement s = c.prepareStatement(
                "UPDATE guilds SET notice1=?, notice2=?, notice3=?, description=? WHERE guildid=?")) {
            s.setString(1, notices[0]);
            s.setString(2, notices[1]);
            s.setString(3, notices[2]);
            s.setString(4, description);
            s.setInt(5, actor.guildId);
            s.executeUpdate();
        }
        return Change.done(actor.guildId);
    }

    /** Only the master of a guild without other members can dissolve it. */
    public static Change dissolve(Connection c, long actorId) throws SQLException {
        Actor actor = actor(c, actorId);
        if (actor.guildId == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        if (actor.leader != actorId) {
            return Change.failed(MASTER_ONLY);
        }
        if (memberCount(c, actor.guildId) > 1) {
            return Change.failed(HAS_MEMBERS);
        }
        setMembership(c, actorId, 0, RANK_MEMBER);
        try (PreparedStatement s = c.prepareStatement("DELETE FROM guilds WHERE guildid=?")) {
            s.setInt(1, actor.guildId);
            s.executeUpdate();
        }
        return Change.done(actor.guildId);
    }

    /** Mariel: the master buys the next 5 places; the fee was quoted for the capacity at the offer. */
    public static Change expand(Connection c, long actorId, int quotedCapacity, long fee) throws SQLException {
        Actor actor = actor(c, actorId);
        if (actor.guildId == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        if (actor.leader != actorId) {
            return Change.failed(MASTER_ONLY);
        }
        if (actor.capacity != quotedCapacity || actor.capacity >= MAX_CAPACITY) {
            return Change.failed(CANNOT_PROCESS);
        }
        long meso = MesoStore.gainMeso(c, actorId, -fee);
        if (meso < 0) {
            return Change.failed(NOT_ENOUGH_MESOS);
        }
        try (PreparedStatement s = c.prepareStatement("UPDATE guilds SET capacity=? WHERE guildid=?")) {
            s.setInt(1, Math.min(MAX_CAPACITY, actor.capacity + CAPACITY_STEP));
            s.setInt(2, actor.guildId);
            s.executeUpdate();
        }
        return new Change(actor.guildId, meso, 0);
    }

    /** Inky: the master buys the guild tag for some days; a running tag is extended. */
    public static Change buyTag(Connection c, long actorId, int quotedCapacity, long fee, int days) throws SQLException {
        Actor actor = actor(c, actorId);
        if (actor.guildId == 0) {
            return Change.failed(NOT_IN_GUILD);
        }
        if (actor.leader != actorId) {
            return Change.failed(MASTER_ONLY);
        }
        if (actor.capacity != quotedCapacity) {
            return Change.failed(CANNOT_PROCESS);
        }
        long meso = MesoStore.gainMeso(c, actorId, -fee);
        if (meso < 0) {
            return Change.failed(NOT_ENOUGH_MESOS);
        }
        try (PreparedStatement s = c.prepareStatement("UPDATE guilds SET tagExpires=TIMESTAMPADD(DAY, ?, "
                + "GREATEST(COALESCE(tagExpires, CURRENT_TIMESTAMP), CURRENT_TIMESTAMP)) WHERE guildid=?")) {
            s.setInt(1, days);
            s.setInt(2, actor.guildId);
            s.executeUpdate();
        }
        return new Change(actor.guildId, meso, 0);
    }

    /** A member of the given level or more is online: the guild counts as active (meowDB dormancy rule). */
    public static void touch(long characterId, int minLevel) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("UPDATE guilds g JOIN characters ch ON ch.guildid=g.guildid "
                     + "SET g.lastActive=CURRENT_TIMESTAMP WHERE ch.id=? AND ch.level>=?")) {
            s.setLong(1, characterId);
            s.setInt(2, minLevel);
            s.executeUpdate();
        }
    }

    /** Days without an active member after which a guild is dormant: 30, or 60 with more than 20 members. */
    public static int dormantDays(int members) {
        return members > DEFAULT_CAPACITY ? 60 : 30;
    }

    /** Renames the guild to a random free name if it is dormant; true if it was renamed. */
    public static boolean renameIfDormant(Connection c, int guildId, long nowMillis) throws SQLException {
        int world;
        long lastActive;
        try (PreparedStatement s = c.prepareStatement("SELECT world, lastActive, name FROM guilds WHERE guildid=? FOR UPDATE")) {
            s.setInt(1, guildId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next() || r.getString(3).matches(DORMANT_NAME)) {
                    return false;
                }
                world = r.getInt(1);
                lastActive = r.getTimestamp(2).getTime();
            }
        }
        if (nowMillis - lastActive < dormantDays(memberCount(c, guildId)) * 86_400_000L) {
            return false;
        }
        for (int attempt = 0; attempt < 20; attempt++) {
            String name = "Dormant" + (10000 + ThreadLocalRandom.current().nextInt(90000));
            try (PreparedStatement s = c.prepareStatement("SELECT 1 FROM guilds WHERE world=? AND name=? FOR UPDATE")) {
                s.setInt(1, world);
                s.setString(2, name);
                try (ResultSet r = s.executeQuery()) {
                    if (r.next()) {
                        continue;
                    }
                }
            }
            // The guild stays dormant until a member of level 25+ is online again (touch).
            try (PreparedStatement s = c.prepareStatement("UPDATE guilds SET name=? WHERE guildid=?")) {
                s.setString(1, name);
                s.setInt(2, guildId);
                s.executeUpdate();
            }
            return true;
        }
        return false;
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
