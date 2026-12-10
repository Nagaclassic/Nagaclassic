package client;

import constants.ClassicJobs;
import java.sql.*;
import java.util.*;
import tools.DatabaseConnection;

/**
 * Character stats (STR/DEX/INT/LUK, level, job, HP/MP, EXP, AP, fame) as stored in characters: the shared
 * Snapshot read, GM stat changes, and the row locks and checks the other runtime stores use. GM authorization
 * is checked under database locks.
 */
public final class StatStore {

    private StatStore() {
    }

    public static final int MAX_STAT = 32_767;
    public static final long MAX_VITAL = 2_000_000_000L;

    public enum Failure {

        PERMISSION_DENIED,
        CHARACTER_NOT_FOUND,
        INVENTORY_FULL
    }

    public static final class StoreException extends SQLException {

        public final Failure reason;

        StoreException(Failure reason) {
            super(reason.name());
            this.reason = reason;
        }
    }

    /**
     * Only these enum-owned column identifiers may enter an UPDATE statement.
     */
    public enum Column {

        STR("`str`", 0, MAX_STAT),
        DEX("dex", 0, MAX_STAT),
        INT("`int`", 0, MAX_STAT),
        LUK("luk", 0, MAX_STAT),
        LEVEL("level", 1, 200),
        JOB("job", 0, 65535),
        HP("hp", 1, MAX_VITAL),
        MP("mp", 1, MAX_VITAL),
        EXPERIENCE("exp", 0, Long.MAX_VALUE),
        AP("ap", 0, MAX_STAT),
        NOCOOLTIME("noCooldown", 0, 1);

        private final String sql;
        private final long minimum, maximum;

        Column(String sql, long minimum, long maximum) {
            this.sql = sql;
            this.minimum = minimum;
            this.maximum = maximum;
        }

        void validate(long value) {
            if (value < minimum || value > maximum) {
                throw new IllegalArgumentException("Invalid " + name() + " value");
            }
        }
    }

    public static final class Snapshot {

        public final long characterId, experience;
        public final int strength, dexterity, intelligence, luck, level, job, hp, mp, maxHp, maxMp;
        public final int abilityPoints;
        public final boolean noCooldown;
        private final int[] skillPoints;
        /**
         * MoopleDEV getCurrentMaxHp/getCurrentMaxMp: the base maxima (characters.maxhp/maxmp, what the client
         * receives as maximum) plus the passive mhpR/mmpR percentages of the learned skills (the client adds
         * them itself). hp/mp are the real current values, 0..currentMax; costs and recovery work on them.
         */
        public final int currentMaxHp, currentMaxMp;
        public final int fame;

        private Snapshot(long characterId, int strength, int dexterity, int intelligence, int luck, int level, int job, int hp, int mp, int maxHp, int maxMp, long experience, boolean noCooldown, int abilityPoints, int[] skillPoints, int hpPercent, int mpPercent, int fame) {
            this.characterId = characterId;
            this.strength = strength;
            this.dexterity = dexterity;
            this.intelligence = intelligence;
            this.luck = luck;
            this.level = level;
            this.job = job;
            this.maxHp = maxHp;
            this.maxMp = maxMp;
            currentMaxHp = withPassiveBonus(maxHp, hpPercent);
            currentMaxMp = withPassiveBonus(maxMp, mpPercent);
            this.hp = Math.min(hp, currentMaxHp);
            this.mp = Math.min(mp, currentMaxMp);
            this.experience = experience;
            this.noCooldown = noCooldown;
            this.abilityPoints = abilityPoints;
            this.skillPoints = skillPoints;
            this.fame = fame;
        }

        public int skillPoints(int book) {
            return skillPoints[book];
        }

        private static int withPassiveBonus(int base, int percent) {
            return (int) Math.max(1, Math.min(MAX_VITAL, base + (long) base * percent / 100));
        }
    }

