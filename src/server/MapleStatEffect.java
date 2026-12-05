// Credits: NagasakiGG
package server;

import client.TemporaryStat;
import java.awt.Point;
import java.io.IOException;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import provider.MapleData;
import provider.MapleDataTool;
import provider.wz.MapleDataType;

/**
 * MoopleDEV MapleStatEffect: the resolved values of one skill level (Skill.getEffect(level)) or of a USE
 * item's spec. Every number comes from the Classic WZ data; the class holds no skill value tables.
 * <p>
 * Skill levels (loadSkillEffect, called only by SkillFactory while it builds the catalog):
 * - Values of skill/&lt;id&gt;/common apply to every level; a key of level/&lt;n&gt; overrides the same key of
 *   common. In the active export only 4211005 x/y exist in both places (common 300/450, levels 304..).
 *   The client's own precedence is not proven (its loader reads the names through the string pool);
 *   docs/skills-coverage.md lists this as open.
 * - A skill without a level node but with common/maxLevel has levels 1..maxLevel with the common values.
 * - Numeric strings ("6") are numbers. A missing key stays missing: getValue returns null, has() false.
 *   Explicit 0 is a value.
 * - Non-numeric scalars of a known numeric key (a formula of a later export) are not evaluated: the key
 *   is reported in the catalog diagnostics and the level is marked unresolved (casts are refused).
 * Units (as MoopleDEV): time and cooltime in seconds (durationMs/getCooldown convert), dotTime and
 * dotInterval in seconds, damage and prop in percent, range in pixels, lt/rb relative to the caster.
 * <p>
 * Temporary stats: the WZ keys that name a stat (pad, speed, indiePad, ...). Boosters (skillType 2) use x
 * as Booster, as MoopleDEV. Invincible (2301002) uses x as Invincible, as MoopleDEV. Bless (2301003) sends
 * its skill level as the Bless value: the client reads the level data itself (9C5FA0 takes the Bless field
 * +2B4, bit 115, checks the reason 2301003 and looks up that level of the skill, 9992B0).
 */
public final class MapleStatEffect {

    /** WZ key -> temporary stat. */
    private static final Map<String, TemporaryStat> KEYS = new HashMap<>();

    static {
        KEYS.put("pad", TemporaryStat.PAD);
        KEYS.put("mad", TemporaryStat.MAD);
        KEYS.put("pdd", TemporaryStat.PDD);
        KEYS.put("mdd", TemporaryStat.MDD);
        KEYS.put("acc", TemporaryStat.ACC);
        KEYS.put("eva", TemporaryStat.EVA);
        KEYS.put("speed", TemporaryStat.SPEED);
        KEYS.put("jump", TemporaryStat.JUMP);
        KEYS.put("indiePad", TemporaryStat.INDIE_PAD);
        KEYS.put("indieMad", TemporaryStat.INDIE_MAD);
        KEYS.put("indiePdd", TemporaryStat.INDIE_PDD);
        KEYS.put("indieMdd", TemporaryStat.INDIE_MDD);
        KEYS.put("indieAcc", TemporaryStat.INDIE_ACC);
        KEYS.put("indieEva", TemporaryStat.INDIE_EVA);
        KEYS.put("indiePddR", TemporaryStat.INDIE_PDD_R);
        KEYS.put("indieMhpR", TemporaryStat.INDIE_MHP_R);
        KEYS.put("indieMmpR", TemporaryStat.INDIE_MMP_R);
        KEYS.put("indieJump", TemporaryStat.INDIE_JUMP);
        KEYS.put("indieSpeed", TemporaryStat.INDIE_SPEED);
    }

    /**
     * Numeric level keys of the Classic Skill.wz. A scalar key outside this set and outside IGNORED is reported
     * by the catalog as unknown, so a new mechanic in a later export is visible instead of silently dropped.
     */
    static final java.util.Set<String> NUMERIC_KEYS = new java.util.HashSet<>(java.util.Arrays.asList(
            "mpCon", "hpCon", "time", "time2", "subTime", "cooltime", "x", "y", "z", "prop", "damage", "fixdamage",
            "mobCount", "attackCount", "bulletCount", "bulletConsume", "range", "mastery", "itemCon", "itemConNo",
            "moneyCon", "dot", "dotTime", "dotInterval", "mhpR", "mmpR", "accX", "evaX", "crtX", "crdX", "pddX",
            "resI", "resF", "resL", "resS", "ballDelay", "ballDelay1", "ballDelay2", "ballDelay3", "ballDelay4",
            "ballDelay5", "ballDelay6", "ballDelay7", "maxLevel", "updatableTime"));
    /** Graphics and client-only level nodes (hs: description reference, action/ball/hit: animation). */
    static final java.util.Set<String> IGNORED = new java.util.HashSet<>(java.util.Arrays.asList("hs", "action", "ball", "hit"));

