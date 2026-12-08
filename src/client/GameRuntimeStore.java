package client;

import client.inventory.InventoryStore;
import constants.ClassicFormulas;
import constants.ClassicJobs;
import constants.ExpTable;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import tools.DatabaseConnection;

/**
 * Typed runtime persistence. GM authorization is checked under database locks.
 */
public final class GameRuntimeStore {

    private GameRuntimeStore() {
    }

    public static final long PERMANENT_SKILL_TIME = ClassicFormulas.PERMANENT_FILETIME;
    public static final int AP_RESET_SCROLL = 5050100, SP_RESET_SCROLL = 5051001;
    public static final int MAX_STAT = 32_767;
    public static final long MAX_VITAL = 2_000_000_000L;
    public static final int DEFAULT_REVIVE_HP = 50;
    private static final int AP_PER_LEVEL = 5, HP_PER_AP = 8, MP_PER_AP = 6;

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

        private void validate(long value) {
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

    public static final class Item {

        public final int bagSlot, itemId, equipSlot;

        private Item(int bagSlot, int itemId, int equipSlot) {
            this.bagSlot = bagSlot;
            this.itemId = itemId;
            this.equipSlot = equipSlot;
        }
    }

    public static final class SkillAllocation {

        public final Snapshot state;
        public final int skillId, level, masterLevel;

        private SkillAllocation(Snapshot state, int skillId, int level, int masterLevel) {
            this.state = state;
            this.skillId = skillId;
            this.level = level;
            this.masterLevel = masterLevel;
        }
    }

    public static final class PointReset {

        public final CashShopStore.BagItem scroll;
        public final Map<Integer, Integer> clearedSkills;

        PointReset(CashShopStore.BagItem scroll, Map<Integer, Integer> clearedSkills) {
            this.scroll = scroll;
            this.clearedSkills = Collections.unmodifiableMap(clearedSkills);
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
                    int skillId = row.getInt(13), bookJob = skillId / 10000;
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

    /**
     * Recovery inside the caller's transaction: HP and MP rise by the given amounts, capped at the current
     * maxima with passive bonuses (MoopleDEV MapleStatEffect.applyTo for hp/mp/hpR/mpR, getCurrentMaxHp).
     */
    public static Snapshot heal(Connection c, long characterId, long hp, long mp) throws SQLException {
        transaction(c);
        if (hp < 0 || mp < 0) {
            throw new IllegalArgumentException("Negative recovery");
        }
        Snapshot before = read(c, characterId);
        if (before == null) {
            throw new SQLException("Character is missing");
        }
        try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET hp=LEAST(?,hp+?),mp=LEAST(?,mp+?) WHERE id=?")) {
            statement.setInt(1, before.currentMaxHp);
            statement.setLong(2, hp);
            statement.setInt(3, before.currentMaxMp);
            statement.setLong(4, mp);
            statement.setLong(5, characterId);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Character is missing");
            }
        }
        Snapshot result = read(c, characterId);
        if (result == null) {
            throw new SQLException("Character is missing");
        }
        return result;
    }

    /** Result of taking damage, including any death EXP loss or consumed Safety Charm. */
    public static final class HurtResult {

        public final Snapshot state;
        public final long expLost;
        public final CashShopStore.BagItem safetyCharm;

        HurtResult(Snapshot state, long expLost, CashShopStore.BagItem safetyCharm) {
            this.state = state;
            this.expLost = expLost;
            this.safetyCharm = safetyCharm;
        }
    }

    /**
     * Damage inside the caller's transaction: guardPercent of it is taken from MP (at most the current MP), the rest
     * from HP, never below 0. null when the character is dead already.
     */
    public static Snapshot hurt(Connection c, long characterId, int damage, int guardPercent) throws SQLException {
        HurtResult result = hurt(c, 0L, characterId, damage, guardPercent, 0L);
        return result == null ? null : result.state;
    }

    /**
     * Damage inside the caller's transaction with Classic death EXP loss (MeowDB: {@code floor(expToNext * (5 + 20 / baseLUK) / 100)})
     * unless a Safety Charm is consumed from the character's cash bag. null when the character is dead already.
     */
    public static HurtResult hurt(Connection c, long accountId, long characterId, int damage, int guardPercent, long now) throws SQLException {
        transaction(c);
        if (damage <= 0 || guardPercent < 0 || guardPercent > 100) {
            throw new IllegalArgumentException("Invalid damage");
        }
        // Party EXP/level-up rewards can run outside this character's session monitor.
        // Lock before reading vitals, and keep the Cash Shop's account -> character order.
        if (accountId > 0) {
            try { CashShopStore.lockCharacter(c, accountId, characterId); }
            catch (CashShopStore.Rejected rejected) { throw new SQLException("Cannot lock damage recipient", rejected); }
        } else {
            lockCharacter(c, characterId);
        }
        Snapshot before = read(c, characterId);
        if (before == null || before.hp == 0) {
            return null;
        }
        int[] loss = damageShares(damage, guardPercent, before.mp);
        try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET hp=GREATEST(0,hp-?),mp=GREATEST(0,mp-?) WHERE id=?")) {
            statement.setInt(1, loss[0]);
            statement.setInt(2, loss[1]);
            statement.setLong(3, characterId);
            statement.executeUpdate();
        }
        long expLost = 0L;
        CashShopStore.BagItem safetyCharm = null;
        if (before.hp <= loss[0]) {
            if (accountId > 0) {
                safetyCharm = CashShopStore.consumeFirst(c, accountId, characterId, CashShopStore.SAFETY_CHARM, now);
            }
            // Persist the entitlement in the same transaction as the consumed charm and death.
            try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET safetyCharmRevive=? WHERE id=?")) {
                statement.setBoolean(1, safetyCharm != null);
                statement.setLong(2, characterId);
                if (statement.executeUpdate() != 1) throw new SQLException("Death recipient disappeared");
            }
            if (safetyCharm == null) {
                expLost = ClassicFormulas.expLossOnDeath(before.level, before.experience, before.luck);
                if (expLost > 0) {
                    try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET exp=GREATEST(0,exp-?) WHERE id=?")) {
                        statement.setLong(1, expLost);
                        statement.setLong(2, characterId);
                        statement.executeUpdate();
                    }
                }
            }
        }
        return new HurtResult(read(c, characterId), expLost, safetyCharm);
    }

    /** HP and MP part of a damage under Magic Guard. */
    static int[] damageShares(int damage, int guardPercent, int mp) {
        int fromMp = (int) Math.min(mp, (long) damage * guardPercent / 100);
        return new int[] { damage - fromMp, fromMp };
    }

    /** Revive a dead character, honoring a persisted Safety Charm entitlement even after reconnect. */
    public static boolean revive(long characterId, int hp) throws Exception {
        return DatabaseConnection.inOptionalTransaction(c -> revive(c, characterId, hp) ? Boolean.TRUE : null) != null;
    }

    /** Caller owns commit/rollback. A failed revive never consumes the persisted entitlement. */
    public static boolean revive(Connection c, long characterId, int hp) throws SQLException {
        transaction(c);
        nativeId(characterId);
        if (hp <= 0) throw new IllegalArgumentException("Invalid revive HP");
        boolean full;
        try (PreparedStatement statement = c.prepareStatement("SELECT hp,safetyCharmRevive FROM characters WHERE id=? FOR UPDATE")) {
            statement.setLong(1, characterId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next() || row.getInt(1) != 0) return false;
                full = row.getBoolean(2);
            }
        }
        Snapshot state = read(c, characterId);
        try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET hp=?,mp=?,safetyCharmRevive=FALSE WHERE id=? AND hp=0")) {
            statement.setInt(1, full ? state.currentMaxHp : Math.min(hp, state.currentMaxHp));
            statement.setInt(2, full ? state.currentMaxMp : state.mp);
            statement.setLong(3, characterId);
            return statement.executeUpdate() == 1;
        }
    }

    /**
     * Skill cost inside the caller's transaction (MoopleDEV MapleStatEffect.applyTo hpCon/mpCon): null when the
     * character has too little MP, or HP would drop to 0.
     */
    public static Snapshot spend(Connection c, long characterId, int hp, int mp) throws SQLException {
        transaction(c);
        if (hp < 0 || mp < 0) {
            throw new IllegalArgumentException("Negative cost");
        }
        try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET hp=hp-?,mp=mp-? WHERE id=? AND hp>? AND mp>=?")) {
            statement.setInt(1, hp);
            statement.setInt(2, mp);
            statement.setLong(3, characterId);
            statement.setInt(4, hp);
            statement.setInt(5, mp);
            if (statement.executeUpdate() != 1) {
                return null;
            }
        }
        return read(c, characterId);
    }

    /** The stored value of one skill (0 when not learned); profession skills pack level and EXP. */
    public static int skillValue(Connection c, long characterId, int skillId) throws SQLException {
        try (PreparedStatement statement = c.prepareStatement("SELECT skilllevel FROM skills WHERE characterid=? AND skillid=?")) {
            statement.setLong(1, characterId);
            statement.setInt(2, skillId);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getInt(1) : 0;
            }
        }
    }

    /** Writes one skill value inside the caller's transaction (profession skills: CraftingFactory.pack). */
    public static void setSkillValue(Connection c, long characterId, int skillId, int value) throws SQLException {
        transaction(c);
        try (PreparedStatement statement = c.prepareStatement("INSERT INTO skills(characterid,skillid,skilllevel) VALUES(?,?,?) ON"
                + " DUPLICATE KEY UPDATE skilllevel=VALUES(skilllevel)")) {
            statement.setLong(1, characterId);
            statement.setInt(2, skillId);
            statement.setInt(3, value);
            statement.executeUpdate();
        }
    }

    /** Sets one skill rank (0..maxLevel) inside a GM-authorized transaction. */
    public static Snapshot setSkill(long accountActor, long targetChar, int skillId, int level) throws Exception {
        nativeId(accountActor);
        nativeId(targetChar);
        if (level < 0 || level > 255) {
            throw new IllegalArgumentException("Invalid skill level");
        }
        return DatabaseConnection.inTransaction(c -> {
            lockGm(c, accountActor);
            lockCharacter(c, targetChar);
            setSkillValue(c, targetChar, skillId, level);
            Snapshot result = read(c, targetChar);
            if (result == null) {
                throw new StoreException(Failure.CHARACTER_NOT_FOUND);
            }
            return result;
        });
    }

    /** characters.meso is a signed INT, as in MoopleDEV. */
    public static final long MAX_MESO = Integer.MAX_VALUE;

    public static long meso(Connection c, long characterId) throws SQLException {
        try (PreparedStatement statement = c.prepareStatement("SELECT meso FROM characters WHERE id=?")) {
            statement.setLong(1, characterId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new SQLException("Character is missing");
                }
                return row.getLong(1);
            }
        }
    }

    public static long meso(long characterId) throws Exception {
        try (Connection c = DatabaseConnection.getConnection()) {
            return meso(c, characterId);
        }
    }

    /**
     * MoopleDEV gainMeso inside the caller's transaction: returns the new amount, or -1 (nothing written)
     * when the result would be negative or exceed MAX_MESO.
     */
    public static long gainMeso(Connection c, long characterId, long gain) throws SQLException {
        if (c.getAutoCommit()) {
            throw new SQLException("Meso changes require an explicit transaction");
        }
        long current;
        try (PreparedStatement statement = c.prepareStatement("SELECT meso FROM characters WHERE id=? FOR UPDATE")) {
            statement.setLong(1, characterId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new SQLException("Character is missing");
                }
                current = row.getLong(1);
            }
        }
        long result = current + gain;
        if (result < 0 || result > MAX_MESO) {
            return -1;
        }
        try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET meso=? WHERE id=?")) {
            statement.setLong(1, result);
            statement.setLong(2, characterId);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Character is missing");
            }
        }
        return result;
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

    /**
     * Job advancement of a player (no GM rights): only the next advancement of the same class, from its minimum
     * level (Magician 8, other first jobs 10, second 30, third 70).
     *
     * @return the new state, or null when the character may not take this job
     */
    public static Snapshot advanceJob(long accountId, long characterId, int job) throws Exception {
        Column.JOB.validate(job);
        nativeId(accountId);
        nativeId(characterId);
        return DatabaseConnection.inOptionalTransaction(c -> {
            lockOwnedCharacter(c, accountId, characterId);
            Snapshot current = read(c, characterId);
            if (current == null || !ClassicJobs.canAdvance(current.job, job, current.level)) {
                return null;
            }
            awardProgression(c, characterId, Column.JOB, job);
            updateStat(c, characterId, Column.JOB, job);
            return read(c, characterId);
        });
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
                awardProgression(c, targetChar, column, (int) value);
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

    private static void updateStat(Connection c, long characterId, Column column, long value) throws SQLException {
        updateStat(c, characterId, column, value, value);
    }

    private static void updateStat(Connection c, long characterId, Column column, long value, long maximum) throws SQLException {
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

    /**
     * Applies EXP and all earned levels within the caller's transaction, without GM permission.
     */
    public static void addExperience(Connection c, long characterId, long amount) throws SQLException {
        if (c.getAutoCommit() || amount < 0) {
            throw new IllegalArgumentException("Invalid experience grant");
        }
        nativeId(characterId);
        Savepoint reward = c.setSavepoint();
        try {
            int previousLevel;
            long experience;
            try (PreparedStatement statement = c.prepareStatement("SELECT level,exp FROM characters WHERE id=? FOR UPDATE")) {
                statement.setLong(1, characterId);
                try (ResultSet row = statement.executeQuery()) {
                    if (!row.next()) throw new StoreException(Failure.CHARACTER_NOT_FOUND);
                    previousLevel = row.getInt(1);
                    experience = row.getLong(2);
                }
            }
            if (previousLevel < 1 || previousLevel > 200 || experience < 0)
                throw new SQLException("Invalid persisted experience or level");
            int level = previousLevel;
            if (level < ExpTable.MAX_LEVEL) {
                try {
                    experience = Math.addExact(experience, amount);
                } catch (ArithmeticException overflow) {
                    throw new SQLException("Experience exceeds the supported range", overflow);
                }
                while (level < ExpTable.MAX_LEVEL) {
                    long required = ExpTable.getExpNeededForLevel(level);
                    if (required <= 0) throw new SQLException("Invalid experience requirement for level " + level);
                    if (experience < required) break;
                    experience -= required;
                    level++;
                }
            }
            // Manual GM levels above the client EXP cap remain unchanged; EXP cannot advance them.
            if (level >= ExpTable.MAX_LEVEL) experience = 0;
            if (level > previousLevel) awardProgression(c, characterId, Column.LEVEL, level);
            try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET level=?,exp=? WHERE id=?")) {
                statement.setInt(1, level);
                statement.setLong(2, experience);
                statement.setLong(3, characterId);
                if (statement.executeUpdate() != 1) throw new StoreException(Failure.CHARACTER_NOT_FOUND);
            }
            c.releaseSavepoint(reward);
        } catch (SQLException | RuntimeException failure) {
            rollback(c, reward, failure);
            throw failure;
        }
    }

    public static Snapshot spendAbilityPoints(long accountId, long characterId, Map<Column, Integer> requested) throws Exception {
        return DatabaseConnection.inTransaction(c -> spendAbilityPoints(c, accountId, characterId, requested));
    }

    static Snapshot spendAbilityPoints(Connection c, long accountId, long characterId, Map<Column, Integer> requested) throws SQLException {
        transaction(c);
        nativeId(accountId);
        nativeId(characterId);
        if (requested.isEmpty() || requested.size() > 6) {
            throw new IllegalArgumentException("Invalid AP selection");
        }
        int total = 0;
        for (int points : requested.values()) {
            if (points < 1 || points > MAX_STAT) {
                throw new IllegalArgumentException("Invalid AP amount");
            }
            total += points;
        }
        Savepoint point = c.setSavepoint();
        try {
            lockOwnedCharacter(c, accountId, characterId);
            Snapshot state = read(c, characterId);
            if (total > state.abilityPoints) {
                throw new IllegalArgumentException("Insufficient AP");
            }
            for (Map.Entry<Column, Integer> entry : requested.entrySet()) {
                Column column = entry.getKey();
                int amount = entry.getValue();
                long value;
                switch (column) {
                    case STR:
                        value = state.strength + amount;
                        break;
                    case DEX:
                        value = state.dexterity + amount;
                        break;
                    case INT:
                        value = state.intelligence + amount;
                        break;
                    case LUK:
                        value = state.luck + amount;
                        break;
                    // Allocation preserves missing HP/MP while raising both current and maximum.
                    case HP:
                        value = state.hp + (long) HP_PER_AP * amount;
                        break;
                    case MP:
                        value = state.mp + (long) MP_PER_AP * amount;
                        break;
                    default:
                        throw new IllegalArgumentException("Unsupported AP stat");
                }
                column.validate(value);
                long maximum = column == Column.HP ? state.maxHp + (long) HP_PER_AP * amount
                        : column == Column.MP ? state.maxMp + (long) MP_PER_AP * amount : value;
                updateStat(c, characterId, column, value, maximum);
            }
            if (requested.containsKey(Column.HP) || requested.containsKey(Column.MP)) {
                try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET hpApUsed=hpApUsed+?,mpApUsed=mpApUsed+?" + " WHERE id=?")) {
                    statement.setInt(1, requested.getOrDefault(Column.HP, 0));
                    statement.setInt(2, requested.getOrDefault(Column.MP, 0));
                    statement.setLong(3, characterId);
                    statement.executeUpdate();
                }
            }
            try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET ap=ap-? WHERE id=?")) {
                statement.setInt(1, total);
                statement.setLong(2, characterId);
                statement.executeUpdate();
            }
            Snapshot result = read(c, characterId);
            c.releaseSavepoint(point);
            return result;
        } catch (SQLException | RuntimeException failure) {
            rollback(c, point, failure);
            throw failure;
        }
    }

    public static PointReset resetPoints(long accountId, long characterId, int itemId, int slot) throws Exception {
        return DatabaseConnection.inTransaction(c -> resetPoints(c, accountId, characterId, itemId, slot, System.currentTimeMillis()));
    }

    static PointReset resetPoints(Connection c, long accountId, long characterId, int itemId, int slot, long now) throws SQLException, CashShopStore.Rejected {
        if (itemId != AP_RESET_SCROLL && itemId != SP_RESET_SCROLL) {
            throw new IllegalArgumentException("Unknown reset scroll");
        }
        transaction(c);
        Savepoint point = c.setSavepoint();
        try {
            CashShopStore.BagItem scroll = CashShopStore.consume(c, accountId, characterId, itemId, slot, now);
            Snapshot state = read(c, characterId);
            Map<Integer, Integer> cleared = Collections.emptyMap();
            if (itemId == AP_RESET_SCROLL) {
                resetAbilityPoints(c, state);
            } else {
                cleared = resetSkillPoints(c, state);
            }
            c.releaseSavepoint(point);
            return new PointReset(scroll, cleared);
        } catch (SQLException | CashShopStore.Rejected | RuntimeException failure) {
            rollback(c, point, failure);
            throw failure;
        }
    }

    private static void resetAbilityPoints(Connection c, Snapshot state) throws SQLException {
        String sql = "SELECT" + " initialStr,initialDex,initialInt,initialLuk,hpApUsed,mpApUsed,rewardedLevel,rewardedAdvancement" + " FROM characters WHERE id=?";
        int strength, dexterity, intelligence, luck, hpPoints, mpPoints, earned;
        try (PreparedStatement statement = c.prepareStatement(sql)) {
            statement.setLong(1, state.characterId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new StoreException(Failure.CHARACTER_NOT_FOUND);
                }
                strength = row.getInt(1);
                dexterity = row.getInt(2);
                intelligence = row.getInt(3);
                luck = row.getInt(4);
                hpPoints = row.getInt(5);
                mpPoints = row.getInt(6);
                earned = AP_PER_LEVEL * (row.getInt(7) - 1);
            }
        }
        int refundable = Math.max(0, state.strength - strength) + Math.max(0, state.dexterity - dexterity) + Math.max(0, state.intelligence - intelligence) + Math.max(0, state.luck - luck) + hpPoints + mpPoints;
        if (refundable == 0) {
            throw new IllegalArgumentException("No allocated AP to reset");
        }
        try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET" + " `str`=?,dex=?,`int`=?,luk=?,hp=?,mp=?,maxhp=?,maxmp=? WHERE" + " id=?")) {
            statement.setInt(1, strength);
            statement.setInt(2, dexterity);
            statement.setInt(3, intelligence);
            statement.setInt(4, luck);
            statement.setInt(5, Math.max(1, state.hp - HP_PER_AP * hpPoints));
            statement.setInt(6, Math.max(1, state.mp - MP_PER_AP * mpPoints));
            statement.setInt(7, Math.max(1, state.maxHp - HP_PER_AP * hpPoints));
            statement.setInt(8, Math.max(1, state.maxMp - MP_PER_AP * mpPoints));
            statement.setLong(9, state.characterId);
            statement.executeUpdate();
        }
        try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET ap=ap+? WHERE id=?")) {
            statement.setInt(1, Math.min(refundable, Math.max(0, earned - state.abilityPoints)));
            statement.setLong(2, state.characterId);
            statement.executeUpdate();
        }
        try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET hpApUsed=0,mpApUsed=0 WHERE id=?")) {
            statement.setLong(1, state.characterId);
            statement.executeUpdate();
        }
    }

    private static Map<Integer, Integer> resetSkillPoints(Connection c, Snapshot state) throws SQLException {
        Map<Integer, Integer> cleared = listSkills(c, state.characterId);
        cleared.keySet().removeIf(skill -> skill / 10000 == 0 || server.CraftingFactory.profession(skill) >= 0);
        if (cleared.isEmpty()) {
            throw new IllegalArgumentException("No job skills to reset");
        }
        try (PreparedStatement statement = c.prepareStatement("DELETE FROM skills WHERE characterid=? AND skillid>=10000 AND skillid NOT BETWEEN 92000000 AND 92059999")) {
            statement.setLong(1, state.characterId);
            statement.executeUpdate();
        }
        Snapshot reset = read(c, state.characterId);
        try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET sp=?,secondJobSp=?,thirdJobSp=? WHERE id=?")) {
            for (int book = 1; book <= 3; book++) {
                statement.setInt(book, reset.skillPoints(book));
            }
            statement.setLong(4, state.characterId);
            statement.executeUpdate();
        }
        cleared.replaceAll((skill, rank) -> 0);
        return cleared;
    }

    public static SkillAllocation spendSkillPoints(long accountId, long characterId, int skillId, int amount) throws Exception {
        return DatabaseConnection.inTransaction(c -> spendSkillPoints(c, accountId, characterId, skillId, amount));
    }

    static SkillAllocation spendSkillPoints(Connection c, long accountId, long characterId, int skillId, int amount) throws SQLException, java.io.IOException {
        transaction(c);
        nativeId(accountId);
        nativeId(characterId);
        if (skillId < 1 || amount < 1 || amount > 255) {
            throw new IllegalArgumentException("Invalid SP selection");
        }
        Savepoint point = c.setSavepoint();
        try {
            lockOwnedCharacter(c, accountId, characterId);
            Snapshot state = read(c, characterId);
            int bookJob = skillId / 10000, book = ClassicJobs.advancement(bookJob);
            if (!ClassicJobs.supportsSkillBook(state.job, bookJob) || amount > state.skillPoints(book)) {
                throw new IllegalArgumentException("Skill book unavailable or insufficient SP");
            }
            Skill skill = SkillFactory.getSkill(skillId);
            if (skill == null || skill.isInvisible()) {
                throw new IllegalArgumentException("Unknown or hidden skill");
            }
            Map<Integer, Integer> learned = listSkills(c, characterId);
            int level = learned.getOrDefault(skillId, 0) + amount;
            if (level > skill.maximum) {
                throw new IllegalArgumentException("Skill rank cap reached");
            }
            for (Map.Entry<Integer, Integer> requirement : skill.prerequisites.entrySet()) {
                if (learned.getOrDefault(requirement.getKey(), 0) < requirement.getValue()) {
                    throw new IllegalArgumentException("Missing prerequisite skill");
                }
            }
            try (PreparedStatement statement = c.prepareStatement("INSERT INTO skills(characterid,skillid,skilllevel) VALUES(?,?,?) ON" + " DUPLICATE KEY UPDATE skilllevel=VALUES(skilllevel)")) {
                statement.setLong(1, characterId);
                statement.setInt(2, skillId);
                statement.setInt(3, level);
                statement.executeUpdate();
            }
            String column = SP_COLUMNS[book];
            try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET " + column + "=GREATEST(" + column + ",?)-? WHERE id=?")) {
                statement.setInt(1, state.skillPoints(book));
                statement.setInt(2, amount);
                statement.setLong(3, characterId);
                statement.executeUpdate();
            }
            SkillAllocation result = new SkillAllocation(read(c, characterId), skillId, level, 0);
            c.releaseSavepoint(point);
            return result;
        } catch (SQLException | java.io.IOException | RuntimeException failure) {
            rollback(c, point, failure);
            throw failure;
        }
    }

    private static final String[] SP_COLUMNS = { "beginnerSp", "sp", "secondJobSp", "thirdJobSp" };

    public static Map<Integer, Integer> listSkills(long characterId) throws Exception {
        try (Connection c = DatabaseConnection.getConnection()) {
            return listSkills(c, characterId);
        }
    }

    static Map<Integer, Integer> listSkills(Connection c, long characterId) throws SQLException {
        nativeId(characterId);
        Map<Integer, Integer> learned = new TreeMap<>();
        try (PreparedStatement statement = c.prepareStatement("SELECT skillid,skilllevel FROM skills WHERE characterid=?")) {
            statement.setLong(1, characterId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    learned.put(rows.getInt(1), rows.getInt(2));
                }
            }
        }
        return learned;
    }

    public static Map<Integer, Integer> maxSkills(long accountId, long characterId) throws Exception {
        return DatabaseConnection.inTransaction(c -> maxSkills(c, accountId, characterId));
    }

    static Map<Integer, Integer> maxSkills(Connection c, long accountId, long characterId) throws SQLException, java.io.IOException {
        transaction(c);
        nativeId(accountId);
        nativeId(characterId);
        Savepoint point = c.setSavepoint();
        try {
            lockGm(c, accountId);
            lockOwnedCharacter(c, accountId, characterId);
            Map<Integer, Integer> ranks = SkillFactory.maximumRanks();
            try (PreparedStatement statement = c.prepareStatement("INSERT INTO skills(characterid,skillid,skilllevel) VALUES(?,?,?) ON" + " DUPLICATE KEY UPDATE skilllevel=VALUES(skilllevel)")) {
                for (Map.Entry<Integer, Integer> entry : ranks.entrySet()) {
                    statement.setLong(1, characterId);
                    statement.setInt(2, entry.getKey());
                    statement.setInt(3, entry.getValue());
                    statement.addBatch();
                }
                statement.executeBatch();
            }
            c.releaseSavepoint(point);
            return ranks;
        } catch (SQLException | java.io.IOException | RuntimeException failure) {
            rollback(c, point, failure);
            throw failure;
        }
    }

    private static int[] spentByBook(int job, Map<Integer, Integer> learned) {
        int[] result = new int[4];
        learned.forEach((skill, level) -> {
            int bookJob = skill / 10000;
            if (ClassicJobs.matchesSkillLineage(job, bookJob)) {
                result[ClassicJobs.advancement(bookJob)] += level;
            }
        });
        return result;
    }

    private static void awardProgression(Connection c, long characterId, Column column, int value) throws SQLException {
        int level, job;
        try (PreparedStatement statement = c.prepareStatement("SELECT level,job FROM characters WHERE id=? FOR UPDATE")) {
            statement.setLong(1, characterId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new StoreException(Failure.CHARACTER_NOT_FOUND);
                }
                level = row.getInt(1);
                job = row.getInt(2);
            }
        }
        int rewardedLevel, rewardedAdvancement;
        int[] banked = new int[4];
        try (PreparedStatement statement = c.prepareStatement("SELECT" + " rewardedLevel,rewardedAdvancement,beginnerSp,sp,secondJobSp,thirdJobSp" + " FROM characters WHERE id=? FOR UPDATE")) {
            statement.setLong(1, characterId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new StoreException(Failure.CHARACTER_NOT_FOUND);
                }
                rewardedLevel = row.getInt(1);
                rewardedAdvancement = row.getInt(2);
                for (int book = 0; book < banked.length; book++) {
                    banked[book] = row.getInt(book + 3);
                }
            }
        }
        int levels = column == Column.LEVEL ? Math.max(0, value - rewardedLevel) : 0;
        int currentJob = column == Column.JOB ? value : job;
        int newAdvancement = ClassicJobs.advancement(currentJob);
        int gainedAdvancements = Math.max(0, newAdvancement - rewardedAdvancement);
        int[] sp = ClassicJobs.earnedSkillPoints(rewardedLevel + levels, currentJob, newAdvancement);
        int[] spent = spentByBook(currentJob, listSkills(c, characterId));
        for (int book = 0; book < sp.length; book++) {
            sp[book] = Math.max(0, sp[book] - spent[book] - banked[book]);
        }
        if (levels > 0 || gainedAdvancements > 0) {
            growVitals(c, characterId, currentJob, rewardedLevel, levels, gainedAdvancements,
                    rewardedAdvancement == 0 && newAdvancement > 0);
        }
        String sql = "UPDATE characters SET" + " ap=ap+?,beginnerSp=beginnerSp+?,sp=sp+?,secondJobSp=secondJobSp+?,thirdJobSp=thirdJobSp+?,rewardedLevel=?,rewardedAdvancement=?" + " WHERE id=?";
        try (PreparedStatement statement = c.prepareStatement(sql)) {
            statement.setInt(1, AP_PER_LEVEL * levels);
            for (int book = 0; book < sp.length; book++) {
                statement.setInt(book + 2, sp[book]);
            }
            statement.setInt(6, rewardedLevel + levels);
            statement.setInt(7, Math.max(rewardedAdvancement, newAdvancement));
            statement.setLong(8, characterId);
            statement.executeUpdate();
        }
    }

    /**
     * Classic HP/MP growth (MeowDB Leveling & Tables):
     * - Levels 2..10 use Beginner growth (+16 HP, +12 MP) regardless of job (including Magician at Lv 8..10).
     * - Levels 11+ use the class rate (Warrior +28/+12, Magician +16/+22, Bowman/Thief +22/+17, Beginner +16/+12).
     * - Job advancements grant flat class bonuses (+350/+150, +150/+350, +250/+250) without refilling HP/MP.
     * - Late first-job advancement above Lv 10 catches up levels 11..rewardedLevel to the class rate.
     */
    private static void growVitals(Connection c, long characterId, int job, int rewardedLevel, int levels,
            int gainedAdvancements, boolean firstJobCatchup) throws SQLException {
        if (job != 0 && job != ClassicJobs.GAME_MASTER && (job / 100 < 1 || job / 100 > 4)) {
            throw new SQLException("No level-up growth policy for job " + job);
        }
        long hp = 0;
        long mp = 0;
        // Like MoopleDEV's levelUp, each newly earned level applies its job's Java growth policy.
        for (int lvl = rewardedLevel + 1; lvl <= rewardedLevel + levels; lvl++) {
            if (job == ClassicJobs.GAME_MASTER && lvl > 10) {
                // Preserve the existing GM-only ranges; ordinary jobs use fixed Classic formulas.
                hp += ThreadLocalRandom.current().nextInt(12, 17);
                mp += ThreadLocalRandom.current().nextInt(10, 13);
            } else {
                hp += ClassicFormulas.perLevelHp(job, lvl);
                mp += ClassicFormulas.perLevelMp(job, lvl);
            }
        }
        if (firstJobCatchup && rewardedLevel > 10 && job != 0 && job != ClassicJobs.GAME_MASTER) {
            int catchupLevels = rewardedLevel - 10;
            hp += (long) catchupLevels * Math.max(0, ClassicFormulas.perLevelHp(job, 11) - ClassicFormulas.perLevelHp(0, 11));
            mp += (long) catchupLevels * Math.max(0, ClassicFormulas.perLevelMp(job, 11) - ClassicFormulas.perLevelMp(0, 11));
        }
        if (gainedAdvancements > 0) {
            hp += (long) ClassicFormulas.advancementHp(job) * gainedAdvancements;
            mp += (long) ClassicFormulas.advancementMp(job) * gainedAdvancements;
        }
        if (hp == 0 && mp == 0) {
            return;
        }
        // Only newly rewarded levels refill vitals; job advancement only increases MaxHP and MaxMP.
        String sql = levels > 0
                ? "UPDATE characters SET hp=maxhp+?,mp=maxmp+?,maxhp=maxhp+?,maxmp=maxmp+? WHERE id=? AND maxhp<=? AND maxmp<=?"
                : "UPDATE characters SET maxhp=maxhp+?,maxmp=maxmp+? WHERE id=? AND maxhp<=? AND maxmp<=?";
        try (PreparedStatement statement = c.prepareStatement(sql)) {
            int idx = 1;
            if (levels > 0) {
                statement.setLong(idx++, hp);
                statement.setLong(idx++, mp);
            }
            statement.setLong(idx++, hp);
            statement.setLong(idx++, mp);
            statement.setLong(idx++, characterId);
            statement.setLong(idx++, MAX_VITAL - hp);
            statement.setLong(idx++, MAX_VITAL - mp);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Level-up HP/MP exceeds the supported range");
            }
        }
        if (levels > 0) {
            // The refill reaches the current maxima, passive bonuses included.
            Snapshot state = read(c, characterId);
            try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET hp=?,mp=? WHERE id=?")) {
                statement.setInt(1, state.currentMaxHp);
                statement.setInt(2, state.currentMaxMp);
                statement.setLong(3, characterId);
                statement.executeUpdate();
            }
        }
    }

    public static Item giveEquipment(long accountActor, long targetChar, int itemId, int equipSlot) throws Exception {
        return DatabaseConnection.inTransaction(c -> giveEquipment(c, accountActor, targetChar, itemId, equipSlot));
    }

    /**
     * The caller must validate the item's actual supported XML asset before granting it.
     */
    public static Item giveEquipment(Connection c, long accountActor, long targetChar, int itemId, int equipSlot) throws SQLException {
        nativeId(accountActor);
        nativeId(targetChar);
        equipment(itemId, equipSlot);
        transaction(c);
        Savepoint point = c.setSavepoint();
        try {
            lockGm(c, accountActor);
            lockCharacter(c, targetChar);
            List<InventoryStore.Equipment> items = InventoryStore.equipment(c, targetChar, true);
            int slot = InventoryStore.firstFreeBag(items);
            if (slot == 0) {
                throw new StoreException(Failure.INVENTORY_FULL);
            }
            long owner;
            try (PreparedStatement statement = c.prepareStatement("SELECT accountid FROM characters WHERE id=?")) {
                statement.setLong(1, targetChar);
                try (ResultSet row = statement.executeQuery()) {
                    if (!row.next()) {
                        throw new StoreException(Failure.CHARACTER_NOT_FOUND);
                    }
                    owner = row.getLong(1);
                }
            }
            InventoryStore.insertEquipment(c, owner, targetChar, slot, itemId, equipSlot);
            c.releaseSavepoint(point);
            return new Item(slot, itemId, equipSlot);
        } catch (SQLException | RuntimeException failure) {
            rollback(c, point, failure);
            throw failure;
        }
    }

    public static List<Item> listEquipment(Connection c, long characterId) throws SQLException {
        nativeId(characterId);
        List<Item> result = new ArrayList<Item>();
        for (InventoryStore.Equipment item : InventoryStore.equipment(c, characterId, false)) {
            if (item.position() > 0) {
                result.add(new Item(item.position(), item.itemId, item.equipSlot));
            }
        }
        return Collections.unmodifiableList(result);
    }

    public static List<Item> listEquipment(long characterId) throws Exception {
        try (Connection c = DatabaseConnection.getConnection()) {
            return listEquipment(c, characterId);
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

    private static void lockCharacter(Connection c, long target) throws SQLException {
        try (PreparedStatement statement = c.prepareStatement("SELECT id FROM characters WHERE id=? FOR UPDATE")) {
            statement.setLong(1, target);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new StoreException(Failure.CHARACTER_NOT_FOUND);
                }
            }
        }
    }

    private static void lockOwnedCharacter(Connection c, long account, long target) throws SQLException {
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

    private static void transaction(Connection c) throws SQLException {
        DatabaseConnection.requireTransaction(c);
    }

    private static void nativeId(long id) {
        if (id < 1 || id > 0xffffffffL) {
            throw new IllegalArgumentException("ID outside native range");
        }
    }

    private static void equipment(int item, int slot) {
        if (item < 1000000 || item > 1999999 || slot < 1 || slot > 31) {
            throw new IllegalArgumentException("Invalid equipment identity/slot");
        }
    }

    private static void rollback(Connection c, Savepoint point, Throwable failure) {
        DatabaseConnection.rollbackAndReleaseSavepoint(c, point, failure);
    }
}
