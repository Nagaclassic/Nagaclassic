package client;

import constants.ClassicFormulas;
import java.sql.*;
import tools.DatabaseConnection;

/**
 * Current HP and MP: recovery, damage with death EXP loss and Safety Charm, revive, and skill costs.
 */
public final class VitalsStore {

    private VitalsStore() {
    }

    public static final int DEFAULT_REVIVE_HP = 50;

    /**
     * Recovery inside the caller's transaction: HP and MP rise by the given amounts, capped at the current
     * maxima with passive bonuses (MoopleDEV MapleStatEffect.applyTo for hp/mp/hpR/mpR, getCurrentMaxHp).
     */
    public static StatStore.Snapshot heal(Connection c, long characterId, long hp, long mp) throws SQLException {
        StatStore.transaction(c);
        if (hp < 0 || mp < 0) {
            throw new IllegalArgumentException("Negative recovery");
        }
        StatStore.Snapshot before = StatStore.read(c, characterId);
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
        StatStore.Snapshot result = StatStore.read(c, characterId);
        if (result == null) {
            throw new SQLException("Character is missing");
        }
        return result;
    }

    /** Result of taking damage, including any death EXP loss or consumed Safety Charm. */
    public static final class HurtResult {

        public final StatStore.Snapshot state;
        public final long expLost;
        public final CashShopStore.BagItem safetyCharm;

        HurtResult(StatStore.Snapshot state, long expLost, CashShopStore.BagItem safetyCharm) {
            this.state = state;
            this.expLost = expLost;
            this.safetyCharm = safetyCharm;
        }
    }

    /**
     * Damage inside the caller's transaction: guardPercent of it is taken from MP (at most the current MP), the rest
     * from HP, never below 0. null when the character is dead already.
     */
    public static StatStore.Snapshot hurt(Connection c, long characterId, int damage, int guardPercent) throws SQLException {
        HurtResult result = hurt(c, 0L, characterId, damage, guardPercent, 0L);
        return result == null ? null : result.state;
    }

    /**
     * Damage inside the caller's transaction with Classic death EXP loss (MeowDB: {@code floor(expToNext * (5 + 20 / baseLUK) / 100)})
     * unless a Safety Charm is consumed from the character's cash bag. null when the character is dead already.
     */
    public static HurtResult hurt(Connection c, long accountId, long characterId, int damage, int guardPercent, long now) throws SQLException {
        StatStore.transaction(c);
        if (damage <= 0 || guardPercent < 0 || guardPercent > 100) {
            throw new IllegalArgumentException("Invalid damage");
        }
        // Party EXP/level-up rewards can run outside this character's session monitor.
        // Lock before reading vitals, and keep the Cash Shop's account -> character order.
        if (accountId > 0) {
            try { CashShopStore.lockCharacter(c, accountId, characterId); }
            catch (CashShopStore.Rejected rejected) { throw new SQLException("Cannot lock damage recipient", rejected); }
        } else {
            StatStore.lockCharacter(c, characterId);
        }
        StatStore.Snapshot before = StatStore.read(c, characterId);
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
        return new HurtResult(StatStore.read(c, characterId), expLost, safetyCharm);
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
        StatStore.transaction(c);
        StatStore.nativeId(characterId);
        if (hp <= 0) throw new IllegalArgumentException("Invalid revive HP");
        boolean full;
        try (PreparedStatement statement = c.prepareStatement("SELECT hp,safetyCharmRevive FROM characters WHERE id=? FOR UPDATE")) {
            statement.setLong(1, characterId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next() || row.getInt(1) != 0) return false;
                full = row.getBoolean(2);
            }
        }
        StatStore.Snapshot state = StatStore.read(c, characterId);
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
    public static StatStore.Snapshot spend(Connection c, long characterId, int hp, int mp) throws SQLException {
        StatStore.transaction(c);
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
        return StatStore.read(c, characterId);
    }
}