    static {
        NUMERIC_KEYS.addAll(KEYS.keySet());
    }

    private static final int INVINCIBLE = 2301002, BLESS = 2301003;
    private static final int THUNDER_BOLT = 2201004, ARROW_BOMB_EXPLOSION = 3101005, DISORDER = 4001000;
    /** Skill.wz processtype of a state that lasts until it is cast again ("Press the key again to deactivate"). */
    private static final int TOGGLE = 113;

    /**
     * Skills whose stat no WZ key names. Only the assignment is here; the value is always a WZ value of the level.
     * - Magic Guard and Dark Sight: the client's NotAlreadyAppliedCheck (200E570) tests stat 97 for 2001000 and stat 99
     *   for 4001001. Dark Sight only has to be positive, so it carries the skill level; its speed loss (WZ speed, absent at
     *   level 20) is a field of its own in the packet.
     * - Soul Arrow (bow, crossbow) and Recovery: the skill names and descriptions in String.wz and the client's stat
     *   names SoulArrow and Regen; the skills have no other effect key.
     */
    private enum NamedStat {
        MAGIC_GUARD(2001000, TemporaryStat.MAGIC_GUARD, "x"), DARK_SIGHT(4001001, TemporaryStat.DARK_SIGHT, null),
        SOUL_ARROW_BOW(3101003, TemporaryStat.SOUL_ARROW, "prop"), SOUL_ARROW_CROSSBOW(3201003, TemporaryStat.SOUL_ARROW, "prop"),
        RECOVERY(1001, TemporaryStat.REGEN, "x");

        final int skill;
        final TemporaryStat stat;
        final String key;

        NamedStat(int skill, TemporaryStat stat, String key) {
            this.skill = skill;
            this.stat = stat;
            this.key = key;
        }
    }

    /** Skill ID, or -item ID (the reason the client shows the icon for). */
    public final int reason;
    /** Skill level, 0 for an item. */
    public final int level;
    public final int durationMs, mpCon, hpCon;
    /** Skill.wz mobCount/attackCount (MoopleDEV getMobCount/getAttackCount); 0 when absent (use has()). */
    public final int mobCount, attackCount;
    public final Map<TemporaryStat, Integer> stats;
    /** Area relative to the caster (lt/rb), or null. */
    public final Point lt, rb;
    /** Resolved numeric values of this level (common, then level); missing keys are absent. */
    private final Map<String, Integer> values;
    /** Numeric keys whose value could not be resolved (see class comment). */
    private final java.util.Set<String> unresolved;
    private final boolean partyBuff, toggle;
    /** MoopleDEV getMonsterStati: what an attack with this level does to a monster besides damage. */
    private Map<client.status.MonsterStatus, Integer> monsterStati = Collections.emptyMap();

    private MapleStatEffect(int reason, int level, Map<String, Integer> values, java.util.Set<String> unresolved,
            Map<TemporaryStat, Integer> stats, Point lt, Point rb, boolean partyBuff, boolean toggle, int durationMs) {
        this.reason = reason;
        this.level = level;
        this.values = Collections.unmodifiableMap(values);
        this.unresolved = Collections.unmodifiableSet(unresolved);
        this.stats = Collections.unmodifiableMap(stats);
        this.lt = lt;
        this.rb = rb;
        this.partyBuff = partyBuff;
        this.toggle = toggle;
        this.durationMs = durationMs;
        this.mpCon = value("mpCon", 0);
        this.hpCon = value("hpCon", 0);
        this.mobCount = value("mobCount", 0);
        this.attackCount = value("attackCount", 0);
    }

    // ---- Values (MoopleDEV getters) ----

    /** The resolved value of a numeric key, or null when the key is missing. */
    public Integer getValue(String key) {
        return values.get(key);
    }

    public boolean has(String key) {
        return values.containsKey(key);
    }

    private int value(String key, int missing) {
        Integer v = values.get(key);
        return v == null ? missing : v;
    }

