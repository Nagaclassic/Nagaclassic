// Credits: NagasakiGG
package constants;

import java.math.BigInteger;

/**
 * Verified MapleStory Classic World (MSCW) formulas matching NiaMeowDB
 * (https://meowdb.com/msclassic/formulas/ and https://meowdb.com/msclassic/guides?f=Mechanics).
 */
public final class ClassicFormulas {

    public static final long MAX_DAMAGE = 99_999L;
    public static final long MAX_INCOMING_DAMAGE = 50_000_000L;

    /** Shared Windows FILETIME and day-duration constants used in packet timestamps and Cash Shop expiry. */
    public static final long FILETIME_EPOCH_OFFSET = 116_444_736_000_000_000L;
    public static final long PERMANENT_FILETIME = 150_842_304_000_000_000L;
    public static final long MILLIS_PER_DAY = 86_400_000L;

    /** Converts Unix epoch milliseconds to Windows FILETIME ticks (100 ns since 1601-01-01 UTC). */
    public static long toFileTime(long epochMillis) {
        return FILETIME_EPOCH_OFFSET + epochMillis * 10_000L;
    }

    /** Respawn tick and wave-point cooldown in milliseconds (MeowDB Spawns). */
    public static final long RESPAWN_TICK_MS = 7560L;
    public static final long WAVE_COOLDOWN_MS = 5000L;

    /** Pickup box around the character in pixels (MeowDB Atk Spd & Movement). */
    public static final int PICKUP_LEFT = 25, PICKUP_RIGHT = 25, PICKUP_UP = 60, PICKUP_DOWN = 30;

    /** Base critical hit parameters before gear and passives (MeowDB Dealing Damage). */
    public static final double BASE_CRIT_RATE = 0.05;
    public static final double BASE_CRIT_DAMAGE = 0.20;

    /** Weapon action categories for physical multiplier lookup. */
    public enum Action {
        SWING, STAB, SHOOT, MIXED
    }

    private ClassicFormulas() {
    }

    // ---- Leveling, EXP loss on death, character growth ----

    /**
     * EXP lost on death without a Safety Charm (MeowDB Leveling & Tables):
     * {@code Loss = floor(EXP_to_next_level * (5 + 20 / baseLUK) / 100)},
     * clamped to {@code currentExp} so EXP stops at 0 and a death never loses a level.
     */
    public static long expLossOnDeath(int level, long currentExp, int baseLuk) {
        if (level < 1 || level >= ExpTable.MAX_LEVEL || currentExp <= 0) {
            return 0L;
        }
        long required = ExpTable.getExpNeededForLevel(level);
        int luk = Math.max(1, baseLuk);
        BigInteger loss = BigInteger.valueOf(required)
                .multiply(BigInteger.valueOf(5L * luk + 20L))
                .divide(BigInteger.valueOf(100L * luk));
        long clamped = loss.compareTo(BigInteger.valueOf(currentExp)) > 0 ? currentExp : loss.longValueExact();
        return Math.max(0L, clamped);
    }

    /** Total AP at a given level: 25 at level 1 + 5 per level gained (no job-advancement AP bonus). */
    public static int totalAp(int level) {
        return level <= 1 ? 25 : 25 + 5 * (level - 1);
    }

    /** Per-level flat HP gain at {@code targetLevel} (levels 2..10 always use Beginner's +16). */
    public static int perLevelHp(int job, int targetLevel) {
        if (targetLevel <= 10 || job == 0 || job == ClassicJobs.GAME_MASTER) {
            return 16;
        }
        switch (job / 100) {
            case 1: return 28;
            case 2: return 16;
            case 3:
            case 4: return 22;
            default: return 16;
        }
    }

    /** Per-level flat MP gain at {@code targetLevel} (levels 2..10 always use Beginner's +12). */
    public static int perLevelMp(int job, int targetLevel) {
        if (targetLevel <= 10 || job == 0 || job == ClassicJobs.GAME_MASTER) {
            return 12;
        }
        switch (job / 100) {
            case 1: return 12;
            case 2: return 22;
            case 3:
            case 4: return 17;
            default: return 12;
        }
    }

