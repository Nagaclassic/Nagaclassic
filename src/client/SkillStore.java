package client;

import constants.ClassicFormulas;
import constants.ClassicJobs;
import java.sql.*;
import java.util.*;
import tools.DatabaseConnection;

/**
 * Learned skills: ranks, SP spending, GM skill changes and profession skill values.
 */
public final class SkillStore {

    private SkillStore() {
    }

    public static final long PERMANENT_SKILL_TIME = ClassicFormulas.PERMANENT_FILETIME;

    public static final class SkillAllocation {

        public final StatStore.Snapshot state;
        public final int skillId, level, masterLevel;

        private SkillAllocation(StatStore.Snapshot state, int skillId, int level, int masterLevel) {
            this.state = state;
            this.skillId = skillId;
            this.level = level;
            this.masterLevel = masterLevel;
        }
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
        StatStore.transaction(c);
        try (PreparedStatement statement = c.prepareStatement("INSERT INTO skills(characterid,skillid,skilllevel) VALUES(?,?,?) ON"
                + " DUPLICATE KEY UPDATE skilllevel=VALUES(skilllevel)")) {
            statement.setLong(1, characterId);
            statement.setInt(2, skillId);
            statement.setInt(3, value);
            statement.executeUpdate();
        }
    }

    /** Sets one skill rank (0..maxLevel) inside a GM-authorized transaction. */
    public static StatStore.Snapshot setSkill(long accountActor, long targetChar, int skillId, int level) throws Exception {
        StatStore.nativeId(accountActor);
        StatStore.nativeId(targetChar);
        if (level < 0 || level > 255) {
            throw new IllegalArgumentException("Invalid skill level");
        }
        return DatabaseConnection.inTransaction(c -> {
            StatStore.lockGm(c, accountActor);
            StatStore.lockCharacter(c, targetChar);
            setSkillValue(c, targetChar, skillId, level);
            StatStore.Snapshot result = StatStore.read(c, targetChar);
            if (result == null) {
                throw new StatStore.StoreException(StatStore.Failure.CHARACTER_NOT_FOUND);
            }
            return result;
        });
    }

    public static SkillAllocation spendSkillPoints(long accountId, long characterId, int skillId, int amount) throws Exception {
        return DatabaseConnection.inTransaction(c -> spendSkillPoints(c, accountId, characterId, skillId, amount));
    }

    static SkillAllocation spendSkillPoints(Connection c, long accountId, long characterId, int skillId, int amount) throws SQLException, java.io.IOException {
        StatStore.transaction(c);
        StatStore.nativeId(accountId);
        StatStore.nativeId(characterId);
        if (skillId < 1 || amount < 1 || amount > 255) {
            throw new IllegalArgumentException("Invalid SP selection");
        }
        Savepoint point = c.setSavepoint();
        try {
            StatStore.lockOwnedCharacter(c, accountId, characterId);
            StatStore.Snapshot state = StatStore.read(c, characterId);
            int bookJob = ClassicJobs.skillBook(skillId), book = ClassicJobs.advancement(bookJob);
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
            SkillAllocation result = new SkillAllocation(StatStore.read(c, characterId), skillId, level, 0);
            c.releaseSavepoint(point);
            return result;
        } catch (SQLException | java.io.IOException | RuntimeException failure) {
            StatStore.rollback(c, point, failure);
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
        StatStore.nativeId(characterId);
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
        StatStore.transaction(c);
        StatStore.nativeId(accountId);
        StatStore.nativeId(characterId);
        Savepoint point = c.setSavepoint();
        try {
            StatStore.lockGm(c, accountId);
            StatStore.lockOwnedCharacter(c, accountId, characterId);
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
            StatStore.rollback(c, point, failure);
            throw failure;
        }
    }

    static int[] spentByBook(int job, Map<Integer, Integer> learned) {
        int[] result = new int[4];
        learned.forEach((skill, level) -> {
            int bookJob = ClassicJobs.skillBook(skill);
            if (ClassicJobs.matchesSkillLineage(job, bookJob)) {
                result[ClassicJobs.advancement(bookJob)] += level;
            }
        });
        return result;
    }
}
