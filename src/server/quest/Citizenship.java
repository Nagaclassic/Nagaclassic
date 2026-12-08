// Credits: NagasakiGG
package server.quest;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import tools.DatabaseConnection;

/**
 * Account-shared Town Citizenship state stored as protected QuestRecordEx ID 510000
 * in queststatus + questprogress ("st1=...;gr1=...;ct1=...;st2=...;gr2=...;ct2=...").
 */
public final class Citizenship {

    /** Client QuestRecordEx ID (18.11 0x140327750, CUIUserInfo 0x14123F700). */
    public static final long RECORD_ID = 510000L;
    public static final int HENESYS = 1;
    public static final int KERNING = 2;
    public static final int MAX_GRADE = 10;

    /** Minimum contribution needed to promote into grade 2..10 (18.11 0x140328080). */
    private static final int[] GRADE_THRESHOLDS = {
        0, 0, 1500, 3500, 4000, 4500, 5000, 5500, 6000, 6500, 8500
    };

    private Citizenship() {
    }

    /** Account-wide status across Henesys (1) and Kerning City (2). */
    public static final class State {

        public static final State EMPTY = new State(0, 0, 0, 0, 0, 0);

        private final int[] st;
        private final int[] gr;
        private final int[] ct;

        public State(int st1, int gr1, int ct1, int st2, int gr2, int ct2) {
            this.st = new int[] { st1, st2 };
            this.gr = new int[] { gr1, gr2 };
            this.ct = new int[] { ct1, ct2 };
        }

        public static State parse(String raw) {
            int st1 = 0, gr1 = 0, ct1 = 0, st2 = 0, gr2 = 0, ct2 = 0;
            if (raw != null && !raw.isEmpty()) {
                for (String part : raw.split(";")) {
                    int eq = part.indexOf('=');
                    if (eq <= 0) {
                        continue;
                    }
                    String key = part.substring(0, eq).trim();
                    int val;
                    try {
                        val = Integer.parseInt(part.substring(eq + 1).trim());
                    } catch (NumberFormatException ignored) {
                        continue;
                    }
                    switch (key) {
                        case "st1": st1 = val; break;
                        case "gr1": gr1 = val; break;
                        case "ct1": ct1 = val; break;
                        case "st2": st2 = val; break;
                        case "gr2": gr2 = val; break;
                        case "ct2": ct2 = val; break;
                        default: break;
                    }
                }
            }
            return new State(st1, gr1, ct1, st2, gr2, ct2);
        }

        public int state(int town) {
            return isValidTown(town) ? st[town - 1] : 0;
        }

        public int grade(int town) {
            return isValidTown(town) ? gr[town - 1] : 0;
        }

        public int contribution(int town) {
            return isValidTown(town) ? ct[town - 1] : 0;
        }

        public int activeTown() {
            if (st[0] == 1) {
                return HENESYS;
            }
            if (st[1] == 1) {
                return KERNING;
            }
            return 0;
        }

        public boolean isActiveTown(int town) {
            return isValidTown(town) && activeTown() == town;
        }

        public boolean isEmpty() {
            return st[0] == 0 && gr[0] == 0 && ct[0] == 0 && st[1] == 0 && gr[1] == 0 && ct[1] == 0;
        }

        private State withContribution(int town, int nextContribution) {
            if (!isValidTown(town)) {
                return this;
            }
            return town == HENESYS
                    ? new State(st[0], gr[0], nextContribution, st[1], gr[1], ct[1])
                    : new State(st[0], gr[0], ct[0], st[1], gr[1], nextContribution);
        }

        public String format() {
            return "st1=" + st[0] + ";gr1=" + gr[0] + ";ct1=" + ct[0]
                    + ";st2=" + st[1] + ";gr2=" + gr[1] + ";ct2=" + ct[1];
        }

        @Override
        public String toString() {
            return format();
        }
    }

    /** Result of applying a citizenshipContr quest act inside a transaction. */
    public static final class ContributionResult {

        public final int town;
        public final int gained;
        public final State state;

        ContributionResult(int town, int gained, State state) {
            this.town = town;
            this.gained = gained;
            this.state = state;
        }
    }