    /** Flat Max HP bonus granted per job advancement (1st, 2nd, 3rd). */
    public static int advancementHp(int job) {
        if (job == 0 || job == ClassicJobs.GAME_MASTER) {
            return 0;
        }
        switch (job / 100) {
            case 1: return 350;
            case 2: return 150;
            case 3:
            case 4: return 250;
            default: return 0;
        }
    }

    /** Flat Max MP bonus granted per job advancement (1st, 2nd, 3rd). */
    public static int advancementMp(int job) {
        if (job == 0 || job == ClassicJobs.GAME_MASTER) {
            return 0;
        }
        switch (job / 100) {
            case 1: return 150;
            case 2: return 350;
            case 3:
            case 4: return 250;
            default: return 0;
        }
    }

    /**
     * Exact base Max HP for {@code level} and {@code job} before MaxHP% passives and equipment:
     * {@code 50 + 16 * (min(Level, 10) - 1) + HPAdv * A + HPPerLevel * max(0, Level - 10)}.
     */
    public static int baseMaxHp(int level, int job) {
        int b = Math.min(level, 10) - 1;
        int c = Math.max(0, level - 10);
        int a = ClassicJobs.advancement(job);
        return 50 + 16 * b + advancementHp(job) * a + perLevelHp(job, 11) * c;
    }

    /**
     * Exact base Max MP for {@code level} and {@code job} before MaxMP% passives and equipment:
     * {@code 5 + 12 * (min(Level, 10) - 1) + MPAdv * A + MPPerLevel * max(0, Level - 10)}.
     */
    public static int baseMaxMp(int level, int job) {
        int b = Math.min(level, 10) - 1;
        int c = Math.max(0, level - 10);
        int a = ClassicJobs.advancement(job);
        return 5 + 12 * b + advancementMp(job) * a + perLevelMp(job, 11) * c;
    }

    // ---- Derived stats & Accuracy ----

    /** Base Accuracy from level and total stats (before equipment/skill direct ACC). */
    public static int derivedAccuracy(int job, int level, int totalDex, int totalInt, int totalLuk) {
        int branch = job == ClassicJobs.GAME_MASTER ? 0 : job / 100;
        if (branch == 2) {
            return (int) Math.floor((1.2 * totalInt + 2.0 * level + 0.6 * totalLuk) / 5.1 + 20.0);
        }
        double common = 1.2 * totalDex + 2.0 * level + 0.6 * totalLuk;
        switch (branch) {
            case 1: return (int) Math.floor(common / 2.5 + 10.0);
            case 3: return (int) Math.floor(common / 4.8 + 20.0);
            case 4: return (int) Math.floor(common / 4.0 + 15.0);
            default: return (int) Math.floor(common / 2.5 + 5.0);
        }
    }

    /** Base Avoidability from total DEX and total LUK (before equipment/skill direct EVA). */
    public static int derivedAvoidability(int totalDex, int totalLuk) {
        return totalLuk / 3 + totalDex / 6 + 5;
    }

    /** Derived Magic stat from total INT. */
    public static int derivedMagic(int totalInt) {
        return totalInt / 2;
    }

    /** Derived WDEF from total STR. */
    public static int derivedWdef(int totalStr) {
        return totalStr / 4;
    }

    /** Derived MDEF from total INT. */
    public static int derivedMdef(int totalInt) {
        return totalInt / 4;
    }

    /** MagicTotal = floor(TotalINT / 2) + EquipmentMATK + BuffMATK (MeowDB Dealing Damage). */
    public static int magicTotal(int totalInt, int equipMatk, int buffMatk) {
        return Math.max(0, derivedMagic(totalInt) + equipMatk + buffMatk);
    }

    // ---- Physical & Magic Damage ----

    /** Mastery factor M = (clamp(MasteryLevel, 0, 10) / 10 + 0.1) * 0.7 (0.07 .. 0.77). */
    public static double masteryFactor(int masteryLevel) {
        int clamped = Math.max(0, Math.min(10, masteryLevel));
        return (clamped / 10.0 + 0.1) * 0.7;
    }

