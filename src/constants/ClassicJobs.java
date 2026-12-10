// Credits: NagasakiGG
package constants;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import provider.MapleData;
import provider.MapleDataTool;

/**
 * Character jobs backed by the installed Classic skill books.
 */
public final class ClassicJobs {

    public static final int GAME_MASTER = 800;
    private static volatile Map<Integer, String> names;

    private ClassicJobs() {
    }

    public static Map<Integer, String> available() {
        Map<Integer, String> result = names;
        if (result == null) result = loadNames();
        return new LinkedHashMap<>(result);
    }

    private static synchronized Map<Integer, String> loadNames() {
        if (names != null) return names;
        MapleData strings;
        try {
            strings = client.SkillFactory.getSkillStrings();
        } catch (IOException missing) {
            throw new IllegalStateException("Missing installed skill names: String.wz/Skill.img", missing);
        }
        Map<Integer, String> installed = new TreeMap<>();
        try {
            for (int id : client.SkillFactory.getSkillBookIds()) {
                if (id == 0 || advancement(id) > 0) installed.put(id, bookName(strings, id));
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot read installed skill books", failure);
        }
        if (strings.getChildByPath(Integer.toString(GAME_MASTER)) != null)
            installed.put(GAME_MASTER, bookName(strings, GAME_MASTER));
        names = Collections.unmodifiableMap(installed);
        return names;
    }

    private static String bookName(MapleData strings, int id) {
        String key = String.format(Locale.ROOT, "%03d/bookName", id);
        return MapleDataTool.getString(key, strings, "Job " + id);
    }

    public static boolean hasSkillData(long id) {
        return client.SkillFactory.hasSkillBook(id);
    }

    public static int advancement(int job) {
        // The installed Classic implementation supports the three explorer advancements.
        // Skill-book inventory supplies the available jobs; unrelated modern books are excluded.
        if (job == 0 || job == GAME_MASTER || job / 100 < 1 || job / 100 > 4 || !hasSkillData(job)) return 0;
        if (job % 100 == 0) return 1;
        int branch = job % 100 / 10;
        if (branch < 1 || branch > 3) return 0;
        return job % 10 == 0 ? 2 : job % 10 == 1 ? 3 : 0;
    }

    /** Whether a player of this job and level may advance to the next job. */
    public static boolean canAdvance(int job, int next, int level) {
        int step = advancement(next);
        if (job == GAME_MASTER || step == 0 || step != advancement(job) + 1) return false;
        if (step == 1) return job == 0 && level >= (next / 100 == 2 ? 8 : 10);
        if (job / 100 != next / 100 || (step == 3 && job / 10 != next / 10)) return false;
        return level >= (step == 2 ? 30 : 70);
    }

    /** The job whose skill book holds a skill ID (MoopleEurope skillId / 10000). */
    public static int skillBook(int skillId) {
        return skillId / 10000;
    }

    /** skillBook for unchecked wire values. */
    public static long skillBook(long skillId) {
        return skillId / 10000;
    }

    public static boolean supportsSkillBook(int job, int bookJob) {
        return job != GAME_MASTER && matchesSkillLineage(job, bookJob) && hasSkillData(bookJob);
    }

    public static boolean matchesSkillLineage(int job, int bookJob) {
        if (bookJob == 0) {
            return true;
        }
        int book = advancement(bookJob);
        if (book == 0 || book > advancement(job) || job / 100 != bookJob / 100) {
            return false;
        }
        return book == 1 || (book == 2 ? job / 10 == bookJob / 10 : job == bookJob);
    }

    public static int[] earnedSkillPoints(int level, int job, int advancement) {
        int[] points = new int[4];
        points[0] = Math.min(9, level - 1);
        if (job == GAME_MASTER) {
            return points;
        }
        int first = job / 100 == 2 ? 8 : 10;
        if (advancement >= 1 && level >= first) {
            points[1] = 1 + 3 * (Math.min(level, 30) - first);
        }
        if (advancement >= 2 && level >= 30) {
            points[2] = 1 + 3 * (Math.min(level, 70) - 30);
        }
        if (advancement >= 3 && level >= 70) {
            points[3] = 1 + 3 * (level - 70);
        }
        return points;
    }
}
