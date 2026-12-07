// Credits: NagasakiGG
package server.life;

import java.util.concurrent.TimeUnit;

import java.util.TreeMap;

import java.util.Set;

import java.util.Map;

import java.util.LinkedHashMap;

import java.util.HashSet;

import java.util.Collection;

import java.util.ArrayList;

import java.math.BigInteger;

import client.GameRuntimeStore;
import constants.ServerConstants;
import java.awt.Point;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import server.maps.MapleMapObject;
import server.maps.MapleMapObjectType;
import server.quest.ClassicQuests;
import tools.DatabaseConnection;

/**
 * A monster on a map, as MoopleDEV's MapleMonster: HP, position and the character that controls it.
 * MapleMap owns every instance and changes it only under its life lock; others see MonsterSnapshot views.
 * giveExpToCharacter applies one server-confirmed kill (EXP, level rewards, quest kill counts); the map
 * owns kill uniqueness.
 */
public final class MapleMonster implements MapleMapObject {

    private static final Logger LOG = Logger.getLogger(MapleMonster.class.getName());

    private final long objectId;
    private final SpawnPoint spawn;
    private final MapleMonsterStats stats;
    private long hp, controller, controllerEpoch, nextMobDamageMs;
    private int x, y, foothold, direction;
    private MonsterMovement lastMovement;
    // Like MoopleDEV's AttackerEntry: party at hit time, or the individual solo attacker.
    // All writes are protected by MapleMap's life lock.
    private final java.util.Map<Long, java.util.Map<Long, Long>> attackers = new java.util.LinkedHashMap<>();
    private final List<MonsterListener> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    public static final class AttackerEntry {
        public final int partyId;
        public final long soloCharacterId;
        public final java.util.Map<Long, Long> damage;

        private AttackerEntry(long group, java.util.Map<Long, Long> damage) {
            partyId = group > 0 ? (int) group : 0;
            soloCharacterId = group < 0 ? -group : 0;
            this.damage = Collections.unmodifiableMap(new java.util.LinkedHashMap<>(damage));
        }
    }