    /** Weapon action multiplier for {@code itemId / 10000} and {@code action}. */
    public static double weaponMultiplier(int weaponCategory, Action action) {
        switch (weaponCategory) {
            case 130: case 137: case 138:
                return 1.8;
            case 140:
                return 2.5;
            case 131: case 132:
                return action == Action.SWING ? 2.4 : action == Action.STAB ? 1.2 : 1.8;
            case 141: case 142:
                return action == Action.SWING ? 3.0 : action == Action.STAB ? 2.0 : 2.5;
            case 143:
                return action == Action.SWING ? 1.5 : action == Action.STAB ? 3.5 : 2.5;
            case 144:
                return action == Action.SWING ? 3.5 : action == Action.STAB ? 1.5 : 2.5;
            case 133:
                return action == Action.SWING ? 1.0 : action == Action.STAB ? 2.0 : 1.5;
            case 145: case 146: case 147:
                return action == Action.SHOOT ? 2.5 : 1.0;
            default:
                return 1.0;
        }
    }

    /** Highest multiplier of a weapon over all of its actions; the attack request does not say which one was used. */
    public static double maxWeaponMultiplier(int weaponCategory) {
        double best = 0.0;
        for (Action action : Action.values()) {
            best = Math.max(best, weaponMultiplier(weaponCategory, action));
        }
        return best;
    }

    /**
     * Primary and secondary stat of a weapon family (MeowDB Dealing Damage): bow and crossbow DEX / STR,
     * dagger and claw LUK / STR + DEX, every other weapon (wand and staff hits included) STR / DEX.
     */
    public static int[] weaponStats(int weaponCategory, int totalStr, int totalDex, int totalLuk) {
        switch (weaponCategory) {
            case 145: case 146:
                return new int[] { totalDex, totalStr };
            case 133: case 147:
                return new int[] { totalLuk, totalStr + totalDex };
            default:
                return new int[] { totalStr, totalDex };
        }
    }

    /**
     * Highest damage of one hit before the final clamp, following the post-roll pipeline without defense
     * (which only lowers it): Raw * Element * LevelScale * (1 + CritDamage) for a critical hit.
     */
    public static double hitUpperBound(double rawMax, double elementMultiplier, int playerLevel, int mobLevel,
            boolean critical, double critDamage) {
        double value = rawMax * elementMultiplier * levelScale(playerLevel, mobLevel);
        return critical ? value * (1.0 + critDamage) : value;
    }

    public static double physicalRawMin(int skillDamagePercent, int masteryLevel, int totalWatk,
            int primary, int secondary, double weaponMult, int attackPower, int statDiv, int apDiv) {
        return physicalRaw(skillDamagePercent, totalWatk, 0.8, primary * masteryFactor(masteryLevel),
                secondary, weaponMult, attackPower, statDiv, apDiv);
    }

    public static double physicalRawMax(int skillDamagePercent, int totalWatk,
            int primary, int secondary, double weaponMult, int attackPower, int statDiv, int apDiv) {
        return physicalRaw(skillDamagePercent, totalWatk, 1.0, primary, secondary, weaponMult, attackPower, statDiv, apDiv);
    }

    public static double physicalRaw(int skillDamagePercent, int totalWatk, double baseRoll, double primaryRoll,
            int secondary, double weaponMult, int attackPower, int statDiv, int apDiv) {
        double s = skillDamagePercent / 100.0;
        return s * totalWatk * (baseRoll + (primaryRoll * weaponMult + secondary) / statDiv + (double) attackPower / apDiv);
    }

    public static double magicRawMin(int skillPowerPercent, int masteryLevel, int magicTotal, int totalInt) {
        return (skillPowerPercent / 100.0) * magicTotal * (1.0 + totalInt * masteryFactor(masteryLevel) / 125.0);
    }

    public static double magicRawMax(int skillPowerPercent, int magicTotal, int totalInt) {
        return (skillPowerPercent / 100.0) * magicTotal * (1.0 + totalInt / 125.0);
    }

    // ---- Skill modifiers ----

    /** Combo Attack ordinary multiplier: 1 + (5 + floor(ComboLevel / 2)) / 100. */
    public static double comboAttackMultiplier(int comboLevel) {
        return comboLevel <= 0 ? 1.0 : 1.0 + (5 + comboLevel / 2) / 100.0;
    }

