// Credits: NagasakiGG
package server.quest;

import client.CharacterStore;
import client.GameRuntimeStore;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import tools.DatabaseConnection;

/**
 * Quest transactions shared by JS-authorized and WZ-only conversations.
 */
public final class QuestTransactions {

    public static final class Start {

        public final ClassicQuests.Progress progress;
        public final boolean tutorialAppleGranted;
        public final int tutorialHp;

        Start(ClassicQuests.Progress progress, boolean granted, int hp) {
            this.progress = progress;
            tutorialAppleGranted = granted;
            tutorialHp = hp;
        }
    }

    private QuestTransactions() {
    }

    public static Start start(CharacterStore.Stored character, long quest, long npc, boolean scriptAuthorized) throws Exception {
        return DatabaseConnection.inTransaction(connection -> start(connection, character, quest, npc, scriptAuthorized));
    }

    /**
     * Applies within the caller's transaction; the caller owns commit and rollback.
     */
    public static Start start(Connection connection, CharacterStore.Stored character, long quest, long npc, boolean scriptAuthorized) throws IOException, SQLException {
        if (connection.getAutoCommit()) {
            throw new SQLException("Quest start requires an explicit transaction");
        }
        if (scriptAuthorized && quest == ClassicRoger.QUEST) ClassicRoger.lockCharacter(connection, character.id);
        ClassicQuests.Progress progress = ClassicQuests.apply(connection, character, quest, npc, false, scriptAuthorized, -1);
        if (progress == null || progress.completed()) {
            return null;
        }
        boolean granted = false;
        int hp = character.runtime.hp;
        if (scriptAuthorized && quest == ClassicRoger.QUEST && npc == ClassicRoger.NPC) {
            ClassicRoger.State prior = ClassicRoger.state(connection, character.id);
            ClassicRoger.State state = ClassicRoger.accept(connection, character);
            granted = prior == ClassicRoger.State.INACTIVE && state == ClassicRoger.State.HAS_APPLE;
            hp = GameRuntimeStore.read(connection, character.id).hp;
        }
        return new Start(progress, granted, hp);
    }

    public static ClassicQuests.Progress complete(CharacterStore.Stored character, long quest, long npc, boolean scriptAuthorized, int selection) throws Exception {
        return DatabaseConnection.inTransaction(connection -> complete(connection, character, quest, npc, scriptAuthorized, selection));
    }

    /**
     * Applies within the caller's transaction; the caller owns commit and rollback.
     */
    public static ClassicQuests.Progress complete(Connection connection, CharacterStore.Stored character, long quest, long npc, boolean scriptAuthorized, int selection) throws IOException, SQLException {
        if (connection.getAutoCommit()) {
            throw new SQLException("Quest completion requires an explicit transaction");
        }
        return ClassicQuests.apply(connection, character, quest, npc, true, scriptAuthorized, selection);
    }

    static boolean itemRequirement(Connection connection, long character, long quest, int item) throws SQLException {
        return quest == ClassicRoger.QUEST && item == ClassicRoger.APPLE && ClassicRoger.state(connection, character) == ClassicRoger.State.ATE_APPLE;
    }
}
