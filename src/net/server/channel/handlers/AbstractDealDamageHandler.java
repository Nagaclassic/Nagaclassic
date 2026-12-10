// Credits: NagasakiGG
package net.server.channel.handlers;

import constants.ClassicJobs;
import constants.ItemConstants;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import client.MapleCharacter;
import client.autoban.AutobanFactory;
import client.autoban.AutobanManager;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import server.life.MapleMonster;
import server.maps.MapleMap;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * MoopleDEV AbstractDealDamageHandler: parses an attack (parseDamage), checks it as a whole (checkAttack)
 * and applies it to the map's monsters (applyAttack), giving the killer the monster's EXP
 * (MapleMonster.giveExpToCharacter).
 *
 * Order (handleAttack, shared by the close range, ranged and magic handlers): parse, attackSkill (the catalog effect of the learned level), checkAttack, pay the skill
 * (MapleStatEffect.payCost), applyAttack. A refused attack changes nothing: no cost, no monster HP,
 * no EXP, no drops. A skill or level the character may not use is refused without autoban evidence. The 15/15 limits of parseDamage
 * are the native attack storage, not what a skill may hit. Checked from Skill.wz:
 * - MOB_COUNT: targets against the level's mobCount.
 * - ATTACK_COUNT: hits on one target against the level's attackCount.
 * - GM_SKILL: a GM book skill (800) of a character without the GM flag.
 * - HIGH_DAMAGE: each hit against the Classic maximum of the attack (maxHitDamage, ClassicFormulas).
 * Not checked (no verified Classic basis): range (the character position is the client's claim), skills or levels
 * without these Skill.wz values, and hits of skills without damage, mad or the Heal formula.
 */
public abstract class AbstractDealDamageHandler extends AbstractMaplePacketHandler {
    private static final java.util.logging.Logger LOG = java.util.logging.Logger.getLogger(AbstractDealDamageHandler.class.getName());
    // Native attack storage: 15 records of size 0x1D8, each with 15 damage entries.
    private static final int MAX_ATTACK_TARGETS = 15;
    private static final int MAX_HITS = 15;

    public static final class Attack {
        public final long skillId, skillLevel;
        /** Ranged attacks: USE slot and item ID of the projectile; 0 when the client needs none (Soul Arrow, ...). */
        public final int bulletSlot;
        public final long bulletItemId;
        public final boolean ranged;
        public final List<TargetHit> targets;

        private Attack(long skillId, long skillLevel, boolean ranged, int bulletSlot, long bulletItemId, List<TargetHit> targets) {
            this.ranged = ranged;
            this.skillId = skillId;
            this.skillLevel = skillLevel;
            this.bulletSlot = bulletSlot;
            this.bulletItemId = bulletItemId;
            this.targets = Collections.unmodifiableList(targets);
        }
    }

    public static final class TargetHit {
        public final long objectId, auxiliaryId;
        public final long[] damage;
        public final boolean[] critical;

        private TargetHit(long objectId, long auxiliaryId, long[] damage, boolean[] critical) {
            this.objectId = objectId;
            this.auxiliaryId = auxiliaryId;
            this.damage = damage;
            this.critical = critical;
        }
    }

    /**
     * Reads one attack. CLOSE_RANGE_ATTACK, RANGED_ATTACK and MAGIC_ATTACK share one layout: the client's skill
     * processes UseMeleeAttack (29B2CE0), UseShootAttack (29B41F0) and UseMagicAttack (29B37D0) fill the same
     * record and call the same writers FC92B0 (header), FC9230 (targets) and 8C6D40 (context); see
     * analysis/skill-process. Special optional target records are unsupported.
     */
    public static Attack parseDamage(SeekableLittleEndianAccessor slea, boolean ranged) throws IOException {
        // 0FB90D0: fixed fields, str16 at header offset 82, then 17 fixed bytes.
        slea.skip(2);
        // Skill ID, then the skill level as one byte (0 for a basic attack). Captured on 2026-11-25: Super Dragon
        // Roar 8001001 at level 1 sends e9157a00 01. Skill attacks share the writer and therefore the layout below.
        long skillId = Integer.toUnsignedLong(slea.readInt());
        long skillLevel = slea.readByte() & 0xff;
        // Record +60 (u16) and +68 (u32) are the projectile's USE slot and item ID (SetCtxBulletInfo 29AF2D0).
        slea.skip(52);
        int bulletSlot = Short.toUnsignedInt(slea.readShort());
        long bulletItemId = Integer.toUnsignedLong(slea.readInt());
        slea.skip(17);
        int textLength = Short.toUnsignedInt(slea.readShort());
        slea.skip(textLength);
        slea.skip(17);
        long count = Integer.toUnsignedLong(slea.readInt());
        if (count > MAX_ATTACK_TARGETS || count > slea.available() / 68) {
            throw new IOException("Invalid native attack target count");
        }
        slea.skip(8);
        List<TargetHit> targets = new ArrayList<>();
        Set<Long> objects = new HashSet<>();
        for (int target = 0; target < count; target++) {
            long objectId = Integer.toUnsignedLong(slea.readInt());
            long auxiliaryId = Integer.toUnsignedLong(slea.readInt());
            int hits = slea.readByte() & 0xff;
            if (hits < 1 || hits > MAX_HITS || hits > slea.available() / 10) {
                throw new IOException("Invalid native attack hit count");
            }
            if (!objects.add(objectId)) {
                throw new IOException("Duplicate attack target");
            }
            long[] damage = new long[hits];
            boolean[] critical = new boolean[hits];
            for (int hit = 0; hit < hits; hit++) {
                readBoolean(slea);
                critical[hit] = readBoolean(slea);
                damage[hit] = slea.readLong();
                if (damage[hit] < 0) {
                    throw new IOException("Damage exceeds supported signed 64-bit range");
                }
            }
            // 0FB8CA0: position/action metadata followed by an integer-pair map.
            slea.skip(55);
            int pairs = Short.toUnsignedInt(slea.readShort());
            slea.skip(pairs * 8);
            if (readBoolean(slea) || (slea.readByte() & 0xff) != 0) {
                throw new IOException("Optional attack target records are unsupported");
            }
            targets.add(new TargetHit(objectId, auxiliaryId, damage, critical));
        }
        skipContext(slea);
        return new Attack(skillId, skillLevel, ranged, ranged ? bulletSlot : 0, ranged ? bulletItemId : 0, targets);
    }

    /**
     * 8C6D40: u32 tick, a flag, and with it u32 plus a list of (u32 type, flag, data) entries that u32 -1 ends.
     * The captures of 2026-11-25 carry an empty list. The server uses none of it, so the entries are only
     * required to be terminated.
     */
    private static void skipContext(SeekableLittleEndianAccessor slea) throws IOException {
        slea.skip(4);
        if (readBoolean(slea)) {
            if (slea.available() < 8) {
                throw new IOException("Truncated skill context");
            }
            slea.skip((int) slea.available() - 4);
            if (slea.readInt() != -1) {
                throw new IOException("Unterminated skill context");
            }
        }
        requireAvailable(slea, 0);
    }

    /** The skill of an attack and its effect at the level the character may use (MoopleDEV getSkillLevel). */
    public static final class AttackSkill {
        public final boolean basic;
        /** null for the basic attack or a skill the catalog does not have. */
        public final client.Skill skill;
        /** null for the basic attack, or when the character may not use the requested level. */
        public final server.MapleStatEffect effect;

        AttackSkill(boolean basic, client.Skill skill, server.MapleStatEffect effect) {
            this.basic = basic;
            this.skill = skill;
            this.effect = effect;
        }

        /** Whether the attack may go on: the basic attack, or a usable level with fully resolved WZ values. */
        public boolean usable() {
            return basic || (effect != null && effect.isResolved());
        }
    }

    /**
     * Resolves the attack's skill from the catalog: the effect of the learned level (a GM: the requested level
     * of Skill.wz), never only the level in the packet. Unknown skills and levels above the learned one give an
     * AttackSkill that is not usable; such an attack is refused without cost and without autoban evidence.
     */
    public static AttackSkill attackSkill(MapleCharacter chr, Attack attack) throws Exception {
        if (attack.skillId == 0) return new AttackSkill(true, null, null);
        client.Skill skill = attack.skillId > Integer.MAX_VALUE ? null : client.SkillFactory.getSkill((int) attack.skillId);
        if (skill == null) return new AttackSkill(false, null, null);
        int level = chr.getUsableSkillLevel(skill, (int) attack.skillLevel);
        return new AttackSkill(false, skill, level == 0 ? null : skill.getEffect(level));
    }

    /**
     * The evidence against an attack of the character with the skill level's effect (null for the basic
     * attack): MOB_COUNT and ATTACK_COUNT, read from the same catalog effect that is paid and applied, and only
     * when the level has the Skill.wz key (a missing key is no limit and no evidence). Changes nothing; the
     * handler refuses the attack when one of them rejects, and reports them with report(...) outside its locks.
     */
    public static List<AutobanManager.Evidence> checkAttack(MapleCharacter chr, Attack attack, server.MapleStatEffect effect) {
        List<AutobanManager.Evidence> found = new ArrayList<>();
        String ids = "skill=" + attack.skillId + " level=" + attack.skillLevel;
        if (AutobanFactory.isForbiddenGmSkill(chr, attack.skillId) && AutobanFactory.GM_SKILL.isEnabled()) {
            found.add(AutobanManager.Evidence.of(AutobanFactory.GM_SKILL, chr, ids, "gm=false targets=" + attack.targets.size(),
                    "book=" + constants.ClassicJobs.GAME_MASTER + " requires gm", AutobanFactory.GM_SKILL.rejects(chr)));
        }
        if (effect == null) return found;
        if (effect.has("mobCount") && attack.targets.size() > effect.getMobCount() && AutobanFactory.MOB_COUNT.isEnabled()) {
            found.add(AutobanManager.Evidence.of(AutobanFactory.MOB_COUNT, chr, ids, "targets=" + attack.targets.size(),
                    "mobCount=" + effect.mobCount, AutobanFactory.MOB_COUNT.rejects(chr)));
        }
        if (effect.has("attackCount") && AutobanFactory.ATTACK_COUNT.isEnabled()) {
            // A projectile hits once per bullet and attackCount, and Shadow Partner doubles the bullets; the client's
            // exact sum is not proven, so the limit is that upper bound.
            int limit = effect.getAttackCount() * (attack.ranged ? 2 * Math.max(1, effect.getBulletCount()) : Math.max(1, effect.getBulletCount()));
            for (TargetHit target : attack.targets) {
                if (target.damage.length > limit) {
                    found.add(AutobanManager.Evidence.of(AutobanFactory.ATTACK_COUNT, chr, ids + " target=" + target.objectId,
                            "hits=" + target.damage.length, "attackCount=" + limit, AutobanFactory.ATTACK_COUNT.rejects(chr)));
                    break;
                }
            }
        }
        return found;
    }

    /** Body part of the worn weapon. */
    private static final int WEAPON = 11;

    /**
     * The projectile a ranged attack must consume, as the client chooses it (GetProperBulletPosition 292DD0):
     * - The quantity is the level's bulletConsume, else its bulletCount, at least 1; Shadow Partner doubles it
     *   (840AA0, stat field 26C).
     * - No projectile under Soul Arrow, for a skill with Skill.wz noBulletConsume and for one paid in mesos.
     * null when none is needed; a projectile with itemId 0 when one is needed and the request has no fitting one.
     */
    static server.MapleStatEffect.Projectile projectile(MapleCharacter chr, Attack attack, AttackSkill skill) {
        server.MapleStatEffect effect = skill.effect;
        Integer weapon = chr.getRecord().equipment.get(WEAPON);
        int weaponType = weapon == null ? 0 : ItemConstants.category(weapon);
        if (weaponType != 145 && weaponType != 146 && weaponType != 147) return null;
        if (chr.getBuffedValue(client.TemporaryStat.SOUL_ARROW) != null || (effect != null && effect.getMoneyCon() > 0)
                || (skill.skill != null && "1".equals(skill.skill.getProperties().get("noBulletConsume")))) {
            return null;
        }
        int quantity = effect == null ? 1 : effect.getBulletConsume() > 0 ? effect.getBulletConsume() : Math.max(1, effect.getBulletCount());
        if (chr.getBuffedValue(client.TemporaryStat.SHADOW_PARTNER) != null) quantity *= 2;
        long item = attack.bulletItemId;
        boolean fits = attack.bulletSlot > 0 && (weaponType == 145 ? item / 1000 == 2060 : weaponType == 146 ? item / 1000 == 2061 : ItemConstants.isThrowingStar((int) item));
        return new server.MapleStatEffect.Projectile(attack.bulletSlot, fits ? (int) item : 0, quantity);
    }

    /**
     * The common attack sequence of the three attack requests: parse, resolve the skill, check the whole attack,
     * pay (HP/MP, items, mesos, projectile in one transaction), then hit the monsters.
     */
    protected static void handleAttack(SeekableLittleEndianAccessor slea, client.MapleClient c, boolean ranged) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            List<AutobanManager.Evidence> found;
            boolean applied = false;
            synchronized (s) {
                if (s.fieldLife().map() == null) {
                    return false;
                }
                MapleCharacter chr = s.getPlayer();
                Attack attack = parseDamage(slea, ranged);
                AttackSkill skill = attackSkill(chr, attack);
                server.MapleStatEffect effect = skill.effect;
                found = checkAttack(chr, attack, effect);
                server.MapleStatEffect.Projectile projectile = attack.ranged
                        ? projectile(chr, attack, skill) : null;
                String refusal = rejected(found) ? "autoban check"
                        : !skill.usable() ? "skill or level not usable"
                        : projectile != null && projectile.itemId == 0 ? "no fitting projectile in USE slot " + attack.bulletSlot
                        : effect != null && chr.skillIsCooling(effect.getSourceId()) && !chr.getRecord().runtime.noCooldown ? "cooling down" : null;
                if (refusal == null) {
                    server.MapleStatEffect.Cost cost = server.MapleStatEffect.payCost(chr, effect, projectile, false);
                    if (cost == server.MapleStatEffect.Cost.CANNOT_PAY && effect != null && AutobanFactory.MPCON.isEnabled()) {
                        client.StatStore.Snapshot state = client.StatStore.read(chr.getId());
                        if (state.mp < effect.getMpCon() || state.hp <= effect.getHpCon()) {
                            found.add(AutobanManager.Evidence.of(AutobanFactory.MPCON, chr,
                                    "skill=" + attack.skillId + " level=" + effect.getLevel(), "hp=" + state.hp + " mp=" + state.mp,
                                    "hpCon=" + effect.getHpCon() + " mpCon=" + effect.getMpCon(), true));
                        }
                    }
                    if (cost != server.MapleStatEffect.Cost.PAID) {
                        refusal = "cost: " + cost;
                    } else {
                        chr.recordExpActivity();
                        if (effect != null) chr.addCooldown(effect.getSourceId(), effect.getCooldown());
                        if (effect != null && effect.getSourceId() == server.MapleStatEffect.HEAL) chr.setHealPaid(attack.targets.size());
                        // MoopleDEV: an attack ends Dark Sight ("cannot attack while hidden").
                        if (chr.getBuffedValue(client.TemporaryStat.DARK_SIGHT) != null) chr.cancelEffects(client.TemporaryStat.DARK_SIGHT);
                        applied = applyAttack(s, attack, skill, found);
                    }
                }
                if (refusal != null) {
                    LOG.info("Attack refused: skill=" + attack.skillId + " level=" + attack.skillLevel + " (" + refusal + ")");
                }
            }
            report(s.getPlayer(), found);
            return applied;
        });
    }

    /** Whether one of the evidences refused the attack. */
    public static boolean rejected(List<AutobanManager.Evidence> found) {
        for (AutobanManager.Evidence evidence : found) {
            if (evidence.action.equals("rejected")) return true;
        }
        return false;
    }

    /**
     * Hands the evidence to the character's AutobanManager (MoopleDEV: MOB_COUNT autobans at once, MPCON adds a
     * point). Never under a session or map lock: a ban writes the account and ends the connection.
     */
    public static void report(MapleCharacter chr, List<AutobanManager.Evidence> found) throws Exception {
        for (AutobanManager.Evidence evidence : found) {
            if (evidence.rule == AutobanFactory.MPCON) {
                AutobanFactory.MPCON.addPoint(chr.getAutobanManager(), evidence);
            } else {
                evidence.rule.autoban(chr, evidence);
            }
        }
    }

    /** Passives that act on a critical hit (String.wz): they slow the monster, or recover HP and MP. */
    private static final int[] CRITICAL_SLOW = { 3100001, 3200001 };
    private static final int CRITICAL_RECOVERY = 4100002, DRAIN = 4101002;

    private static void applyStatus(MapleMap map, MapleCharacter chr, long objectId, server.MapleStatEffect effect, String element) {
        if (effect.getMonsterStati().isEmpty() || !effect.makeChanceResult()) return;
        map.applyMonsterStatus(chr.getId(), objectId, element, new client.status.MonsterStatusEffect(effect.getMonsterStati(),
                effect.getSourceId(), chr.getId(), System.currentTimeMillis() + effect.getMonsterStatusDuration()));
    }

    /** Bleeds the target with one- or two-handed axes (String.wz 1100001). */
    private static final int AXE_MASTERY = 1100001;

    /** Classic DoT (Magic DoT or Axe Mastery bleed) using MeowDB's stat, element and level-gap formulas. */
    private static void applyDot(MapleMap map, MapleCharacter chr, server.MapleStatEffect dot, TargetHit target, MapleMap.DamageResult result,
            String element) throws IOException {
        if (dot == null || !dot.isDot() || !dot.makeChanceResult()) return;
        long tick;
        if (dot.isPhysicalBleed()) {
            tick = dot.axeBleedDamage(chr.getTotalStr(), chr.getTotalDex(), chr.getAttackPower(), chr.getTotalWatk(), chr.getLevel(), result.mobLevel);
        } else {
            double elementMult = constants.ClassicFormulas.elementMultiplier(element, result.elemAttr);
            tick = dot.magicDotDamage(chr.getTotalMagic(), chr.getTotalInt(), elementMult, chr.getLevel(), result.mobLevel);
        }
        if (tick > 0) map.applyMonsterDot(chr.getId(), target.objectId, element, dot.getSourceId(), tick, dot.getDotInterval(), dot.getDotTicks());
    }

    /** The learned level of a passive, or null. */
    private static server.MapleStatEffect passive(MapleCharacter chr, int skillId) throws Exception {
        client.Skill skill = constants.ClassicJobs.matchesSkillLineage(chr.getJob(), ClassicJobs.skillBook(skillId)) ? client.SkillFactory.getSkill(skillId) : null;
        return skill == null ? null : skill.getEffect(chr.getSkillLevel(skillId));
    }

    /**
     * What an attack does besides damage: the skill's monster status on every target that lives on, the passives on a
     * critical hit, and Drain (prop percent chance to absorb x percent of the damage, at most 25 percent of the maximum HP
     * and the monster's maximum HP; String.wz 4101002).
     */
    private static void applySideEffects(MapleMap map, MapleCharacter chr, AttackSkill skill, TargetHit target, MapleMap.DamageResult result) throws Exception {
        server.MapleStatEffect effect = skill.effect;
        boolean alive = !result.killed;
        if (effect != null && alive) applyStatus(map, chr, target.objectId, effect, skill.skill.getProperties().get("elemAttr"));
        if (alive) applyDot(map, chr, effect, target, result, skill.skill == null ? null : skill.skill.getProperties().get("elemAttr"));
        Integer weapon = chr.getRecord().equipment.get(WEAPON);
        if (alive && weapon != null && (ItemConstants.category(weapon) == 131 || ItemConstants.category(weapon) == 141) && (effect == null || !effect.has("mad"))) {
            applyDot(map, chr, passive(chr, AXE_MASTERY), target, result, null);
        }
        boolean critical = false;
        for (boolean hit : target.critical) critical |= hit;
        if (critical) {
            for (int id : CRITICAL_SLOW) {
                server.MapleStatEffect slow = alive ? passive(chr, id) : null;
                if (slow != null) applyStatus(map, chr, target.objectId, slow, null);
            }
            server.MapleStatEffect recovery = chr.skillIsCooling(CRITICAL_RECOVERY) ? null : passive(chr, CRITICAL_RECOVERY);
            if (recovery != null && recovery.makeChanceResult()) {
                client.StatStore.Snapshot state = chr.getRecord().runtime;
                chr.addCooldown(CRITICAL_RECOVERY, recovery.getCooldown());
                chr.heal((long) state.currentMaxHp * recovery.getX() / 100, (long) state.currentMaxMp * recovery.getY() / 100);
            }
        }
        if (effect != null && effect.getSourceId() == DRAIN && result.appliedDamage > 0 && effect.makeChanceResult()) {
            chr.heal(Math.min(Math.min(result.appliedDamage * effect.getX() / 100, result.maxHp), chr.getRecord().runtime.currentMaxHp / 4), 0);
        }
    }

    /** Passives whose crdX raises the critical damage (String.wz): Critical Shot, Critical Throw. */
    private static final int[] CRITICAL_DAMAGE = { 3000000, 4100001 };
    private static final int LUCKY_SEVEN = 4001003;

    /**
     * The highest damage one hit of this attack may deal on a monster of mobLevel and mobElemAttr, after
     * ClassicFormulas (MeowDB Dealing Damage) at its highest roll and without defense; 0 when there is no bound
     * (no weapon, or a skill without damage, mad or the Heal formula).
     * - Physical: MAX with the weapon's highest action multiplier (Lucky Seven 3.0), StatDiv 100, APDiv 50.
     *   TotalWATK is the equipment's, the projectile's and the buffs' attack; the buffs also count as Attack Power.
     * - Magic (Skill.wz mad): MAX of MagicTotal and TotalINT. Heal: its undead damage with r = 1.2 and two targets.
     * - Critical hit: 1 + 20 % + the crdX of the learned crit passives.
     * - Job modifiers the server does not track: Combo and Panic/Coma (Crusader), charges (White Knight),
     *   Element Amplification (Fire/Poison and Ice/Lightning Mage) at their highest values.
     */
    public static long maxHitDamage(MapleCharacter chr, Attack attack, AttackSkill skill, int mobLevel, String mobElemAttr,
            boolean critical) throws Exception {
        server.MapleStatEffect effect = skill.effect;
        String element = skill.skill == null ? null : skill.skill.getProperties().get("elemAttr");
        double raw;
        if (effect != null && effect.getSourceId() == server.MapleStatEffect.HEAL) {
            double pool = constants.ClassicFormulas.healPool(chr.getTotalInt(), chr.getTotalLuk(), chr.getTotalMagic(), effect.getX(), 2, 1.2);
            raw = constants.ClassicFormulas.healUndeadDamage(pool, 2);
            element = null;
        } else if (effect != null && effect.has("mad")) {
            raw = constants.ClassicFormulas.magicRawMax(effect.getValue("mad"), chr.getTotalMagic(), chr.getTotalInt());
        } else {
            Integer weapon = chr.getRecord().equipment.get(WEAPON);
            int percent = effect == null ? 100 : effect.getDamage();
            if (weapon == null || percent <= 0) return 0;
            int category = ItemConstants.category(weapon);
            double multiplier = constants.ClassicFormulas.maxWeaponMultiplier(category);
            if (attack.skillId == LUCKY_SEVEN) multiplier = Math.max(multiplier, 3.0);
            if (attack.skillId == DRAIN) multiplier = Math.max(multiplier, 2.5);
            int[] stats = constants.ClassicFormulas.weaponStats(category, chr.getTotalStr(), chr.getTotalDex(), chr.getTotalLuk());
            int buff = chr.getAttackPower();
            int watk = chr.getTotalWatk() + buff
                    + (attack.bulletItemId > 0 ? server.MapleItemInformationProvider.getInstance().getWatkForProjectile((int) attack.bulletItemId) : 0);
            raw = constants.ClassicFormulas.physicalRawMax(percent, watk, stats[0], stats[1], multiplier, buff, 100, 50);
        }
        if (raw <= 0) return 0;
        double critDamage = constants.ClassicFormulas.BASE_CRIT_DAMAGE;
        for (int id : CRITICAL_DAMAGE) {
            server.MapleStatEffect passive = critical ? passive(chr, id) : null;
            if (passive != null) critDamage += passive.getValue("crdX") == null ? 0 : passive.getValue("crdX") / 100.0;
        }
        double element1 = element == null || element.trim().isEmpty() ? 1.0 : constants.ClassicFormulas.elementMultiplier(element, mobElemAttr);
        double bound = constants.ClassicFormulas.hitUpperBound(raw * jobModifierBound(chr.getJob()), element1, chr.getLevel(), mobLevel,
                critical, critDamage);
        return constants.ClassicFormulas.clampDamage(bound) + 1;
    }

    /** Highest multiplier of the job's modifiers that the server does not track. */
    private static double jobModifierBound(int job) {
        switch (job) {
            case 111: return constants.ClassicFormulas.comboAttackMultiplier(30) * constants.ClassicFormulas.panicComaMultiplier(5);
            case 121: return constants.ClassicFormulas.chargeMultiplier(30) * 1.25;
            case 211: case 221: return constants.ClassicFormulas.elementAmpDamagePercent(30) / 100.0;
            default: return 1.0;
        }
    }

    /**
     * Applies each target's summed damage; the map rewards all eligible contributors before publishing a kill. A hit
     * above maxHitDamage is HIGH_DAMAGE evidence and, when the rule rejects, lowered to that maximum.
     */
    protected static boolean applyAttack(ClassicGameSession session, Attack attack, AttackSkill skill,
            List<AutobanManager.Evidence> found) throws Exception {
        MapleMap map = session.fieldLife().map();
        if (map == null) return false;
        MapleCharacter chr = session.getPlayer();
        long characterId = session.currentCharacter().id;
        boolean clampDamage = !chr.isGM();
        boolean checkDamage = AutobanFactory.HIGH_DAMAGE.isEnabled();
        boolean lower = AutobanFactory.HIGH_DAMAGE.rejects(chr);
        long[] amounts = new long[attack.targets.size()];
        for (int index = 0; index < attack.targets.size(); index++) {
            TargetHit target = attack.targets.get(index);
            server.life.MapleMonsterStats mob = checkDamage ? map.getMonsterStats(target.objectId) : null;
            long[] limits = { -1, -1 };
            for (int hit = 0; hit < target.damage.length; hit++) {
                long damage = target.damage[hit];
                long capped = clampDamage ? Math.min(damage, constants.ClassicFormulas.MAX_DAMAGE) : damage;
                int kind = target.critical[hit] ? 1 : 0;
                if (mob != null && damage > 0 && limits[kind] < 0) {
                    limits[kind] = maxHitDamage(chr, attack, skill, mob.getLevel(), mob.elemAttr, target.critical[hit]);
                }
                long limit = mob == null || damage <= 0 ? 0 : limits[kind];
                if (limit > 0 && damage > limit) {
                    if (found.stream().noneMatch(e -> e.rule == AutobanFactory.HIGH_DAMAGE)) {
                        found.add(AutobanManager.Evidence.of(AutobanFactory.HIGH_DAMAGE, chr,
                                "skill=" + attack.skillId + " level=" + attack.skillLevel + " target=" + target.objectId + " mob=" + mob.getId(),
                                "damage=" + damage + " critical=" + target.critical[hit], "max=" + limit + " mobLevel=" + mob.getLevel(), lower));
                    }
                    if (lower) capped = Math.min(capped, limit);
                }
                amounts[index] = Math.addExact(amounts[index], capped);
            }
        }
        for (int index = 0; index < attack.targets.size(); index++) {
            TargetHit target = attack.targets.get(index);
            MapleMap.DamageResult result = map.damageMonster(characterId, target.objectId, amounts[index]);
            applySideEffects(map, session.getPlayer(), skill, target, result);
        }
        return true;
    }
}