    public Map<String, Integer> getValues() {
        return values;
    }

    /** Whether every numeric key of this level resolved to a number. */
    public boolean isResolved() {
        return unresolved.isEmpty();
    }

    public java.util.Set<String> getUnresolved() {
        return unresolved;
    }

    public int getSourceId() {
        return reason;
    }

    public boolean isSkill() {
        return reason > 0;
    }

    public int getLevel() {
        return level;
    }

    public int getDuration() {
        return durationMs;
    }

    /** Cooldown in seconds (WZ cooltime); 0 when the level has none. */
    public int getCooldown() {
        return value("cooltime", 0);
    }

    public int getMpCon() {
        return mpCon;
    }

    public int getHpCon() {
        return hpCon;
    }

    public int getMobCount() {
        return mobCount;
    }

    public int getAttackCount() {
        return attackCount;
    }

    public int getBulletCount() {
        return value("bulletCount", 0);
    }

    public int getBulletConsume() {
        return value("bulletConsume", 0);
    }

    public int getDamage() {
        return value("damage", 0);
    }

    public int getFixDamage() {
        return value("fixdamage", 0);
    }

    public int getRange() {
        return value("range", 0);
    }

    public int getProp() {
        return value("prop", 0);
    }

    public int getX() {
        return value("x", 0);
    }

    public int getY() {
        return value("y", 0);
    }

    public int getZ() {
        return value("z", 0);
    }

    public int getItemCon() {
        return value("itemCon", 0);
    }

    public int getItemConNo() {
        return value("itemConNo", 0);
    }

    public int getMoneyCon() {
        return value("moneyCon", 0);
    }

    public int getMastery() {
        return value("mastery", 0);
    }

    public Map<TemporaryStat, Integer> getStatups() {
        return stats;
    }

    public boolean isBuff() {
        return !stats.isEmpty() && (durationMs > 0 || toggle);
    }

    public Map<client.status.MonsterStatus, Integer> getMonsterStati() {
        return monsterStati;
    }

    /**
     * Duration of the monster status. WZ gives seconds; Thunder Bolt (2201004) alone gives 2000, which the export's other
     * stuns (2 to 5) show to be milliseconds.
     */
    public int getMonsterStatusDuration() {
        int time = value("time", 0);
        return time >= 1000 ? time : time * 1000;
    }

    /** MoopleDEV makeChanceResult: prop percent, always when the level has none. */
    public boolean makeChanceResult() {
        return !has("prop") || java.util.concurrent.ThreadLocalRandom.current().nextInt(100) < getProp();
    }

    /**
     * A level of an attack or of a passive that hits monsters:
     * - speed with time slows by that value (Slow, Threaten and Cold Beam in String.wz). processtype 6, 17 and 113 are the
     *   caster's own buffs.
     * - Thunder Bolt and the explosion of Arrow Bomb stun (String.wz); their levels hold only prop and time.
     * - Disorder carries its own client status; the attack and defence loss named in String.wz has no proven status.
     */
    private static Map<client.status.MonsterStatus, Integer> monsterStati(int skillId, int processType, Map<String, Integer> values) {
        Map<client.status.MonsterStatus, Integer> stati = new EnumMap<>(client.status.MonsterStatus.class);
        if (values.getOrDefault("time", 0) <= 0 || processType == 6 || processType == 17 || processType == TOGGLE) return stati;
        if (values.getOrDefault("speed", 0) > 0) stati.put(client.status.MonsterStatus.SPEED, -values.get("speed"));
        if (skillId == THUNDER_BOLT || skillId == ARROW_BOMB_EXPLOSION) stati.put(client.status.MonsterStatus.STUN, 1);
        if (skillId == DISORDER && values.getOrDefault("x", 0) > 0) stati.put(client.status.MonsterStatus.DISORDER, values.get("x"));
        return stati;
    }

    /** A state without a WZ time (processtype 113): it lasts until the client cancels it. Its duration is 0. */
    public boolean isToggle() {
        return toggle;
    }

    /** Party buff: processtype 17 with an lt/rb area (MoopleDEV isPartyBuff). */
    public boolean isPartyBuff() {
        return partyBuff;
    }

    /** Classic GM job 800: GM's Haste (MoopleDEV 9001000). */
    public static final int GM_HASTE = 8001000;

