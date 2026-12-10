package client;

import constants.ClassicFormulas;
import constants.ClassicJobs;
import constants.ExpTable;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import tools.DatabaseConnection;

/**
 * EXP, levels, job advancement and the AP/SP and HP/MP they award; AP spending and AP/SP reset scrolls.
 */
public final class ProgressionStore {

    private ProgressionStore() {
    }

    public static final int AP_RESET_SCROLL = 5050100, SP_RESET_SCROLL = 5051001;

    static final int AP_PER_LEVEL = 5, HP_PER_AP = 8, MP_PER_AP = 6;

    public static final class PointReset {

        public final CashShopStore.BagItem scroll;
        public final Map<Integer, Integer> clearedSkills;

        PointReset(CashShopStore.BagItem scroll, Map<Integer, Integer> clearedSkills) {
            this.scroll = scroll;
            this.clearedSkills = Collections.unmodifiableMap(clearedSkills);
        }
    }

    /**
     * Job advancement of a player (no GM rights): only the next advancement of the same class, from its minimum
     * level (Magician 8, other first jobs 10, second 30, third 70).
     *
     * @return the new state, or null when the character may not take this job
     */
    public static StatStore.Snapshot advanceJob(long accountId, long characterId, int job) throws Exception {
        StatStore.Column.JOB.validate(job);
        StatStore.nativeId(accountId);
        StatStore.nativeId(characterId);
        return DatabaseConnection.inOptionalTransaction(c -> {
            StatStore.lockOwnedCharacter(c, accountId, characterId);
            StatStore.Snapshot current = StatStore.read(c, characterId);
            if (current == null || !ClassicJobs.canAdvance(current.job, job, current.level)) {
                return null;
            }
            awardProgression(c, characterId, StatStore.Column.JOB, job);
            StatStore.updateStat(c, characterId, StatStore.Column.JOB, job);
            return StatStore.read(c, characterId);
        });
    }

    /**
     * Applies EXP and all earned levels within the caller's transaction, without GM permission.
     */
    public static void addExperience(Connection c, long characterId, long amount) throws SQLException {
        if (c.getAutoCommit() || amount < 0) {
            throw new IllegalArgumentException("Invalid experience grant");
        }
        StatStore.nativeId(characterId);
        Savepoint reward = c.setSavepoint();
        try {
            int previousLevel;
            long experience;
            try (PreparedStatement statement = c.prepareStatement("SELECT level,exp FROM characters WHERE id=? FOR UPDATE")) {
                statement.setLong(1, characterId);
                try (ResultSet row = statement.executeQuery()) {
                    if (!row.next()) throw new StatStore.StoreException(StatStore.Failure.CHARACTER_NOT_FOUND);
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
            if (level > previousLevel) awardProgression(c, characterId, StatStore.Column.LEVEL, level);
            try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET level=?,exp=? WHERE id=?")) {
                statement.setInt(1, level);
                statement.setLong(2, experience);
                statement.setLong(3, characterId);
                if (statement.executeUpdate() != 1) throw new StatStore.StoreException(StatStore.Failure.CHARACTER_NOT_FOUND);
            }
            c.releaseSavepoint(reward);
        } catch (SQLException | RuntimeException failure) {
            StatStore.rollback(c, reward, failure);
            throw failure;
        }
    }

    public static StatStore.Snapshot spendAbilityPoints(long accountId, long characterId, Map<StatStore.Column, Integer> requested) throws Exception {
        return DatabaseConnection.inTransaction(c -> spendAbilityPoints(c, accountId, characterId, requested));
    }

    static StatStore.Snapshot spendAbilityPoints(Connection c, long accountId, long characterId, Map<StatStore.Column, Integer> requested) throws SQLException {
        StatStore.transaction(c);
        StatStore.nativeId(accountId);
        StatStore.nativeId(characterId);
        if (requested.isEmpty() || requested.size() > 6) {
            throw new IllegalArgumentException("Invalid AP selection");
        }
        int total = 0;
        for (int points : requested.values()) {
            if (points < 1 || points > StatStore.MAX_STAT) {
                throw new IllegalArgumentException("Invalid AP amount");
            }
            total += points;
        }
        Savepoint point = c.setSavepoint();
        try {
            StatStore.lockOwnedCharacter(c, accountId, characterId);
            StatStore.Snapshot state = StatStore.read(c, characterId);
            if (total > state.abilityPoints) {
                throw new IllegalArgumentException("Insufficient AP");
            }
            for (Map.Entry<StatStore.Column, Integer> entry : requested.entrySet()) {
                StatStore.Column column = entry.getKey();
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
                long maximum = column == StatStore.Column.HP ? state.maxHp + (long) HP_PER_AP * amount
                        : column == StatStore.Column.MP ? state.maxMp + (long) MP_PER_AP * amount : value;
                StatStore.updateStat(c, characterId, column, value, maximum);
            }
            if (requested.containsKey(StatStore.Column.HP) || requested.containsKey(StatStore.Column.MP)) {
                try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET hpApUsed=hpApUsed+?,mpApUsed=mpApUsed+?" + " WHERE id=?")) {
                    statement.setInt(1, requested.getOrDefault(StatStore.Column.HP, 0));
                    statement.setInt(2, requested.getOrDefault(StatStore.Column.MP, 0));
                    statement.setLong(3, characterId);
                    statement.executeUpdate();
                }
            }
            try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET ap=ap-? WHERE id=?")) {
                statement.setInt(1, total);
                statement.setLong(2, characterId);
                statement.executeUpdate();
            }
            StatStore.Snapshot result = StatStore.read(c, characterId);
            c.releaseSavepoint(point);
            return result;
        } catch (SQLException | RuntimeException failure) {
            StatStore.rollback(c, point, failure);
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
        StatStore.transaction(c);
        Savepoint point = c.setSavepoint();
        try {
            CashShopStore.BagItem scroll = CashShopStore.consume(c, accountId, characterId, itemId, slot, now);
            StatStore.Snapshot state = StatStore.read(c, characterId);
            Map<Integer, Integer> cleared = Collections.emptyMap();
            if (itemId == AP_RESET_SCROLL) {
                resetAbilityPoints(c, state);
            } else {
                cleared = resetSkillPoints(c, state);
            }
            c.releaseSavepoint(point);
            return new PointReset(scroll, cleared);
        } catch (SQLException | CashShopStore.Rejected | RuntimeException failure) {
            StatStore.rollback(c, point, failure);
            throw failure;
        }
    }

