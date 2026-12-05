// Credits: NagasakiGG
package server;

import java.io.IOException;

/**
 * Loads the cached game data (quest catalog, recurring quest groups, crafting recipes, skill catalog) once when the
 * channel server starts, as MoopleDEV does with its providers, so the first login after a restart does
 * not load it. The main first-login cost (6-11 s, measured 2026-11-22) was the full parse of each worn
 * item's Character.wz image; MapleItemInformationProvider.getEquipInfoValues now reads only the info node.
 */
public final class DataWarmup {

    private DataWarmup() {
    }

    /** Runs the warm-up; failures are reported and leave the lazy loading in place. */
    public static void run() {
        long start = System.currentTimeMillis();
        try {
            tools.DatabaseConnection.getConnection().close();
            server.quest.MapleQuest.getAll();
            server.quest.RecurringQuests.getGroups();
            CraftingFactory.getRecipes();
            client.SkillFactory.Catalog skills = client.SkillFactory.loadAllSkills();
            System.out.println("Skill catalog: " + skills.getSkills().size() + " skills from " + skills.getBooks().size()
                    + " books, fingerprint " + skills.getFingerprint().substring(0, 16) + ", " + skills.getDiagnostics().size() + " diagnostics");
            for (String line : skills.getDiagnostics()) System.out.println("  skill data: " + line);
            System.out.println("Game data loaded in " + (System.currentTimeMillis() - start) + " ms");
        } catch (IOException | java.sql.SQLException | RuntimeException failure) {
            System.err.println("Game data warm-up incomplete: " + failure);
        }
    }
}
