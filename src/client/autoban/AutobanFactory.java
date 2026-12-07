// Credits: NagasakiGG
package client.autoban;

import client.MapleCharacter;
import java.io.IOException;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * MoopleDEV AutobanFactory: the violations the server checks and their settings. A rule is a server-side
 * check inside the gameplay handler of an existing action (no own packet).
 *
 * NagaClassic: every rule has a mode, set with autoban.&lt;rule&gt;=off|log|reject|ban in server.properties:
 * - off: not checked.
 * - log: the action goes ahead; the evidence is written to the autoban log.
 * - reject: the action is refused; the evidence is logged.
 * - ban: as reject, and the account is banned once the rule's points reach its maximum.
 * A rule may not be set above its ceiling: only rules whose Classic data is verified may ban at all, and ban is
 * never the default (it must be set explicitly). GMs are never refused or banned; their evidence is logged.
 */
public enum AutobanFactory {

    /**
     * ITEM_PICKUP x/y against the drop (MoopleDEV: client position distanceSq &gt; 2500). Off and at most log: the
     * meaning of the Classic x/y and the legitimate Classic pickup reach are not established, so the v83 limit is
     * only a reference for collecting evidence (log), never for refusing or banning.
     */
    SHORT_ITEM_VAC(1, -1, Mode.OFF, Mode.LOG),
    /**
     * Last accepted movement position against the drop (MoopleDEV: distanceSq &gt; 90000). Off and at most log for
     * the same reason; the movement position is also the client's own claim and lags behind while moving.
     */
    ITEM_VAC(1, -1, Mode.OFF, Mode.LOG),
    /** More attack targets than the skill level's Skill.wz mobCount (MoopleDEV MOB_COUNT). */
    MOB_COUNT(1, -1, Mode.REJECT, Mode.BAN),
    /** More hits on one target than the skill level's Skill.wz attackCount (Classic; MoopleDEV has no own rule). */
    ATTACK_COUNT(1, -1, Mode.REJECT, Mode.BAN),
    /**
     * An attack skill the character cannot pay (MoopleDEV MPCON(25, 30000)). Such an attack is always refused
     * (the cost is paid on the server); the rule only logs and counts it.
     */
    MPCON(25, 30_000, Mode.LOG, Mode.LOG),
    /**
     * A skill of the GM job book (Skill.wz 800.img: GM's Haste, Super Dragon Roar, Teleport) used by a character
     * without the GM flag (characters.gm; /gmoff does not count). No legitimate player has these skills, so it
     * bans at once by default, on SPECIAL_MOVE and on CLOSE_RANGE_ATTACK.
     */
    GM_SKILL(1, -1, Mode.BAN, Mode.BAN),
    /**
     * A hit above the Classic maximum of the attack (MoopleDEV HIGH_DAMAGE; AbstractDealDamageHandler.maxHitDamage):
     * the MeowDB damage formula at its highest roll, without monster defense. Log by default, at most reject, which
     * lowers such a hit to that maximum: equipment upgrades and some job modifiers are not modelled yet.
     */
    HIGH_DAMAGE(1, -1, Mode.LOG, Mode.REJECT);

    /** Skill book of the Classic GM job (Skill.wz 800.img). */
    public static final int GM_SKILL_BOOK = 800;

    /** Whether the skill is a GM skill that this character may not have (GM_SKILL). */
    public static boolean isForbiddenGmSkill(MapleCharacter chr, long skillId) {
        return skillId / 10000 == GM_SKILL_BOOK && !chr.isGameMasterCharacter();
    }

    /** off &lt; log &lt; reject &lt; ban. */
    public enum Mode {
        OFF, LOG, REJECT, BAN
    }

    /** Client ban reason code (LOGIN_STATUS 2) of every autoban; the one confirmed for client 18.11. */
    public static final int BAN_REASON_CODE = 1;