    /** Panic / Coma multiplier: 1 + 5 * Orbs * (Orbs - 1) / 100. */
    public static double panicComaMultiplier(int orbs) {
        return orbs <= 1 ? 1.0 : 1.0 + 5.0 * orbs * (orbs - 1) / 100.0;
    }

    /** Fire/Ice/Lightning Charge damage multiplier. */
    public static double chargeMultiplier(int level) {
        if (level <= 0) return 1.0;
        int bonus = level <= 8 ? level + 1 : level == 9 ? 9 : 5 + level / 2;
        return 1.0 + bonus / 100.0;
    }

    /** Element Amplification damage percent: 104 + Lv (1..29), 135 (30). */
    public static int elementAmpDamagePercent(int level) {
        if (level <= 0) return 100;
        return level >= 30 ? 135 : 104 + level;
    }

    /** Element Amplification MP cost percent: 119 + Lv (1..29), 150 (30). */
    public static int elementAmpMpPercent(int level) {
        if (level <= 0) return 100;
        return level >= 30 ? 150 : 119 + level;
    }

    /** Shadow Partner total percent: 109 + Lv (1..29), 140 (30). */
    public static int shadowPartnerPercent(int level) {
        if (level <= 0) return 100;
        return level >= 30 ? 140 : 109 + level;
    }

    // ---- Post-roll pipeline (Defense, Elements, Level Gap, Crit, Clamp) ----

    /** EffectiveDEF = max(0, flatBonus + trunc((1 + percentBonus / 100) * baseDef)). */
    public static int effectiveDef(int baseDef, int flatBonus, int percentBonus) {
        return Math.max(0, flatBonus + (int) ((1.0 + percentBonus / 100.0) * baseDef));
    }

    /** Defended = Raw * 100 / (EffectiveDEF + 100). */
    public static double defendedDamage(double raw, int effectiveDef) {
        return raw * 100.0 / (Math.max(0, effectiveDef) + 100.0);
    }

    /**
     * Elemental multiplier against a monster's {@code elemAttr} string (MeowDB Dealing Damage):
     * single element: immune=0.0, resistant=0.75, neutral=1.0, weak=1.25;
     * two-element composition: 0.25 * (code1 + code2) where immune=0, resistant=1, neutral=2, weak=3.
     */
    public static double elementMultiplier(String skillElemAttr, String mobElemAttr) {
        if (skillElemAttr == null || skillElemAttr.isEmpty()) {
            return 1.0;
        }
        String trimmed = skillElemAttr.trim();
        if (trimmed.isEmpty()) {
            return 1.0;
        }
        if (trimmed.length() >= 2) {
            int c1 = elementCode(trimmed.charAt(0), mobElemAttr);
            int c2 = elementCode(trimmed.charAt(1), mobElemAttr);
            return 0.25 * (c1 + c2);
        }
        int code = elementCode(trimmed.charAt(0), mobElemAttr);
        switch (code) {
            case 0: return 0.0;
            case 1: return 0.75;
            case 3: return 1.25;
            default: return 1.0;
        }
    }

    private static int elementCode(char element, String mobElemAttr) {
        if (mobElemAttr == null || mobElemAttr.length() < 2) {
            return 2; // neutral
        }
        char upper = Character.toUpperCase(element);
        for (int i = 0; i + 1 < mobElemAttr.length(); i += 2) {
            if (Character.toUpperCase(mobElemAttr.charAt(i)) == upper) {
                switch (mobElemAttr.charAt(i + 1)) {
                    case '1': return 0; // immune
                    case '2': return 1; // resistant
                    case '3': return 3; // weak
                    default: return 2;
                }
            }
        }
        return 2;
    }

    /**
     * Higher-level target damage scaling (MeowDB Dealing Damage):
     * {@code Gap <= 0 -> 1}, {@code 1..9 -> 1 / (1 + Gap^2 * 0.005)}, {@code >= 10 -> 1 / (1 + Gap * 0.05)}.
     */
    public static double levelScale(int playerLevel, int mobLevel) {
        int gap = mobLevel - playerLevel;
        if (gap <= 0) {
            return 1.0;
        }
        if (gap <= 9) {
            return 1.0 / (1.0 + gap * gap * 0.005);
        }
        return 1.0 / (1.0 + gap * 0.05);
    }