    /**
     * MoopleDEV isGmBuff: a GM party buff reaches every player inside the area, not only party members.
     */
    public boolean isGmBuff() {
        return reason == GM_HASTE;
    }

    // ---- Applying (MoopleDEV applyTo) ----

    /** Outcome of payCost; only PAID changed anything. */
    public enum Cost { PAID, NOT_LEARNED, CANNOT_PAY }

    /** The projectile of a ranged attack: USE slot, item ID (0: none fits) and quantity. */
    public static final class Projectile {
        public final int slot, itemId, quantity;

        public Projectile(int slot, int itemId, int quantity) {
            this.slot = slot;
            this.itemId = itemId;
            this.quantity = quantity;
        }
    }

    /** payCost of a cast without a projectile. */
    public Cost payCost(client.MapleCharacter chr, boolean exclusive) throws Exception {
        return payCost(chr, this, null, exclusive);
    }

    /**
     * Pays a cast or attack in one transaction: hpCon/mpCon, itemCon x itemConNo, moneyCon and the projectile. Nothing is written when one of them is missing (MoopleDEV
     * applyTo: the cost part). Checked again inside it: the character still has the level (a GM: any
     * level of Skill.wz). The new HP/MP goes to the client; exclusive releases its request latch (SPECIAL_MOVE).
     *
     * @param effect null for the basic attack
     * @param projectile null when the attack consumes none
     */
    public static Cost payCost(client.MapleCharacter chr, MapleStatEffect effect, Projectile projectile, boolean exclusive) throws Exception {
        final MapleStatEffect skillEffect = effect != null && effect.isSkill() ? effect : null;
        if (skillEffect == null && projectile == null) return Cost.PAID;
        long characterId = chr.getId();
        client.GameRuntimeStore.Snapshot[] stateHolder = new client.GameRuntimeStore.Snapshot[1];
        java.util.List<client.inventory.ItemStore.Change> items = new java.util.ArrayList<>();
        long[] mesoHolder = { -1 };
        Cost status = tools.DatabaseConnection.inTransaction(connection -> {
            if (skillEffect != null) {
                client.Skill skill = client.SkillFactory.getSkill(skillEffect.reason);
                if (!chr.isGM() && (skill == null || client.GameRuntimeStore.skillValue(connection, characterId, skill.getLearnedSkillId()) < skillEffect.level)) {
                    connection.rollback();
                    return Cost.NOT_LEARNED;
                }
                client.GameRuntimeStore.Snapshot state = client.GameRuntimeStore.spend(connection, characterId, skillEffect.hpCon, skillEffect.mpCon);
                boolean paid = state != null;
                if (paid && skillEffect.getItemCon() > 0) {
                    java.util.List<client.inventory.ItemStore.Change> used = client.inventory.ItemStore.remove(connection, characterId,
                            skillEffect.getItemCon(), Math.max(1, skillEffect.getItemConNo()));
                    paid = used != null;
                    if (paid) items.addAll(used);
                }
                if (paid && skillEffect.getMoneyCon() > 0) {
                    mesoHolder[0] = client.GameRuntimeStore.gainMeso(connection, characterId, -skillEffect.getMoneyCon());
                    paid = mesoHolder[0] >= 0;
                }
                if (!paid) {
                    connection.rollback();
                    return Cost.CANNOT_PAY;
                }
                stateHolder[0] = state;
            }
            if (projectile != null) {
                client.inventory.ItemStore.Change used = client.inventory.ItemStore.removeFromSlot(connection, characterId,
                        client.inventory.MapleInventoryType.USE, projectile.slot, projectile.itemId, projectile.quantity);
                if (used == null) {
                    connection.rollback();
                    return Cost.CANNOT_PAY;
                }
                items.add(used);
            }
            return Cost.PAID;
        });
        if (status != Cost.PAID) {
            return status;
        }
        if (!items.isEmpty()) {
            chr.invalidateInventory();
            chr.announce(tools.packets.InventoryPackets.changes(items, false), "local_skill_items");
        }
        if (mesoHolder[0] >= 0) chr.announce(tools.packets.StatPackets.meso(mesoHolder[0], false), "local_skill_meso");
        if (stateHolder[0] != null) {
            chr.reloadRecord();
            chr.announce(tools.packets.StatPackets.recovery(stateHolder[0], exclusive), exclusive ? "local_skill_cost" : "local_attack_skill_cost");
        }
        return Cost.PAID;
    }