    public static boolean isValidTown(int town) {
        return town == HENESYS || town == KERNING;
    }

    /** Minimum contribution to advance into targetGrade (2..10; 18.11 0x140328080). */
    public static int thresholdForGrade(int targetGrade) {
        return targetGrade >= 1 && targetGrade <= MAX_GRADE ? GRADE_THRESHOLDS[targetGrade] : 0;
    }

    /** Citizen Shop Discount percentage by grade (18.11 0x140327EF0): 5..21% for grades 1..9, 25% at 10. */
    private static int shopDiscountPercent(int grade) {
        if (grade >= MAX_GRADE) {
            return 25;
        }
        return grade >= 1 ? 2 * grade + 3 : 0;
    }

    /** Citizen Storage Discount percentage by grade (18.11 0x140327F20): 5% * grade for 1..10. */
    private static int storageDiscountPercent(int grade) {
        return grade >= 1 && grade <= MAX_GRADE ? 5 * grade : 0;
    }

    /** Applies percent discount with client half-up rounding (18.11 0x141FB4310, 0x140327F40). */
    private static int roundHalfUpPercentOff(int basePrice, int percent) {
        double value = (double) (100 - percent) * (double) basePrice / 100.0;
        if (((long) (value * 10.0)) % 10L >= 5L) {
            value += 1.0;
        }
        return (int) value;
    }

    /** Discounted unit shop price when citizen of discountTown (18.11 0x140328520). */
    public static int discountedShopPrice(State state, int discountTown, int unitPrice) {
        if (state == null || unitPrice <= 0 || !isValidTown(discountTown) || !state.isActiveTown(discountTown)) {
            return unitPrice;
        }
        int pct = shopDiscountPercent(state.grade(discountTown));
        return pct > 0 ? roundHalfUpPercentOff(unitPrice, pct) : unitPrice;
    }

    /** Discounted storage fee when citizen of npcTown (18.11 0x14214D310, 0x140327F40). */
    public static int discountedStorageFee(State state, int npcTown, int baseFee) {
        if (state == null || baseFee <= 0 || !isValidTown(npcTown) || !state.isActiveTown(npcTown)) {
            return baseFee;
        }
        int pct = storageDiscountPercent(state.grade(npcTown));
        return pct > 0 ? roundHalfUpPercentOff(baseFee, pct) : baseFee;
    }

    /** Evaluates Quest.wz citizenshipContr amountFormula (18.11 0x140328750). */
    public static int evalFormula(String formula, int citizenshipGrade) {
        if (formula == null || formula.trim().isEmpty()) {
            throw new IllegalArgumentException("Empty citizenship formula");
        }
        FormulaParser parser = new FormulaParser(formula, citizenshipGrade);
        int value = parser.parseExpression();
        parser.skipWhitespace();
        if (!parser.atEnd()) {
            throw new IllegalArgumentException("Unexpected trailing token in formula: " + formula);
        }
        return value;
    }

    private static final class FormulaParser {

        private final String input;
        private final int grade;
        private int pos;

        FormulaParser(String input, int grade) {
            this.input = input;
            this.grade = grade;
        }

        boolean atEnd() {
            return pos >= input.length();
        }

        void skipWhitespace() {
            while (pos < input.length() && (input.charAt(pos) == ' ' || input.charAt(pos) == '\t')) {
                pos++;
            }
        }

        int parseExpression() {
            int value = parseTerm();
            while (true) {
                skipWhitespace();
                if (atEnd()) {
                    return value;
                }
                char op = input.charAt(pos);
                if (op == '+') {
                    pos++;
                    value += parseTerm();
                } else if (op == '-') {
                    pos++;
                    value -= parseTerm();
                } else {
                    return value;
                }
            }
        }

        int parseTerm() {
            int value = parseFactor();
            while (true) {
                skipWhitespace();
                if (atEnd()) {
                    return value;
                }
                char op = input.charAt(pos);
                if (op == 'x' || op == '*') {
                    pos++;
                    value *= parseFactor();
                } else {
                    return value;
                }
            }
        }