    /** Final damage clamp: {@code trunc(clamp(value, 1, 99,999))}. */
    public static long clampDamage(double value) {
        if (value <= 1.0) {
            return 1L;
        }
        long truncated = (long) value;
        return Math.min(MAX_DAMAGE, truncated);
    }

    // ---- Heal, DoT, Bleed, Invincible Retaliation ----

    /**
     * Heal pool (MeowDB Dealing Damage):
     * {@code ((TotalINT * r + TotalLUK) / 1000 + 2.5) * MagicTotal * (RecoveryRate / 100) * (1 + 0.5 * (t - 1))}
     * where {@code r in [0.1, 1.2]} and {@code t = max(2, targets)}.
     */
    public static double healPool(int totalInt, int totalLuk, int magicTotal, int recoveryRatePercent, int targets, double r) {
        int t = Math.max(2, targets);
        double s = recoveryRatePercent / 100.0;
        return ((totalInt * r + totalLuk) / 1000.0 + 2.5) * magicTotal * s * (1.0 + 0.5 * (t - 1));
    }

    /** Ally HP restored by Heal per target (excluding Bless bonus, which is applied per receiver). */
    public static int healPerAlly(double pool, int targets) {
        int t = Math.max(2, targets);
        return (int) Math.max(1L, (long) (Math.floor(pool) / t));
    }

    /** Undead damage dealt by Heal per undead monster: {@code trunc(trunc(Pool) / t / 1.5)}. */
    public static long healUndeadDamage(double pool, int targets) {
        int t = Math.max(2, targets);
        return Math.max(1L, (long) (Math.floor(pool) / t / 1.5));
    }

    /**
     * Magic DoT total damage (MeowDB Dealing Damage):
     * {@code (ConfiguredDoT / 100) * MagicTotal * (TotalINT / 125 + 1) * ElementMult * LevelScale}.
     */
    public static double magicDotTotal(int dotPercent, int magicTotal, int totalInt, double elementMultiplier, int playerLevel, int mobLevel) {
        double core = (dotPercent / 100.0) * magicTotal * (totalInt / 125.0 + 1.0);
        return core * elementMultiplier * levelScale(playerLevel, mobLevel);
    }

    /** Per-tick magic DoT damage, clamped to {@code 1..99,999}. */
    public static long magicDotPerTick(int dotPercent, int magicTotal, int totalInt, double elementMultiplier, int playerLevel, int mobLevel, int ticks) {
        if (dotPercent <= 0 || magicTotal <= 0 || elementMultiplier <= 0.0 || ticks <= 0) {
            return 0L;
        }
        return clampDamage(magicDotTotal(dotPercent, magicTotal, totalInt, elementMultiplier, playerLevel, mobLevel) / ticks);
    }

    /**
     * Axe Mastery / Coma bleed total damage (MeowDB Dealing Damage):
     * {@code (dot / 100) * (1 + (2 * STR + DEX) / 100 + AttackPower / 50) * TotalWATK * LevelScale}.
     */
    public static double axeBleedTotal(int dotPercent, int totalStr, int totalDex, int attackPower, int totalWatk, int playerLevel, int mobLevel) {
        double core = (dotPercent / 100.0) * (1.0 + (2.0 * totalStr + totalDex) / 100.0 + attackPower / 50.0) * totalWatk;
        return core * levelScale(playerLevel, mobLevel);
    }

    /** Per-tick bleed damage, clamped to {@code 1..99,999}. */
    public static long axeBleedPerTick(int dotPercent, int totalStr, int totalDex, int attackPower, int totalWatk, int playerLevel, int mobLevel, int ticks) {
        if (dotPercent <= 0 || totalWatk <= 0 || ticks <= 0) {
            return 0L;
        }
        return clampDamage(axeBleedTotal(dotPercent, totalStr, totalDex, attackPower, totalWatk, playerLevel, mobLevel) / ticks);
    }