    /** Classic Heal; the client itself names this ID (28E0B02, 28E288D). */
    public static final int HEAL = 2301001;

    /**
     * Classic Heal recovery per target (MeowDB Dealing Damage):
     * {@code r = uniform(0.1, 1.2)}, {@code Pool = ((INT * r + LUK) / 1000 + 2.5) * MagicTotal * (rate / 100) * (1 + 0.5 * (t - 1))},
     * {@code perTarget = floor(Pool) / t} with {@code t = max(2, targets)}.
     */
    static int makeHealHP(int totalInt, int totalLuk, int magicTotal, int recoveryRatePercent, int targets, double random01) {
        double r = 0.1 + 1.1 * Math.max(0.0, Math.min(1.0, random01));
        double pool = constants.ClassicFormulas.healPool(totalInt, totalLuk, magicTotal, recoveryRatePercent, targets, r);
        return constants.ClassicFormulas.healPerAlly(pool, targets);
    }

    /**
     * Classic Heal: 6 shared slots, party members in lt/rb (including the caster) fill slots before undead monsters.
     * Bless adds its percentage bonus per recipient.
     */
    public void applyHeal(client.MapleCharacter caster) throws Exception {
        java.util.List<client.MapleCharacter> party = partyTargetsInArea(caster, false);
        java.util.List<client.MapleCharacter> living = new java.util.ArrayList<>();
        for (client.MapleCharacter member : party) {
            if (member.getHp() > 0 && living.size() < 5) living.add(member);
        }
        int partyHit = (caster.getHp() > 0 ? 1 : 0) + living.size();
        int undead = caster.takeHealUndeadTargets();
        int effectiveUndead = Math.min(undead, Math.max(0, 6 - partyHit));
        int targets = Math.max(2, partyHit + effectiveUndead);
        int amount = makeHealHP(caster.getTotalInt(), caster.getTotalLuk(), caster.getTotalMagic(), getX(), targets, Math.random());
        caster.heal(amount + (long) amount * caster.getHealBonus() / 100, 0);
        schedulePartyAction(caster.getMap(), living, member -> member.heal(amount + (long) amount * member.getHealBonus() / 100, 0));
    }

    private interface PartyAction {
        void apply(client.MapleCharacter member) throws Exception;
    }

    private java.util.List<client.MapleCharacter> partyTargetsInArea(client.MapleCharacter caster, boolean everyone) {
        net.server.channel.ClassicGameSession session = caster.getClient() == null ? null : caster.getClient().getGameSession();
        server.maps.MapleMap map = caster.getMap();
        if (session == null || map == null) return java.util.Collections.emptyList();
        Point position = caster.getPosition();
        boolean left = caster.getStance() % 2 != 0;
        java.util.List<client.MapleCharacter> candidates = new java.util.ArrayList<>();
        if (everyone) {
            for (client.MapleCharacter other : map.getCharacters()) {
                if (other != caster) candidates.add(other);
            }
        } else {
            for (net.server.channel.ClassicGameSession member : net.server.world.MapleParty.membersOnMap(session)) {
                candidates.add(member.getPlayer());
            }
        }
        java.util.List<client.MapleCharacter> inside = new java.util.ArrayList<>();
        for (client.MapleCharacter member : candidates) {
            if (inPartyArea(position, left, member.getPosition())) inside.add(member);
        }
        return inside;
    }

    /**
     * Runs the action for the other party members (everyone: all characters) on the caster's map inside lt/rb, on the
     * timer thread and never under two character locks. Each one is checked again when it runs (still in the field on
     * the caster's map), so a member who left meanwhile is skipped.
     */
    private void forParty(client.MapleCharacter caster, boolean everyone, PartyAction action) {
        server.maps.MapleMap map = caster.getMap();
        if (map == null) return;
        schedulePartyAction(map, partyTargetsInArea(caster, everyone), action);
    }

    private void schedulePartyAction(server.maps.MapleMap map, java.util.List<client.MapleCharacter> members, PartyAction action) {
        for (client.MapleCharacter member : members) {
            TimerManager.getInstance().execute(() -> {
                net.server.channel.ClassicGameSession target = member.getClient() == null ? null : member.getClient().getGameSession();
                if (target == null || !target.inField() || member.getMap() != map) return;
                try {
                    action.apply(member);
                } catch (Exception failure) {
                    java.util.logging.Logger.getLogger(MapleStatEffect.class.getName()).log(java.util.logging.Level.WARNING,
                            "Party effect " + reason + " failed for character " + member.getId(), failure);
                }
            });
        }
    }