        int parseFactor() {
            skipWhitespace();
            if (atEnd()) {
                throw new IllegalArgumentException("Unexpected end of formula: " + input);
            }
            char c = input.charAt(pos);
            if (c == '(') {
                pos++;
                int inner = parseExpression();
                skipWhitespace();
                if (atEnd() || input.charAt(pos) != ')') {
                    throw new IllegalArgumentException("Missing ')' in formula: " + input);
                }
                pos++;
                return inner;
            }
            if (input.startsWith("citizenshipGrade", pos)) {
                pos += "citizenshipGrade".length();
                return grade;
            }
            if (c >= '0' && c <= '9') {
                int num = 0;
                while (pos < input.length() && input.charAt(pos) >= '0' && input.charAt(pos) <= '9') {
                    num = num * 10 + (input.charAt(pos) - '0');
                    pos++;
                }
                return num;
            }
            throw new IllegalArgumentException("Unexpected token at " + pos + " in formula: " + input);
        }
    }

    public static State loadAccount(long accountId) throws Exception {
        try (Connection connection = DatabaseConnection.getConnection()) {
            return loadAccount(connection, accountId);
        }
    }

    public static State loadAccount(Connection connection, long accountId) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT r.progress FROM questprogress r"
                        + " JOIN queststatus q ON q.queststatusid = r.queststatusid"
                        + " JOIN characters c ON c.id = q.characterid"
                        + " WHERE c.accountid = ? AND q.quest = " + RECORD_ID
                        + " AND r.progressid = 0 ORDER BY q.time DESC, q.queststatusid DESC LIMIT 1")) {
            query.setLong(1, accountId);
            try (ResultSet row = query.executeQuery()) {
                return row.next() ? State.parse(row.getString(1)) : State.EMPTY;
            }
        }
    }

    public static void saveAccount(Connection connection, long characterId, long accountId, State state, long nowMs)
            throws SQLException {
        String encoded = state.format();
        try (PreparedStatement status = connection.prepareStatement(
                "INSERT INTO queststatus(characterid, quest, status, `time`, forfeited) VALUES (?, " + RECORD_ID + ", 1, ?, 0)"
                        + " ON DUPLICATE KEY UPDATE status = 1, `time` = VALUES(`time`)")) {
            status.setLong(1, characterId);
            status.setLong(2, nowMs);
            status.executeUpdate();
        }
        try (PreparedStatement progress = connection.prepareStatement(
                "INSERT INTO questprogress(queststatusid, progressid, progress)"
                        + " SELECT queststatusid, 0, ? FROM queststatus WHERE characterid = ? AND quest = " + RECORD_ID
                        + " ON DUPLICATE KEY UPDATE progress = VALUES(progress)")) {
            progress.setString(1, encoded);
            progress.setLong(2, characterId);
            progress.executeUpdate();
        }
        try (PreparedStatement sync = connection.prepareStatement(
                "UPDATE questprogress r JOIN queststatus q ON q.queststatusid = r.queststatusid"
                        + " JOIN characters c ON c.id = q.characterid"
                        + " SET r.progress = ? WHERE c.accountid = ? AND q.quest = " + RECORD_ID + " AND r.progressid = 0")) {
            sync.setString(1, encoded);
            sync.setLong(2, accountId);
            sync.executeUpdate();
        }
    }

    /**
     * Grants contribution for an active citizenship town, capping at the next grade threshold
     * (18.11 0x140328080: extra past the threshold is capped/lost until promotion).
     */
    public static ContributionResult addContribution(Connection connection, long characterId, long accountId,
            int town, int amount, long nowMs) throws SQLException {
        State current = loadAccount(connection, accountId);
        if (!current.isActiveTown(town) || amount <= 0) {
            return new ContributionResult(town, 0, current);
        }
        int grade = current.grade(town);
        if (grade < 1 || grade >= MAX_GRADE) {
            return new ContributionResult(town, 0, current);
        }
        int cur = current.contribution(town);
        int cap = thresholdForGrade(grade + 1);
        int next = cap > 0 ? Math.min(cap, cur + amount) : cur;
        int gained = Math.max(0, next - cur);
        if (gained == 0) {
            return new ContributionResult(town, 0, current);
        }
        State updated = current.withContribution(town, next);
        saveAccount(connection, characterId, accountId, updated, nowMs);
        return new ContributionResult(town, gained, updated);
    }
}
