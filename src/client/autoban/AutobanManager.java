// Credits: NagasakiGG
package client.autoban;

import client.MapleCharacter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * MoopleDEV AutobanManager: the points of one character, per rule. Every evidence is written as one line to the
 * autoban log (server.properties autoban.log, default logs/autoban.log) together with the decision; a ban stores
 * the evidence as accounts.banreason.
 *
 * Points:
 * - Each evidence of a rule adds one point, whatever the mode (log mode bans nothing, it only counts).
 * - A rule with an expiry halves its points once per full expiry window that passed since its last point (MoopleDEV
 *   halves once), measured with a monotonic clock. A rule without expiry keeps its points until the character
 *   logs out (the manager lives with the MapleCharacter of one connection).
 * - A rule in ban mode bans when its points reach getMaximum(); autoban(...) bans at once. A GM is never banned.
 *
 * Never call it under a map or session lock: a ban writes the account and closes the connection.
 */
public final class AutobanManager {

    private static final Logger LOG = Logger.getLogger(AutobanManager.class.getName());
    private static final Object RECORD_LOCK = new Object();

    /**
     * One observation (Beleg), immutable: rule and rule version, account and character, map and channel, server
     * time, the relevant object/skill IDs, the observed values, the limits applied, and what the handler did with
     * the action (rejected or allowed).
     */
    public static final class Evidence {

        public final AutobanFactory rule;
        public final int ruleVersion;
        public final long accountId, characterId, mapId;
        public final int channel;
        public final String characterName, ids, observed, limits, action;
        public final long serverTime;

        public Evidence(AutobanFactory rule, long accountId, long characterId, String characterName, long mapId, int channel,
                long serverTime, String ids, String observed, String limits, String action) {
            this.rule = rule;
            this.ruleVersion = AutobanFactory.RULE_VERSION;
            this.accountId = accountId;
            this.characterId = characterId;
            this.characterName = characterName;
            this.mapId = mapId;
            this.channel = channel;
            this.serverTime = serverTime;
            this.ids = ids;
            this.observed = observed;
            this.limits = limits;
            this.action = action;
        }

        /** Evidence about the character now; action is "rejected" or "allowed". */
        public static Evidence of(AutobanFactory rule, MapleCharacter chr, String ids, String observed, String limits, boolean rejected) {
            return new Evidence(rule, chr.getAccountID(), chr.getId(), chr.getName(), chr.getMapId(), chr.getClient().getChannel(),
                    System.currentTimeMillis(), ids, observed, limits, rejected ? "rejected" : "allowed");
        }

        @Override
        public String toString() {
            return "rule=" + rule.name() + " version=" + ruleVersion + " account=" + accountId + " character=" + characterId
                    + " name=" + characterName + " map=" + mapId + " channel=" + channel + " time=" + Instant.ofEpochMilli(serverTime)
                    + " ids=[" + ids + "] observed=[" + observed + "] limits=[" + limits + "] action=" + action;
        }
    }

    private final MapleCharacter chr;
    private final LongSupplier nanos;
    private final Map<AutobanFactory, Integer> points = new EnumMap<>(AutobanFactory.class);
    private final Map<AutobanFactory, Long> lastTime = new EnumMap<>(AutobanFactory.class);
    private volatile boolean banned;

    public AutobanManager(MapleCharacter chr) {
        this(chr, System::nanoTime);
    }

    /** With the given monotonic clock in nanoseconds (tests). */
    public AutobanManager(MapleCharacter chr, LongSupplier nanos) {
        this.chr = chr;
        this.nanos = nanos;
    }

    /** MoopleDEV addPoint. Returns the decision that was logged. */
    public String addPoint(AutobanFactory rule, Evidence evidence) throws Exception {
        AutobanFactory.Mode mode = rule.mode();
        if (mode == AutobanFactory.Mode.OFF) return "off";
        int count = count(rule);
        return conclude(rule, mode, evidence, count + "/" + rule.getMaximum(), count >= rule.getMaximum());
    }

    /** MoopleDEV autoban: in ban mode the account is banned at once. Returns the decision that was logged. */
    public String autoban(AutobanFactory rule, Evidence evidence) throws Exception {
        AutobanFactory.Mode mode = rule.mode();
        if (mode == AutobanFactory.Mode.OFF) return "off";
        count(rule);
        return conclude(rule, mode, evidence, "direct", true);
    }