    /**
     * Text the player reads at login after a ban by this rule (accounts.banmessage), never the evidence.
     * server.properties autoban.&lt;rule&gt;.message overrides it. Plain text until a client display test.
     */
    public String publicMessage() {
        String configured = constants.ServerConstants.getProperties().getProperty(key() + ".message");
        if (configured != null && !configured.trim().isEmpty()) return configured.trim();
        switch (this) {
            case SHORT_ITEM_VAC:
            case ITEM_VAC:
                return "Your account has been banned. Reason: unauthorized item pickup.";
            case GM_SKILL:
                return "Your account has been banned. Reason: use of GM skills.";
            default:
                return "Your account has been banned. Reason: manipulated attacks.";
        }
    }

    /** Version of the rule set; recorded with every evidence so that old log lines stay interpretable. */
    public static final int RULE_VERSION = 1;

    private final int points;
    private final long expireMillis;
    private final Mode standard, ceiling;
    private static volatile Map<AutobanFactory, Mode> modes;

    AutobanFactory(int points, long expireMillis, Mode standard, Mode ceiling) {
        this.points = points;
        this.expireMillis = expireMillis;
        this.standard = standard;
        this.ceiling = ceiling;
    }

    /** Points at which a rule in ban mode bans. */
    public int getMaximum() {
        return points;
    }

    /** MoopleDEV getExpire: after this long without a new point the points are halved; -1 never. */
    public long getExpire() {
        return expireMillis;
    }

    /** The mode without configuration. */
    public Mode getDefaultMode() {
        return standard;
    }

    /** The highest mode this rule may be configured to. */
    public Mode getCeiling() {
        return ceiling;
    }

    /** The configured mode (server.properties autoban.&lt;rule&gt;, else the default). */
    public Mode mode() {
        Map<AutobanFactory, Mode> configured = modes;
        if (configured == null) {
            try {
                configure(constants.ServerConstants.getProperties());
            } catch (IOException invalid) {
                throw new IllegalStateException(invalid.getMessage(), invalid);
            }
            configured = modes;
        }
        return configured.get(this);
    }

    public boolean isEnabled() {
        return mode() != Mode.OFF;
    }

    /** Whether the handler refuses the action of this character: reject or ban mode, never for a GM. */
    public boolean rejects(MapleCharacter chr) {
        return mode().compareTo(Mode.REJECT) >= 0 && !chr.isGM();
    }

    /** MoopleDEV addPoint: one point for the evidence; bans at getMaximum() in ban mode. */
    public void addPoint(AutobanManager ban, AutobanManager.Evidence evidence) throws Exception {
        ban.addPoint(this, evidence);
    }

    /** MoopleDEV autoban: bans at once in ban mode, else only records the evidence. */
    public void autoban(MapleCharacter chr, AutobanManager.Evidence evidence) throws Exception {
        chr.getAutobanManager().autoban(this, evidence);
    }

    /** Property key of a rule, e.g. autoban.item_vac. */
    public String key() {
        return "autoban." + name().toLowerCase(Locale.ROOT);
    }

    /** Reads the modes; an unknown value or a mode above the ceiling is a configuration error. */
    public static Map<AutobanFactory, Mode> parse(Properties settings) throws IOException {
        Map<AutobanFactory, Mode> result = new EnumMap<>(AutobanFactory.class);
        for (AutobanFactory rule : values()) {
            String value = settings.getProperty(rule.key());
            Mode mode = rule.standard;
            if (value != null) {
                try {
                    mode = Mode.valueOf(value.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException invalid) {
                    throw new IOException(rule.key() + " must be off, log, reject or ban");
                }
            }
            if (mode.compareTo(rule.ceiling) > 0) {
                throw new IOException(rule.key() + " may be at most " + rule.ceiling.name().toLowerCase(Locale.ROOT));
            }
            result.put(rule, mode);
        }
        return result;
    }

    /** Sets the modes (server start, tests). */
    public static void configure(Properties settings) throws IOException {
        modes = parse(settings);
    }
}