    /** Invincible retaliation damage (MeowDB Dealing Damage). */
    public static long invincibleRetaliation(int skillLevel, int magicTotal, int totalInt, int playerLevel, int mobLevel) {
        if (skillLevel <= 0 || magicTotal <= 0) {
            return 0L;
        }
        int dot = skillLevel >= 20 ? 30 : 9 + skillLevel;
        double raw = (dot / 100.0) * magicTotal * (totalInt / 125.0 + 1.0) * levelScale(playerLevel, mobLevel);
        return clampDamage(raw);
    }

    // ---- Hit chance, Guard, Damage Taken, Meso drop ----

    /** Outgoing attack hit probability against a monster (MeowDB Stats & Accuracy). */
    public static double outgoingHitChance(int totalAcc, int playerLevel, int mobLevel, int mobEva) {
        if (totalAcc <= 0) {
            return 0.0;
        }
        int l = Math.max(0, mobLevel - playerLevel);
        double a = totalAcc * 100.0 / (10.0 * l + 255.0);
        double d = a - mobEva;
        if (d >= 25.0 + l * (0.5 * playerLevel + 15.0)) {
            return 1.0;
        }
        double f = 0.15 + 0.20 / (1.0 + Math.exp(d / 12.0));
        double q = mobEva / a;
        if (q <= 1.0 - f) return 1.0;
        if (q >= 1.0 + f) return 0.0;
        return (1.0 + f - q) / (2.0 * f);
    }

    /** Shield Guard chance: 0 when ShieldWDEF <= 0, else max(0.05, ShieldWDEF / (ShieldWDEF + 500)). */
    public static double shieldGuardChance(int shieldWdef) {
        return shieldWdef <= 0 ? 0.0 : Math.max(0.05, shieldWdef / (shieldWdef + 500.0));
    }

    /** Claw Guard chance: 3% (Lv 1-6), 4% (Lv 7-13), 5% (Lv 14-20). */
    public static double clawGuardChance(int skillLevel) {
        if (skillLevel <= 0) return 0.0;
        if (skillLevel <= 6) return 0.03;
        if (skillLevel <= 13) return 0.04;
        return 0.05;
    }

    /**
     * Monster incoming damage taken (MeowDB Damage Taken):
     * {@code Raw = trunc(MobAttack * AttackRatio / 100) * (1.2 + 0.2 * U)},
     * {@code Taken = Raw * (1 - DEF / (DEF + 300 + 2 * Raw)) - (DEF / 25 + PlayerLevel / 10)},
     * clamped to {@code 1..50,000,000}.
     */
    public static long damageTaken(int mobAttack, int attackRatioPercent, double u01, int playerDef, int playerLevel) {
        int effectiveAttack = (int) ((long) mobAttack * attackRatioPercent / 100L);
        double raw = effectiveAttack * (1.2 + 0.2 * u01);
        double taken = raw * (1.0 - playerDef / (playerDef + 300.0 + 2.0 * raw)) - (playerDef / 25.0 + playerLevel / 10.0);
        if (taken <= 1.0) {
            return 1L;
        }
        return Math.min(MAX_INCOMING_DAMAGE, (long) taken);
    }

    /**
     * Meso pile of a monster: {@code floor((floor(2.1 * MonsterLevel) + 3) * roll / 100)}, roll in 90..110, at least 1.
     * Not published by MeowDB; it matches the Classic drop list's low-level piles (Snail 4..6).
     */
    public static int mesoDropAmount(int monsterLevel, int roll90to110) {
        int base = (int) Math.floor(2.1 * Math.max(1, monsterLevel)) + 3;
        return Math.max(1, base * roll90to110 / 100);
    }

    /**
     * Respawn delay of a spawn point (MeowDB Spawns): the first global respawn tick (every 7.56 s) at or after
     * the death plus the point's cooldown (5 s for a wave point, its own timer for a timed point).
     */
    public static long respawnDelay(long deathMillis, long cooldownMillis) {
        long ready = deathMillis + Math.max(0L, cooldownMillis);
        long tick = (ready + RESPAWN_TICK_MS - 1) / RESPAWN_TICK_MS * RESPAWN_TICK_MS;
        return tick - deathMillis;
    }
}
