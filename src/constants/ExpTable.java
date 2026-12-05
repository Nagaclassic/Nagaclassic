// Credits: NagasakiGG
package constants;

/**
 * MoopleDEV-style EXP table: level-indexed array and getExpNeededForLevel().
 * Generated once from Classic World's four EXP formulas, not MoopleDEV v83 values.
 * Levels 97..99 require long; natural progression caps at 100.
 */
public final class ExpTable {
    public static final int MAX_LEVEL = 100;
    private static final long[] exp = createExpTable();

    private ExpTable() {
    }

    private static long[] createExpTable() {
        long[] table = new long[MAX_LEVEL];
        for (int level = 1; level < MAX_LEVEL; level++) {
            long squared = (long) level * level;
            if (level <= 5) {
                // (floor(level^2 / 2) + 15) * level
                table[level] = (squared / 2 + 15) * level;
            } else if (level <= 50) {
                // q = floor(level^2 / 3); EXP = (q + 19) * q
                long q = squared / 3;
                table[level] = (q + 19) * q;
            } else if (level <= 89) {
                // trunc(previous EXP * 1.0548), exactly, without floating-point rounding.
                table[level] = table[level - 1] * 10548L / 10000L;
            } else {
                // trunc(previous EXP * 2.1); truncate separately at every level.
                table[level] = table[level - 1] * 21L / 10L;
            }
        }
        return table;
    }

    public static long getExpNeededForLevel(int level) {
        if (level <= 0 || level >= MAX_LEVEL) {
            throw new IllegalArgumentException("No EXP requirement at level " + level);
        }
        return exp[level];
    }
}