    /** The current points of a rule, after expiry (tests, GM tools). */
    public synchronized int getPoints(AutobanFactory rule) {
        decay(rule, nanos.getAsLong());
        return points.getOrDefault(rule, 0);
    }

    private synchronized int count(AutobanFactory rule) {
        long now = nanos.getAsLong();
        decay(rule, now);
        int count = points.getOrDefault(rule, 0) + 1;
        points.put(rule, count);
        if (rule.getExpire() > 0) lastTime.put(rule, now);
        return count;
    }

    private void decay(AutobanFactory rule, long now) {
        Long last = lastTime.get(rule);
        if (last == null || rule.getExpire() <= 0) return;
        long windows = (now - last) / (rule.getExpire() * 1_000_000L);
        if (windows <= 0) return;
        points.put(rule, windows >= 31 ? 0 : points.getOrDefault(rule, 0) >> windows);
        lastTime.put(rule, last + windows * rule.getExpire() * 1_000_000L);
    }

    private String conclude(AutobanFactory rule, AutobanFactory.Mode mode, Evidence evidence, String points, boolean reached) throws Exception {
        String head = evidence + " mode=" + mode.name().toLowerCase(java.util.Locale.ROOT) + " points=" + points;
        if (chr.isGM()) {
            record(head + " decision=gm_exempt");
            return "gm_exempt";
        }
        if (mode != AutobanFactory.Mode.BAN || !reached) {
            String decision = mode == AutobanFactory.Mode.BAN ? "counted" : "logged";
            record(head + " decision=" + decision);
            return decision;
        }
        if (banned) {
            record(head + " decision=already_banned");
            chr.getClient().disconnect();
            return "already_banned";
        }
        try {
            chr.autoban("Autobanned for (" + rule.name() + ": " + evidence + ")", rule.publicMessage(), AutobanFactory.BAN_REASON_CODE);
        } catch (Exception failure) {
            LOG.log(Level.SEVERE, "Autoban of account " + evidence.accountId + " could not be stored", failure);
            record(head + " decision=ban_failed error=" + failure);
            // The violation stays a ban case: the connection ends even though the ban could not be stored.
            chr.getClient().disconnect();
            throw failure;
        }
        banned = true;
        record(head + " decision=banned");
        return "banned";
    }

    /** Logs a rejected client packet tampering attempt directly to the autoban log without banning. */
    public static void logSecurityViolation(MapleCharacter chr, String rule, String ids, String observed, String limits) {
        if (chr == null) {
            record("rule=" + rule + " version=" + AutobanFactory.RULE_VERSION + " time=" + Instant.now()
                    + " ids=[" + ids + "] observed=[" + observed + "] limits=[" + limits
                    + "] action=rejected mode=reject points=direct decision=logged");
            return;
        }
        String head = "rule=" + rule + " version=" + AutobanFactory.RULE_VERSION
                + " account=" + chr.getAccountID()
                + " character=" + chr.getId()
                + " name=" + chr.getName()
                + " map=" + chr.getMapId()
                + " channel=" + (chr.getClient() == null ? -1 : chr.getClient().getChannel())
                + " time=" + Instant.now()
                + " ids=[" + ids + "] observed=[" + observed + "] limits=[" + limits
                + "] action=rejected mode=reject points=direct decision=logged";
        record(head);
    }

    /** Appends one line to the autoban log; a write failure is logged as SEVERE, never ignored. */
    static void record(String line) {
        LOG.warning("Autoban " + line);
        Path file = Paths.get(System.getProperty("autoban.log",
                constants.ServerConstants.getProperties().getProperty("autoban.log", constants.ServerConstants.AUTOBAN_LOG)));
        synchronized (RECORD_LOCK) {
            try {
                if (file.toAbsolutePath().getParent() != null) Files.createDirectories(file.toAbsolutePath().getParent());
                Files.write(file, (line + System.lineSeparator()).getBytes(StandardCharsets.UTF_8),
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException failure) {
                LOG.log(Level.SEVERE, "Autoban log " + file + " could not be written: " + line, failure);
            }
        }
    }
}
