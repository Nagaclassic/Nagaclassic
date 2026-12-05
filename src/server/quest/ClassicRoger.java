// Credits: NagasakiGG
package server.quest;

import client.CharacterStore;
import constants.ServerConstants;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import tools.DatabaseConnection;
import server.MapleItemInformationProvider;

/**
 * Roger's one-use tutorial item, tied to the accepted quest.
 */
public final class ClassicRoger {

    public static final int QUEST = 1002;
    public static final int NPC = 3;
    public static final int APPLE = 2010000;
    public static final int SLOT = 1;
    private static Integer appleHealing;

    public enum State {

        INACTIVE,
        HAS_APPLE,
        ATE_APPLE;
    }

    private ClassicRoger() {
    }

    private static int initialHp() {
        String value = ServerConstants.getProperties().getProperty("quest.1002.initialHp", Integer.toString(ServerConstants.QUEST_1002_INITIAL_HP)).trim();
        try {
            int hp = Integer.parseInt(value);
            if (hp > 0) return hp;
        } catch (NumberFormatException invalid) {
            throw new IllegalStateException("Configure a positive quest.1002.initialHp", invalid);
        }
        throw new IllegalStateException("Configure a positive quest.1002.initialHp");
    }

    private static synchronized int appleHealing() {
        if (appleHealing == null) {
            try {
                int hp = MapleItemInformationProvider.getInstance().getItemEffectHp(APPLE);
                if (hp <= 0) throw new IOException("Tutorial item has no positive WZ HP effect");
                appleHealing = hp;
            } catch (IOException | NumberFormatException invalid) {
                throw new IllegalStateException("Cannot load tutorial item healing from WZ", invalid);
            }
        }
        return appleHealing;
    }

    public static State state(long characterId) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return state(connection, characterId);
        }
    }

    public static State state(Connection connection, long characterId) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("SELECT r.progress FROM questprogress r JOIN queststatus q " + "ON q.queststatusid=r.queststatusid " + "WHERE q.characterid=? AND q.quest=? AND q.status=1" + " AND r.progressid=?")) {
            query.setLong(1, characterId);
            query.setInt(2, QUEST);
            query.setInt(3, APPLE);
            try (ResultSet row = query.executeQuery()) {
                if (!row.next()) {
                    return State.INACTIVE;
                }
                return "1".equals(row.getString(1)) ? State.ATE_APPLE : State.HAS_APPLE;
            }
        }
    }

    public static State accept(CharacterStore.Stored character) throws Exception {
        return DatabaseConnection.inTransaction(connection -> accept(connection, character));
    }

    public static State accept(Connection connection, CharacterStore.Stored character) throws IOException, SQLException {
        lockCharacter(connection, character.id);
        ClassicQuests.Progress progress = ClassicQuests.apply(connection, character, QUEST, NPC, false, true, -1);
        if (progress == null || progress.completed()) {
            return State.INACTIVE;
        }
        State prior = state(connection, character.id);
        if (prior != State.INACTIVE) return prior;
        try (PreparedStatement grant = connection.prepareStatement("INSERT INTO questprogress(queststatusid,progressid,progress)" + " SELECT queststatusid,?,'0' FROM queststatus WHERE" + " characterid=? AND quest=? AND status=1 ON DUPLICATE KEY" + " UPDATE progress=progress")) {
            grant.setInt(1, APPLE);
            grant.setLong(2, character.id);
            grant.setInt(3, QUEST);
            grant.executeUpdate();
        }
        try (PreparedStatement health = connection.prepareStatement("UPDATE characters SET hp=LEAST(maxhp,?) WHERE id=?")) {
            health.setInt(1, initialHp());
            health.setLong(2, character.id);
            health.executeUpdate();
        }
        return state(connection, character.id);
    }

    static void lockCharacter(Connection connection, long characterId) throws SQLException {
        if (connection.getAutoCommit()) throw new SQLException("Tutorial item changes require a transaction");
        try (PreparedStatement query = connection.prepareStatement("SELECT id FROM characters WHERE id=? FOR UPDATE")) {
            query.setLong(1, characterId);
            try (ResultSet row = query.executeQuery()) {
                if (!row.next()) throw new SQLException("Tutorial character is missing");
            }
        }
    }

    public static boolean consume(long characterId) throws Exception {
        return DatabaseConnection.inTransaction(connection -> consume(connection, characterId));
    }

    public static boolean consume(Connection connection, long characterId) throws SQLException {
        lockCharacter(connection, characterId);
        int healing = appleHealing();
        try (PreparedStatement use = connection.prepareStatement("UPDATE questprogress r JOIN queststatus q ON" + " q.queststatusid=r.queststatusid SET" + " r.progress='1' WHERE q.characterid=? AND q.quest=?" + " AND r.progressid=? AND r.progress='0' AND q.status=1")) {
            use.setLong(1, characterId);
            use.setInt(2, QUEST);
            use.setInt(3, APPLE);
            if (use.executeUpdate() != 1) return false;
        }
        // Capped at the current maximum (passive bonuses included), like every recovery.
        client.GameRuntimeStore.heal(connection, characterId, healing, 0);
        return true;
    }
}