    /** Immutable kill preview, including the last hit, without mutating HP before the reward commits. */
    public List<AttackerEntry> getAttackers(long characterId, int partyId, long finalDamage) {
        java.util.Map<Long, java.util.Map<Long, Long>> preview = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<Long, java.util.Map<Long, Long>> entry : attackers.entrySet()) {
            preview.put(entry.getKey(), new java.util.LinkedHashMap<>(entry.getValue()));
        }
        if (finalDamage > 0) {
            long group = partyId == 0 ? -characterId : partyId;
            preview.computeIfAbsent(group, key -> new java.util.LinkedHashMap<>()).merge(characterId, finalDamage, Math::addExact);
        }
        List<AttackerEntry> result = new java.util.ArrayList<>();
        for (java.util.Map.Entry<Long, java.util.Map<Long, Long>> entry : preview.entrySet()) {
            result.add(new AttackerEntry(entry.getKey(), entry.getValue()));
        }
        return Collections.unmodifiableList(result);
    }

    MapleMonster(long objectId, SpawnPoint spawn, MapleMonsterStats stats, int x, int y, int foothold, int direction) {
        this.objectId = objectId;
        this.spawn = spawn;
        this.stats = stats;
        this.hp = stats.maxHp;
        this.x = x;
        this.y = y;
        this.foothold = foothold;
        this.direction = direction;
    }

    public long getMapObjectId() {
        return objectId;
    }

    @Override
    public int getObjectId() {
        return (int) objectId;
    }

    @Override
    public void setObjectId(int id) {
        throw new UnsupportedOperationException("Monster object IDs are assigned by the map");
    }

    @Override
    public MapleMapObjectType getType() {
        return MapleMapObjectType.MONSTER;
    }

    @Override
    public Point getPosition() {
        return new Point(x, y);
    }

    @Override
    public void setPosition(Point position) {
        x = position.x;
        y = position.y;
    }

    public int getId() {
        return stats.id;
    }

    public SpawnPoint getSpawn() {
        return spawn;
    }

    public MapleMonsterStats getStats() {
        return stats;
    }

    public long getHp() {
        return hp;
    }

    public long getMaxHp() {
        return stats.maxHp;
    }

    public void addListener(MonsterListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(MonsterListener listener) {
        listeners.remove(listener);
    }

    /** Enforces the server-side per-target cooldown between mob-vs-mob hits. */
    public boolean tryConsumeMobDamageCooldown(long nowMs, long cooldownMs) {
        if (nowMs < nextMobDamageMs) {
            return false;
        }
        nextMobDamageMs = nowMs + cooldownMs;
        return true;
    }

    /** MoopleDEV damage: removes up to the remaining HP and returns what was applied. */
    public long damage(long amount) {
        return damage(0, 0, amount);
    }

    public long damage(long characterId, int partyId, long amount) {
        long applied = Math.max(0, Math.min(amount, hp));
        if (characterId > 0 && applied > 0) {
            long group = partyId == 0 ? -characterId : partyId;
            attackers.computeIfAbsent(group, key -> new java.util.LinkedHashMap<>()).merge(characterId, applied, Math::addExact);
        }
        hp -= applied;
        if (applied > 0) {
            for (MonsterListener listener : listeners) {
                listener.monsterDamaged(this, characterId, applied);
            }
            if (hp <= 0) {
                for (MonsterListener listener : listeners) {
                    listener.monsterKilled(this, characterId);
                }
            }
        }
        return applied;
    }

    private final java.util.Map<client.status.MonsterStatus, client.status.MonsterStatusEffect> statuses =
            new java.util.EnumMap<>(client.status.MonsterStatus.class);

    /**
     * MoopleDEV applyStatus: a boss and a dead monster take none, and a running status is not replaced ("cannot be used
     * on monsters already affected"). Returns whether it was applied. Life lock.
     */
    public boolean applyStatus(client.status.MonsterStatusEffect effect) {
        if (stats.boss || hp <= 0 || effect.stati.isEmpty()) return false;
        for (client.status.MonsterStatus status : effect.stati.keySet()) {
            if (statuses.containsKey(status)) return false;
        }
        for (client.status.MonsterStatus status : effect.stati.keySet()) statuses.put(status, effect);
        return true;
    }

    /** Running damage over time per skill; a new one of the same skill replaces the old (MoopleDEV applyStatus). Life lock. */
    private final java.util.Map<Integer, Object> dots = new java.util.HashMap<>();

    public void setDot(int skillId, Object token) {
        dots.put(skillId, token);
    }

    public boolean hasDot(int skillId, Object token) {
        return dots.get(skillId) == token;
    }

    /** Ends exactly this application; false when it is gone already. Life lock. */
    public boolean cancelStatus(client.status.MonsterStatusEffect effect) {
        return statuses.values().removeIf(active -> active == effect);
    }

    /** The running applications, each once. Life lock. */
    public java.util.List<client.status.MonsterStatusEffect> getStatuses() {
        return new java.util.ArrayList<>(new java.util.LinkedHashSet<>(statuses.values()));
    }

    public long getController() {
        return controller;
    }

    public long getControllerEpoch() {
        return controllerEpoch;
    }

    /** A new controller (or none); a pending movement of the previous one no longer applies. */
    public void setController(long characterId) {
        controller = characterId;
        controllerEpoch++;
        lastMovement = null;
    }

    public int getFoothold() {
        return foothold;
    }

    public void setFoothold(int foothold) {
        this.foothold = foothold;
    }

    public int getDirection() {
        return direction;
    }

    public void setDirection(int direction) {
        this.direction = direction;
    }

    public MonsterMovement getLastMovement() {
        return lastMovement;
    }

    public void setLastMovement(MonsterMovement movement) {
        lastMovement = movement;
    }

    /** What a kill gave the character: new stats, EXP and quest kill progress. */
    public static final class ExpReward {
        public final GameRuntimeStore.Snapshot state;
        public final long experience;
        public final int levelsGained;
        public final List<ClassicQuests.Progress> quests;

        private ExpReward(GameRuntimeStore.Snapshot state, long experience, int previousLevel, List<ClassicQuests.Progress> quests) {
            this.state = state;
            this.experience = experience;
            this.levelsGained = state.level - previousLevel;
            this.quests = Collections.unmodifiableList(quests);
        }

        /** This reward followed by a later one: EXP adds up, stats and quest kill counts are the later ones. */
        public ExpReward merge(ExpReward later) {
            java.util.Map<Long, ClassicQuests.Progress> merged = new java.util.LinkedHashMap<>();
            for (ClassicQuests.Progress quest : quests) merged.put(quest.questId, quest);
            for (ClassicQuests.Progress quest : later.quests) merged.put(quest.questId, quest);
            return new ExpReward(later.state, experience + later.experience, state.level - levelsGained, new java.util.ArrayList<>(merged.values()));
        }
    }

    public static ExpReward giveExpToCharacter(long characterId, int templateId, long exp) throws Exception {
        return giveExpToCharacter(characterId, templateId, exp, 1);
    }

    /** All recipients of one kill commit together; a failed recipient cannot cause partial or duplicate EXP. */
    public static java.util.Map<Long, ExpReward> giveExpToParty(int templateId, java.util.Map<Long, Long> shares) throws SQLException {
        if (shares.isEmpty()) return Collections.emptyMap();
        return runCommittedTransaction(connection -> giveExpToParty(connection, templateId, shares),
                "Party reward committed, but its connection could not close");
    }

    /** Caller owns the transaction; character locks use stable ID order across simultaneous kills. */
    public static java.util.Map<Long, ExpReward> giveExpToParty(Connection connection, int templateId,
            java.util.Map<Long, Long> shares) throws SQLException {
        java.util.Map<Long, ExpReward> result = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<Long, Long> share : new java.util.TreeMap<>(shares).entrySet()) {
            result.put(share.getKey(), giveExpToCharacter(connection, share.getKey(), templateId, share.getValue()));
        }
        return result;
    }

    /**
     * Several kills of one template in one transaction (GM /killmob): the summed EXP, the final stats and the
     * final kill count of every quest that advanced.
     */
    public static ExpReward giveExpToCharacter(long characterId, int templateId, long exp, int kills) throws Exception {
        if (kills < 1) {
            throw new IllegalArgumentException("Invalid number of kills");
        }
        return runCommittedTransaction(connection -> {
            ExpReward result = giveExpToCharacter(connection, characterId, templateId, exp);
            for (int kill = 1; kill < kills; kill++) {
                result = result.merge(giveExpToCharacter(connection, characterId, templateId, exp));
            }
            return result;
        }, "Monster reward committed, but its connection could not close");
    }

    private static <T> T runCommittedTransaction(DatabaseConnection.TransactionTask<T, RuntimeException> task, String closeWarning) throws SQLException {
        Connection connection = DatabaseConnection.getConnection();
        boolean committed = false;
        Throwable failure = null;
        try {
            connection.setAutoCommit(false);
            T result = task.run(connection);
            connection.commit();
            committed = true;
            return result;
        } catch (SQLException | RuntimeException rejected) {
            failure = rejected;
            DatabaseConnection.rollbackQuietly(connection, rejected);
            throw rejected;
        } finally {
            try {
                connection.close();
            } catch (SQLException cleanup) {
                if (committed) {
                    // Keep committed monster death rewards published even if closing the connection fails.
                    LOG.log(Level.WARNING, closeWarning, cleanup);
                } else if (failure != null) {
                    failure.addSuppressed(cleanup);
                } else {
                    throw cleanup;
                }
            }
        }
    }

    /** Caller supplies the WZ template EXP and owns commit/rollback, including level rewards. */
    public static ExpReward giveExpToCharacter(Connection connection, long characterId, int templateId, long exp) throws SQLException {
        if (connection.getAutoCommit() || characterId < 1 || characterId > 0xffffffffL || templateId <= 0 || exp < 0) {
            throw new IllegalArgumentException("Invalid monster reward or missing transaction");
        }
        ServerConstants.getProperties();
        long experience = Math.multiplyExact(exp, (long) ServerConstants.EXP_RATE);
        Savepoint reward = connection.setSavepoint();
        try {
            int previousLevel;
            try (PreparedStatement query = connection.prepareStatement("SELECT c.level FROM characters c JOIN accounts a ON a.id=c.accountid WHERE c.id=? AND a.banned=FALSE FOR UPDATE")) {
                query.setLong(1, characterId);
                try (ResultSet row = query.executeQuery()) {
                    if (!row.next()) throw new SQLException("Monster reward character is unavailable");
                    previousLevel = row.getInt(1);
                }
            }
            GameRuntimeStore.addExperience(connection, characterId, experience);
            List<ClassicQuests.Progress> quests = ClassicQuests.monsterKilled(connection, characterId, templateId);
            GameRuntimeStore.Snapshot state = GameRuntimeStore.read(connection, characterId);
            if (state == null) throw new SQLException("Monster reward character disappeared");
            connection.releaseSavepoint(reward);
            return new ExpReward(state, experience, previousLevel, quests);
        } catch (SQLException | RuntimeException failure) {
            try { connection.rollback(reward); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
            try { connection.releaseSavepoint(reward); } catch (SQLException release) { failure.addSuppressed(release); }
            throw failure;
        }
    }

    /** Classic party EXP, calculated from counted damage and eligibility at the monster's death. */
    public static final class PartyExperience {
        public static final long ACTIVITY_WINDOW_NANOS = TimeUnit.SECONDS.toNanos(10);
        public static final long NO_ACTIVITY = Long.MIN_VALUE;

        private PartyExperience() { }

        public static boolean isActive(long lastActivity, long now) {
            long elapsed = now - lastActivity;
            return lastActivity != NO_ACTIVITY && elapsed >= 0 && elapsed <= ACTIVITY_WINDOW_NANOS;
        }

        public static final class Member {
            public final long characterId, damage;
            public final int partyId, level;
            public final boolean eligible;

            /** partyId 0 means solo; eligibility includes presence on this map and recent activity. */
            public Member(long characterId, int partyId, int level, long damage, boolean eligible) {
                if (characterId <= 0 || partyId < 0 || level < 1 || damage < 0) {
                    throw new IllegalArgumentException("Invalid EXP participant");
                }
                this.characterId = characterId;
                this.partyId = partyId;
                this.level = level;
                this.damage = damage;
                this.eligible = eligible;
            }
        }

        public static final class Share {
            public final long base, bonus, total;
            public final int bonusPercent;

            private Share(long base, int bonusPercent) {
                this.base = base;
                this.bonusPercent = bonusPercent;
                bonus = bonusPercent > 0 ? Math.max(1, round(BigInteger.valueOf(base).multiply(BigInteger.valueOf(bonusPercent)),
                        BigInteger.valueOf(100))) : 0;
                total = Math.addExact(base, bonus);
            }
        }

        public static Map<Long, Share> allocate(long mobExp, long mobMaxHp, Collection<Member> members) {
            if (mobExp < 0 || mobMaxHp <= 0) throw new IllegalArgumentException("Invalid monster EXP or HP");
            Map<Long, List<Member>> groups = new LinkedHashMap<>();
            Set<Long> ids = new HashSet<>();
            long totalDamage = 0;
            for (Member member : members) {
                if (!ids.add(member.characterId)) throw new IllegalArgumentException("Duplicate EXP participant");
                totalDamage = Math.addExact(totalDamage, member.damage);
                long group = member.partyId == 0 ? -member.characterId : member.partyId;
                groups.computeIfAbsent(group, key -> new ArrayList<>()).add(member);
            }
            if (totalDamage > mobMaxHp) throw new IllegalArgumentException("Counted damage exceeds monster HP");
            Map<Long, Share> rewards = new TreeMap<>();
            for (List<Member> group : groups.values()) {
                long partyDamage = 0, eligibleLevels = 0;
                int eligibleMembers = 0, damagers = 0;
                for (Member member : group) {
                    partyDamage = Math.addExact(partyDamage, member.damage);
                    if (member.eligible) {
                        eligibleLevels += member.level;
                        eligibleMembers++;
                        if (member.damage > 0) damagers++;
                    }
                }
                if (partyDamage == 0 || eligibleMembers == 0) continue;
                int bonusPercent = Math.min(30, 10 * (eligibleMembers - 1)) + 5 * Math.max(0, damagers - 1);
                BigInteger levels = BigInteger.valueOf(eligibleLevels);
                BigInteger denominator = BigInteger.valueOf(mobMaxHp).multiply(levels).multiply(BigInteger.valueOf(5));
                for (Member member : group) {
                    if (!member.eligible) continue;
                    // Pool * (0.8 * level / eligibleLevels + 0.2 * damage / partyDamage)
                    // = mobExp * (4 * partyDamage * level + damage * eligibleLevels) / (5 * maxHP * eligibleLevels).
                    // Keep the pool fractional; round only the share, then its bonus, both halves up.
                    BigInteger weighted = BigInteger.valueOf(partyDamage).multiply(BigInteger.valueOf(4L * member.level))
                            .add(BigInteger.valueOf(member.damage).multiply(levels));
                    long share = Math.max(1, round(BigInteger.valueOf(mobExp).multiply(weighted), denominator));
                    rewards.put(member.characterId, new Share(share, bonusPercent));
                }
            }
            return rewards;
        }

        private static long round(BigInteger numerator, BigInteger denominator) {
            BigInteger[] parts = numerator.divideAndRemainder(denominator);
            if (parts[1].shiftLeft(1).compareTo(denominator) >= 0) parts[0] = parts[0].add(BigInteger.ONE);
            return parts[0].longValueExact();
        }
    }
}