    private static void resetAbilityPoints(Connection c, StatStore.Snapshot state) throws SQLException {
        String sql = "SELECT" + " initialStr,initialDex,initialInt,initialLuk,hpApUsed,mpApUsed,rewardedLevel,rewardedAdvancement" + " FROM characters WHERE id=?";
        int strength, dexterity, intelligence, luck, hpPoints, mpPoints, earned;
        try (PreparedStatement statement = c.prepareStatement(sql)) {
            statement.setLong(1, state.characterId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new StatStore.StoreException(StatStore.Failure.CHARACTER_NOT_FOUND);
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

    private static Map<Integer, Integer> resetSkillPoints(Connection c, StatStore.Snapshot state) throws SQLException {
        Map<Integer, Integer> cleared = SkillStore.listSkills(c, state.characterId);
        cleared.keySet().removeIf(skill -> ClassicJobs.skillBook(skill) == 0 || server.CraftingFactory.profession(skill) >= 0);
        if (cleared.isEmpty()) {
            throw new IllegalArgumentException("No job skills to reset");
        }
        try (PreparedStatement statement = c.prepareStatement("DELETE FROM skills WHERE characterid=? AND skillid>=10000 AND skillid NOT BETWEEN 92000000 AND 92059999")) {
            statement.setLong(1, state.characterId);
            statement.executeUpdate();
        }
        StatStore.Snapshot reset = StatStore.read(c, state.characterId);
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

    static void awardProgression(Connection c, long characterId, StatStore.Column column, int value) throws SQLException {
        int level, job;
        try (PreparedStatement statement = c.prepareStatement("SELECT level,job FROM characters WHERE id=? FOR UPDATE")) {
            statement.setLong(1, characterId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new StatStore.StoreException(StatStore.Failure.CHARACTER_NOT_FOUND);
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
                    throw new StatStore.StoreException(StatStore.Failure.CHARACTER_NOT_FOUND);
                }
                rewardedLevel = row.getInt(1);
                rewardedAdvancement = row.getInt(2);
                for (int book = 0; book < banked.length; book++) {
                    banked[book] = row.getInt(book + 3);
                }
            }
        }
        int levels = column == StatStore.Column.LEVEL ? Math.max(0, value - rewardedLevel) : 0;
        int currentJob = column == StatStore.Column.JOB ? value : job;
        int newAdvancement = ClassicJobs.advancement(currentJob);
        int gainedAdvancements = Math.max(0, newAdvancement - rewardedAdvancement);
        int[] sp = ClassicJobs.earnedSkillPoints(rewardedLevel + levels, currentJob, newAdvancement);
        int[] spent = SkillStore.spentByBook(currentJob, SkillStore.listSkills(c, characterId));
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
            statement.setLong(idx++, StatStore.MAX_VITAL - hp);
            statement.setLong(idx++, StatStore.MAX_VITAL - mp);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Level-up HP/MP exceeds the supported range");
            }
        }
        if (levels > 0) {
            // The refill reaches the current maxima, passive bonuses included.
            StatStore.Snapshot state = StatStore.read(c, characterId);
            try (PreparedStatement statement = c.prepareStatement("UPDATE characters SET hp=?,mp=? WHERE id=?")) {
                statement.setInt(1, state.currentMaxHp);
                statement.setInt(2, state.currentMaxMp);
                statement.setLong(3, characterId);
                statement.executeUpdate();
            }
        }
    }
}