    /**
     * Reads character stats and learned skills; missing characters return null.
     */
    public static Snapshot read(Connection c, long characterId) throws SQLException {
        nativeId(characterId);
        String sql = "SELECT" + " ch.`str`,ch.dex,ch.`int`,ch.luk,ch.level,ch.job,ch.hp,ch.mp,ch.exp,ch.noCooldown,ch.ap,ch.rewardedLevel,k.skillid,k.skilllevel,ch.maxhp,ch.maxmp,ch.fame" + " FROM characters ch LEFT JOIN skills k ON k.characterid=ch.id WHERE ch.id=?";
        try (PreparedStatement statement = c.prepareStatement(sql)) {
            statement.setLong(1, characterId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    return null;
                }
                long[] values = new long[12];
                for (int n = 0; n < 10; n++) {
                    values[n] = row.getLong(n + 1);
                    if (row.wasNull()) {
                        throw new SQLException("Null runtime value");
                    }
                }
                values[10] = row.getLong(15);
                if (row.wasNull()) throw new SQLException("Null persisted maxhp");
                values[11] = row.getLong(16);
                if (row.wasNull()) throw new SQLException("Null persisted maxmp");
                Column[] columns = { Column.STR, Column.DEX, Column.INT, Column.LUK, Column.LEVEL, Column.JOB, Column.HP, Column.MP, Column.EXPERIENCE, Column.NOCOOLTIME, Column.HP, Column.MP };
                try {
                    for (int n = 0; n < values.length; n++) {
                        // Current HP and MP may be 0 (dead, spent); the maxima may not.
                        if (n != 6 && n != 7 || values[n] != 0) columns[n].validate(values[n]);
                    }
                } catch (IllegalArgumentException invalid) {
                    throw new SQLException("Invalid persisted runtime value", invalid);
                }
                int fame = row.getInt(17);
                int abilityPoints = row.getInt(11), level = (int) values[4], job = (int) values[5];
                // Derive spendable SP from the progression and learned ranks. Legacy bank values
                // can be short or inflated.
                int[] skillPoints = ClassicJobs.earnedSkillPoints(Math.max(level, row.getInt(12)), job, ClassicJobs.advancement(job));
                int hpPercent = 0, mpPercent = 0;
                Map<Integer, Map<Integer, Skill.VitalBonus>> bonuses;
                try {
                    bonuses = SkillFactory.vitalBonuses();
                } catch (java.io.IOException failure) {
                    throw new SQLException("Cannot load passive HP/MP metadata", failure);
                }
                do {
                    int skillId = row.getInt(13), bookJob = ClassicJobs.skillBook(skillId);
                    int rank = row.getInt(14);
                    if (skillId > 0 && ClassicJobs.matchesSkillLineage(job, bookJob)) {
                        skillPoints[ClassicJobs.advancement(bookJob)] -= rank;
                    }
                    Map<Integer, Skill.VitalBonus> ranks = bonuses.get(skillId);
                    if (ranks != null) {
                        Skill.VitalBonus bonus = ranks.get(rank);
                        if (bonus != null) {
                            hpPercent += bonus.hpPercent;
                            mpPercent += bonus.mpPercent;
                        }
                    }
                } while (row.next());
                for (int book = 0; book < skillPoints.length; book++) {
                    skillPoints[book] = Math.max(0, skillPoints[book]);
                }
                Snapshot result = new Snapshot(characterId, (int) values[0], (int) values[1], (int) values[2], (int) values[3], level, job, (int) values[6], (int) values[7], (int) values[10], (int) values[11], values[8], values[9] != 0, abilityPoints, skillPoints, hpPercent, mpPercent, fame);
                if (result.hp < values[6] || result.mp < values[7]) {
                    // A lost passive bonus (SP reset) lowered the current maximum: store the capped values.
                    capVitals(c, result);
                }
                return result;
            }
        }
    }

    private static void capVitals(Connection c, Snapshot state) throws SQLException {
        try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET hp=LEAST(hp,?),mp=LEAST(mp,?) WHERE id=?")) {
            statement.setInt(1, state.currentMaxHp);
            statement.setInt(2, state.currentMaxMp);
            statement.setLong(3, state.characterId);
            statement.executeUpdate();
        }
    }

    /** MoopleDEV gainFame inside the caller's transaction; returns the new fame. */
    public static int gainFame(Connection c, long characterId, int gain) throws SQLException {
        transaction(c);
        try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET fame=fame+? WHERE id=?")) {
            statement.setInt(1, gain);
            statement.setLong(2, characterId);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Character is missing");
            }
        }
        try (PreparedStatement statement = c.prepareStatement("SELECT fame FROM characters WHERE id=?")) {
            statement.setLong(1, characterId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new SQLException("Character is missing");
                }
                return row.getInt(1);
            }
        }
    }

    public static Snapshot read(long characterId) throws Exception {
        try (Connection c = DatabaseConnection.getConnection()) {
            return read(c, characterId);
        }
    }

    public static Snapshot mutate(long accountActor, long targetChar, Column column, long value) throws Exception {
        return DatabaseConnection.inTransaction(c -> mutate(c, accountActor, targetChar, column, value));
    }

    /**
     * Caller owns the explicit transaction; failure rolls back only this operation.
     */
    public static Snapshot mutate(Connection c, long accountActor, long targetChar, Column column, long value) throws SQLException {
        if (column == null) {
            throw new IllegalArgumentException("Missing runtime column");
        }
        column.validate(value);
        nativeId(accountActor);
        nativeId(targetChar);
        transaction(c);
        Savepoint point = c.setSavepoint();
        try {
            lockGm(c, accountActor);
            lockCharacter(c, targetChar);
            if (column == Column.LEVEL || column == Column.JOB) {
                ProgressionStore.awardProgression(c, targetChar, column, (int) value);
            }
            updateStat(c, targetChar, column, value);
            Snapshot result = read(c, targetChar);
            if (result == null) {
                throw new StoreException(Failure.CHARACTER_NOT_FOUND);
            }
            c.releaseSavepoint(point);
            return result;
        } catch (SQLException | RuntimeException failure) {
            rollback(c, point, failure);
            throw failure;
        }
    }

    static void updateStat(Connection c, long characterId, Column column, long value) throws SQLException {
        updateStat(c, characterId, column, value, value);
    }

    static void updateStat(Connection c, long characterId, Column column, long value, long maximum) throws SQLException {
        if (column == Column.HP || column == Column.MP) {
            column.validate(maximum);
            if (value > maximum) throw new IllegalArgumentException("Current HP/MP exceeds maximum");
        }
        String extra = column == Column.HP ? ",maxhp=?" : column == Column.MP ? ",maxmp=?" : "";
        try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET " + column.sql + "=?" + extra + " WHERE id=?")) {
            statement.setLong(1, value);
            int index = 2;
            if (!extra.isEmpty()) {
                statement.setLong(index++, maximum);
            }
            statement.setLong(index, characterId);
            if (statement.executeUpdate() != 1) {
                throw new StoreException(Failure.CHARACTER_NOT_FOUND);
            }
        }
    }

    static void lockGm(Connection c, long actor) throws SQLException {
        try (PreparedStatement statement = c.prepareStatement("SELECT banned,gm FROM accounts WHERE id=? FOR UPDATE")) {
            statement.setLong(1, actor);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next() || row.getBoolean(1) || !row.getBoolean(2)) {
                    throw new StoreException(Failure.PERMISSION_DENIED);
                }
            }
        }
    }

    static void lockCharacter(Connection c, long target) throws SQLException {
        try (PreparedStatement statement = c.prepareStatement("SELECT id FROM characters WHERE id=? FOR UPDATE")) {
            statement.setLong(1, target);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new StoreException(Failure.CHARACTER_NOT_FOUND);
                }
            }
        }
    }

    static void lockOwnedCharacter(Connection c, long account, long target) throws SQLException {
        try (PreparedStatement statement = c.prepareStatement("SELECT accountid FROM characters WHERE id=? FOR UPDATE")) {
            statement.setLong(1, target);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new StoreException(Failure.CHARACTER_NOT_FOUND);
                }
                if (row.getLong(1) != account) {
                    throw new StoreException(Failure.PERMISSION_DENIED);
                }
            }
        }
    }

    static void transaction(Connection c) throws SQLException {
        DatabaseConnection.requireTransaction(c);
    }

    static void nativeId(long id) {
        if (id < 1 || id > 0xffffffffL) {
            throw new IllegalArgumentException("ID outside native range");
        }
    }

    static void rollback(Connection c, Savepoint point, Throwable failure) {
        DatabaseConnection.rollbackAndReleaseSavepoint(c, point, failure);
    }
}