    /** Damage over time of a level: dot, dotTime and dotInterval (seconds) are present. */
    public boolean isDot() {
        return value("dot", 0) > 0 && value("dotTime", 0) > 0 && value("dotInterval", 0) > 0;
    }

    /** Physical bleed sources in this Classic skill catalog (Coma uses 1111002). */
    public boolean isPhysicalBleed() {
        return getSourceId() == 1100001 || getSourceId() == 1111002;
    }

    public int getDotTicks() {
        return Math.max(1, value("dotTime", 0) / value("dotInterval", 1));
    }

    public int getDotInterval() {
        return value("dotInterval", 1) * 1000;
    }

    /**
     * Magic DoT tick damage (MeowDB Dealing Damage):
     * {@code (dot / 100) * MagicTotal * (TotalINT / 125 + 1) * ElementMult * LevelScale / ticks}.
     */
    public long magicDotDamage(int magicTotal, int totalInt, double elementMultiplier, int playerLevel, int mobLevel) {
        return constants.ClassicFormulas.magicDotPerTick(value("dot", 0), magicTotal, totalInt, elementMultiplier, playerLevel, mobLevel, getDotTicks());
    }

    /**
     * Axe Mastery / Coma bleed tick damage (MeowDB Dealing Damage):
     * {@code (dot / 100) * (1 + (2 * STR + DEX) / 100 + AttackPower / 50) * TotalWATK * LevelScale / ticks}.
     */
    public long axeBleedDamage(int totalStr, int totalDex, int attackPower, int totalWatk, int playerLevel, int mobLevel) {
        return constants.ClassicFormulas.axeBleedPerTick(value("dot", 0), totalStr, totalDex, attackPower, totalWatk, playerLevel, mobLevel, getDotTicks());
    }

    /** What a hit of this level is measured in: mad, else damage, else the plain attack. */
    public int getAttackPower() {
        return value("mad", value("damage", 100));
    }

    /**
     * MoopleDEV applyTo for a buff the caller has validated and paid: the caster gets it, and for a party buff
     * (processtype 17) every party member on the map inside lt/rb (GM's Haste: every player there). The members
     * are buffed on the timer thread, never under two character locks; each one is checked again when the buff
     * is applied (still on the caster's map, still in the field), so a member who left meanwhile is not buffed.
     */
    public void applyBuff(client.MapleCharacter caster) throws IOException {
        if (!isBuff()) return;
        caster.registerEffect(this);
        if (partyBuff) forParty(caster, isGmBuff(), member -> member.registerEffect(this));
    }

    // ---- Loading ----

    /**
     * One skill level from its Skill.wz nodes (MoopleDEV loadSkillEffect). common and data may each be null;
     * diagnostics receives "key: reason" lines for unknown or unresolved keys.
     */
    public static MapleStatEffect loadSkillEffect(int skillId, int level, MapleData skill, MapleData common, MapleData data,
            java.util.List<String> diagnostics) {
        Map<String, Integer> values = new TreeMap<>();
        java.util.Set<String> unresolved = new java.util.TreeSet<>();
        Point[] area = new Point[2];
        for (MapleData source : new MapleData[] { common, data }) {
            if (source == null) continue;
            for (MapleData entry : source.getChildren()) {
                String key = entry.getName();
                if (key.equals("lt") || key.equals("rb")) {
                    if (entry.getType() == MapleDataType.VECTOR) area[key.equals("lt") ? 0 : 1] = (Point) entry.getData();
                    continue;
                }
                if (key.equals("lt2") || key.equals("rb2") || IGNORED.contains(key)) continue;
                if (!NUMERIC_KEYS.contains(key)) {
                    diagnostics.add(key + ": unknown key");
                    continue;
                }
                Integer number = number(entry);
                if (number == null) {
                    unresolved.add(key);
                    values.remove(key);
                    diagnostics.add(key + (entry.getType() == MapleDataType.UOL ? ": reference not resolvable (" : ": not a number (")
                            + MapleDataTool.valueText(entry) + ")");
                } else {
                    unresolved.remove(key);
                    values.put(key, number);
                }
            }
        }
        int processType = intValue(skill, "processtype", 0);
        boolean booster = intValue(skill, "skillType", 0) == 2;
        Map<TemporaryStat, Integer> stats = new EnumMap<>(TemporaryStat.class);
        for (NamedStat named : NamedStat.values()) {
            Integer value = named.skill != skillId ? null : named.key == null ? Integer.valueOf(level) : values.get(named.key);
            if (value != null && value != 0) stats.put(named.stat, value);
        }
        if (processType == 6 || processType == 17 || booster) {
            values.forEach((key, v) -> {
                TemporaryStat stat = KEYS.get(key);
                if (stat != null && v != 0) stats.put(stat, v);
            });
            Integer x = values.get("x");
            if (booster && x != null && x != 0) stats.put(TemporaryStat.BOOSTER, x);
            if (skillId == INVINCIBLE && x != null && x != 0) stats.put(TemporaryStat.INVINCIBLE, x);
            if (skillId == BLESS) stats.put(TemporaryStat.BLESS, level);
        }
        boolean party = processType == 17 && area[0] != null && area[1] != null;
        Integer time = values.get("time");
        MapleStatEffect effect = new MapleStatEffect(skillId, level, values, unresolved, stats, area[0], area[1], party, processType == TOGGLE && time == null,
                time == null ? 0 : (int) Math.min(Integer.MAX_VALUE, time * 1000L));
        effect.monsterStati = Collections.unmodifiableMap(monsterStati(skillId, processType, values));
        return effect;
    }

    /** The buff of a USE item's spec, or null when it has no timed stat. */
    public static MapleStatEffect item(int itemId) throws IOException {
        MapleData item = MapleItemInformationProvider.getInstance().getItemData(itemId);
        MapleData spec = item == null ? null : MapleDataTool.child(item, "spec");
        if (spec == null) return null;
        Map<TemporaryStat, Integer> stats = new EnumMap<>(TemporaryStat.class);
        for (MapleData entry : spec.getChildren()) {
            TemporaryStat stat = KEYS.get(entry.getName());
            if (stat == null) continue;
            Integer value = number(entry);
            if (value != null && value != 0) stats.put(stat, value);
        }
        Integer time = number(MapleDataTool.child(spec, "time"));
        if (stats.isEmpty() || time == null || time <= 0) return null;
        // Item.wz spec time is in milliseconds (MoopleDEV getItemEffect).
        return new MapleStatEffect(-itemId, 0, new TreeMap<>(), new java.util.TreeSet<>(), stats, null, null, false, false, time);
    }

    /** A scalar node as a number: int types, or a string holding a decimal integer; null otherwise. */
    static Integer number(MapleData node) {
        node = MapleDataTool.resolveUol(node);
        if (node == null) return null;
        Object value = node.getData();
        if (value instanceof Integer || value instanceof Short || value instanceof Long) {
            long v = ((Number) value).longValue();
            return v < Integer.MIN_VALUE || v > Integer.MAX_VALUE ? null : (int) v;
        }
        if (value instanceof String) {
            String text = ((String) value).trim();
            if (text.matches("-?[0-9]{1,10}")) {
                long v = Long.parseLong(text);
                return v < Integer.MIN_VALUE || v > Integer.MAX_VALUE ? null : (int) v;
            }
        }
        return null;
    }

    static int intValue(MapleData parent, String key, int missing) {
        Integer v = number(MapleDataTool.child(parent, key));
        return v == null ? missing : v;
    }

    /**
     * MoopleDEV calculateBoundingBox: the area around the caster. lt/rb as given when the caster faces left
     * (odd stance), mirrored otherwise.
     */
    public boolean inPartyArea(Point caster, boolean facingLeft, Point other) {
        if (lt == null || rb == null) return false;
        int x1, x2;
        if (facingLeft) {
            x1 = caster.x + lt.x;
            x2 = caster.x + rb.x;
        } else {
            x1 = caster.x - rb.x;
            x2 = caster.x - lt.x;
        }
        int y1 = caster.y + lt.y, y2 = caster.y + rb.y;
        return other.x >= Math.min(x1, x2) && other.x <= Math.max(x1, x2) && other.y >= Math.min(y1, y2) && other.y <= Math.max(y1, y2);
    }

    /** Whether a USE item's spec names a stat the server can apply. */
    public static boolean isBuffKey(String key) {
        return KEYS.containsKey(key);
    }
}
