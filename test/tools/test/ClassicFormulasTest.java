// Credits: NagasakiGG
package tools.test;

import client.CashShopStore;
import client.ProgressionStore;
import client.StatStore;
import client.VitalsStore;
import client.inventory.ClassicEquipment;
import constants.ClassicFormulas;
import constants.ExpTable;
import provider.MapleData;
import provider.MapleDataProviderFactory;
import provider.MapleDataTool;
import provider.wz.DirectWZFile;
import server.BeautyCouponFactory;
import server.CashCrateFactory;
import server.MapleStatEffect;
import server.life.MapleMonsterStats;
import tools.DatabaseConnection;

import java.awt.Point;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Verifies MeowDB-aligned formulas in {@link ClassicFormulas}, {@link ExpTable},
 * {@link MapleStatEffect}, {@link MapleMonsterStats}, and the runtime stores ({@link StatStore}, {@link VitalsStore}, {@link ProgressionStore}).
 */
public final class ClassicFormulasTest {

    private static int checks;

    private ClassicFormulasTest() {
    }

    @FunctionalInterface
    private interface TempWzAction {
        void run(Path root) throws Exception;
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void withTempWzPath(String prefix, TempWzAction action) throws Exception {
        Path tempRoot = Files.createTempDirectory(prefix);
        String previousWz = System.getProperty("wzpath");
        try {
            System.setProperty("wzpath", tempRoot.toString());
            action.run(tempRoot);
        } finally {
            if (previousWz == null) {
                System.clearProperty("wzpath");
            } else {
                System.setProperty("wzpath", previousWz);
            }
            try (java.util.stream.Stream<Path> walk = Files.walk(tempRoot)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static void withSkillBookFixtures(ThrowingRunnable action) throws Exception {
        withTempWzPath("mscw-skill-books-test", tempRoot -> {
            Path skillDir = tempRoot.resolve("Skill.wz");
            Files.createDirectories(skillDir);
            for (int jobId : new int[] { 0, 100, 200, 210, 300, 310, 400, 410 }) {
                String img = String.format("%03d.img", jobId);
                String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><imgdir name=\"" + img + "\"/>";
                Files.write(skillDir.resolve(img + ".xml"), xml.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            action.run();
        });
    }

    public static void main(String[] args) throws Exception {
        withSkillBookFixtures(() -> {
            testExpAndDeathLoss();
            testCharacterGrowthAndAp();
            testStatsPhysicalAndMagicDamage();
            testModifiersPipelineHealDotGuardAndTaken();
            testRuntimeStoreProgressionAndSafetyCharm();
            testDotIntegration();
            testDamageLockOrdering();
            testRuntimeGrowthByJob();
            testCashCrates();
            testBeautyCoupons();
        });
        testDirectBinaryWzReader();
        System.out.println("ClassicFormulasTest: all " + checks + " checks passed");
    }

    private static void testExpAndDeathLoss() {
        checkEq(15L, ExpTable.getExpNeededForLevel(1), "Exp Lv 1");
        checkEq(135L, ExpTable.getExpNeededForLevel(5), "Exp Lv 5");
        checkEq(372L, ExpTable.getExpNeededForLevel(6), "Exp Lv 6");
        checkEq(709716L, ExpTable.getExpNeededForLevel(50), "Exp Lv 50");
        checkEq(9482161548L, ExpTable.getExpNeededForLevel(99), "Exp Lv 99");
        try {
            ExpTable.getExpNeededForLevel(100);
            throw new AssertionError("Expected exception at Lv 100");
        } catch (IllegalArgumentException expected) {
            checks++;
        }
        checkEq(100, ExpTable.MAX_LEVEL, "EXP max level");

        // Lv 30 EXP to next = 95,700
        long req30 = ExpTable.getExpNeededForLevel(30);
        checkEq(95700L, req30, "Exp Lv 30");
        checkEq(9570L, ClassicFormulas.expLossOnDeath(30, 50_000L, 4), "Death loss LUK 4 (10%)");
        checkEq(6699L, ClassicFormulas.expLossOnDeath(30, 50_000L, 10), "Death loss LUK 10 (7%)");
        checkEq(5742L, ClassicFormulas.expLossOnDeath(30, 50_000L, 20), "Death loss LUK 20 (6%)");
        checkEq(5167L, ClassicFormulas.expLossOnDeath(30, 50_000L, 50), "Death loss LUK 50 (5.4%)");
        checkEq(4976L, ClassicFormulas.expLossOnDeath(30, 50_000L, 100), "Death loss LUK 100 (5.2%)");
        checkEq(1200L, ClassicFormulas.expLossOnDeath(30, 1_200L, 4), "Death loss clamped to EXP");
        checkEq(0L, ClassicFormulas.expLossOnDeath(30, 0L, 4), "Death loss at 0 EXP");
        checkEq(0L, ClassicFormulas.expLossOnDeath(100, 10_000L, 4), "Death loss at Lv 100");
    }

    private static void testCharacterGrowthAndAp() {
        checkEq(25, ClassicFormulas.totalAp(1), "AP Lv 1");
        checkEq(70, ClassicFormulas.totalAp(10), "AP Lv 10");
        checkEq(170, ClassicFormulas.totalAp(30), "AP Lv 30");

        checkEq(50, ClassicFormulas.baseMaxHp(1, 0), "Beginner Lv 1 HP");
        checkEq(5, ClassicFormulas.baseMaxMp(1, 0), "Beginner Lv 1 MP");
        checkEq(194, ClassicFormulas.baseMaxHp(10, 0), "Beginner Lv 10 HP");
        checkEq(113, ClassicFormulas.baseMaxMp(10, 0), "Beginner Lv 10 MP");

        // Lv 11 Warrior: 50 + 16*9 + 350*1 + 28*1 = 572 HP; 5 + 12*9 + 150*1 + 12*1 = 275 MP
        checkEq(572, ClassicFormulas.baseMaxHp(11, 100), "Warrior Lv 11 HP");
        checkEq(275, ClassicFormulas.baseMaxMp(11, 100), "Warrior Lv 11 MP");

        // Magician Lv 10 uses Beginner Lv 2..10 growth (+16/+12) + 1st job (+150/+350)
        checkEq(344, ClassicFormulas.baseMaxHp(10, 200), "Magician Lv 10 HP");
        checkEq(463, ClassicFormulas.baseMaxMp(10, 200), "Magician Lv 10 MP");

        // Magician Lv 30 (2nd job): 50 + 144 + 300 + 320 = 814 HP; 5 + 108 + 700 + 440 = 1253 MP
        checkEq(814, ClassicFormulas.baseMaxHp(30, 210), "Magician Lv 30 HP");
        checkEq(1253, ClassicFormulas.baseMaxMp(30, 210), "Magician Lv 30 MP");

        // Bowman / Thief Lv 30 (2nd job)
        checkEq(1134, ClassicFormulas.baseMaxHp(30, 310), "Bowman Lv 30 HP");
        checkEq(953, ClassicFormulas.baseMaxMp(30, 310), "Bowman Lv 30 MP");
        checkEq(1134, ClassicFormulas.baseMaxHp(30, 410), "Thief Lv 30 HP");
        checkEq(953, ClassicFormulas.baseMaxMp(30, 410), "Thief Lv 30 MP");

        // Magician Lv 9 per-level growth still Beginner rate
        checkEq(16, ClassicFormulas.perLevelHp(200, 9), "Magician Lv 9 HP step");
        checkEq(12, ClassicFormulas.perLevelMp(200, 9), "Magician Lv 9 MP step");
        checkEq(16, ClassicFormulas.perLevelHp(200, 11), "Magician Lv 11 HP step");
        checkEq(22, ClassicFormulas.perLevelMp(200, 11), "Magician Lv 11 MP step");
    }

    private static void testStatsPhysicalAndMagicDamage() {
        checkEq(120, ClassicFormulas.magicTotal(100, 50, 20), "MagicTotal = floor(INT/2) + Gear + Buff");
        checkEq(25, ClassicFormulas.derivedWdef(100), "Derived WDEF = floor(STR/4)");
        checkEq(25, ClassicFormulas.derivedMdef(100), "Derived MDEF = floor(INT/4)");
        checkEq(20, ClassicFormulas.derivedAvoidability(30, 31), "Derived EVA");
        checkEq(36, ClassicFormulas.derivedAccuracy(100, 30, 4, 4, 4), "Warrior derived ACC");

        double mult1H = ClassicFormulas.weaponMultiplier(130, ClassicFormulas.Action.SWING);
        checkClose(1.8, mult1H, 1e-9, "Sword 1H multiplier");
        checkEq(164, (long) ClassicFormulas.physicalRawMin(100, 0, 70, 120, 40, mult1H, 50, 100, 50), "Warrior basic min M=0");
        checkEq(319, (long) ClassicFormulas.physicalRawMax(100, 70, 120, 40, mult1H, 50, 100, 50), "Warrior basic max");
        checkEq(270, (long) ClassicFormulas.physicalRawMin(100, 10, 70, 120, 40, mult1H, 50, 100, 50), "Warrior basic min M=10");
        checkEq(427, (long) ClassicFormulas.physicalRawMin(260, 0, 70, 120, 40, mult1H, 50, 100, 50), "Warrior Power Strike min M=0");
        checkEq(829, (long) ClassicFormulas.physicalRawMax(260, 70, 120, 40, mult1H, 50, 100, 50), "Warrior Power Strike max");
        checkEq(703, (long) ClassicFormulas.physicalRawMin(260, 10, 70, 120, 40, mult1H, 50, 100, 50), "Warrior Power Strike min M=10");

        // Magic raw damage
        checkClose(326.88, ClassicFormulas.magicRawMin(150, 0, 200, 160), 0.01, "Magic min M=0");
        checkClose(595.68, ClassicFormulas.magicRawMin(150, 10, 200, 160), 0.01, "Magic min M=10");
        checkClose(684.0, ClassicFormulas.magicRawMax(150, 200, 160), 0.01, "Magic max");
    }

    private static void testModifiersPipelineHealDotGuardAndTaken() {
        checkClose(1.06, ClassicFormulas.comboAttackMultiplier(2), 1e-9, "Combo Lv 2");
        checkClose(1.20, ClassicFormulas.comboAttackMultiplier(30), 1e-9, "Combo Lv 30");
        checkClose(1.60, ClassicFormulas.panicComaMultiplier(4), 1e-9, "Panic 4 orbs");
        checkClose(1.20, ClassicFormulas.chargeMultiplier(30), 1e-9, "Charge Lv 30");
        checkEq(135, ClassicFormulas.elementAmpDamagePercent(30), "ElemAmp Dmg Lv 30");
        checkEq(150, ClassicFormulas.elementAmpMpPercent(30), "ElemAmp MP Lv 30");
        checkEq(140, ClassicFormulas.shadowPartnerPercent(30), "Shadow Partner Lv 30");

        // Effective DEF & Defended
        checkEq(120, ClassicFormulas.effectiveDef(100, 0, 20), "Effective DEF");
        checkClose(500.0 * 100.0 / 220.0, ClassicFormulas.defendedDamage(500.0, 120), 0.001, "Defended damage");

        // Elements & Composition
        checkClose(0.0, ClassicFormulas.elementMultiplier("F", "F1"), 1e-9, "Immune single");
        checkClose(0.75, ClassicFormulas.elementMultiplier("F", "F2"), 1e-9, "Resistant single");
        checkClose(1.0, ClassicFormulas.elementMultiplier("F", ""), 1e-9, "Neutral single");
        checkClose(1.25, ClassicFormulas.elementMultiplier("F", "F3"), 1e-9, "Weak single");
        checkClose(0.0, ClassicFormulas.elementMultiplier("FI", "F1I1"), 1e-9, "Composition 0.00");
        checkClose(0.25, ClassicFormulas.elementMultiplier("FI", "F2I1"), 1e-9, "Composition 0.25");
        checkClose(0.50, ClassicFormulas.elementMultiplier("FI", "F2I2"), 1e-9, "Composition 0.50");
        checkClose(0.75, ClassicFormulas.elementMultiplier("FI", "F3I1"), 1e-9, "Composition 0.75");
        checkClose(1.25, ClassicFormulas.elementMultiplier("FI", "F3"), 1e-9, "Composition 1.25");
        checkClose(1.50, ClassicFormulas.elementMultiplier("FI", "F3I3"), 1e-9, "Composition 1.50");

        MapleMonsterStats stats = new MapleMonsterStats(100100, 30, 100L, 50L, 10L, 0, false, "F2", 0, 0, false);
        checkTrue(stats.resists("F"), "MapleMonsterStats.resists F on F2");
        checkClose(0.75, stats.elementEffectiveness("F"), 1e-9, "MapleMonsterStats elementEffectiveness");

        // Level gap & clamp
        checkClose(1.0, ClassicFormulas.levelScale(30, 30), 1e-9, "LevelScale equal");
        checkClose(1.0 / 1.125, ClassicFormulas.levelScale(30, 35), 1e-9, "LevelScale +5");
        checkClose(1.0 / 1.5, ClassicFormulas.levelScale(30, 40), 1e-9, "LevelScale +10");
        checkEq(1L, ClassicFormulas.clampDamage(0.5), "Clamp floor");
        checkEq(99_999L, ClassicFormulas.clampDamage(250_000.9), "Clamp ceiling");

        // Heal, DoT, Bleed, Invincible
        double pool = ClassicFormulas.healPool(50, 4, 250, 100, 3, 0.1);
        checkEq(418, ClassicFormulas.healPerAlly(pool, 3), "Heal ally");
        checkEq(278L, ClassicFormulas.healUndeadDamage(pool, 3), "Heal undead");
        checkEq(9L, ClassicFormulas.magicDotPerTick(20, 120, 30, 1.0, 40, 40, 3), "Magic DoT");
        checkEq(18L, ClassicFormulas.axeBleedPerTick(40, 60, 30, 50, 40, 40, 40, 3), "Axe Bleed");
        checkEq(0L, ClassicFormulas.invincibleRetaliation(0, 120, 30, 40, 40), "Invincible Lv 0");
        checkEq(36L, ClassicFormulas.invincibleRetaliation(20, 100, 25, 40, 40), "Invincible Lv 20");

        // Guard, Incoming damage, Meso
        checkClose(0.0, ClassicFormulas.shieldGuardChance(0), 1e-9, "Shield guard 0 WDEF");
        checkClose(0.05, ClassicFormulas.shieldGuardChance(10), 1e-9, "Shield guard floor 5%");
        checkClose(0.20, ClassicFormulas.shieldGuardChance(125), 1e-9, "Shield guard 125 WDEF");
        checkClose(0.05, ClassicFormulas.clawGuardChance(20), 1e-9, "Claw guard Lv 20");
        checkTrue(ClassicFormulas.damageTaken(100, 100, 0.0, 50, 30) < 120L, "Damage taken reduced by DEF");
        checkEq(50_000_000L, ClassicFormulas.damageTaken(100_000_000, 100, 1.0, 0, 1), "Damage taken cap 50M");
        checkEq(66, ClassicFormulas.mesoDropAmount(30, 100), "Meso drop estimate");
        checkTrue(ClassicFormulas.outgoingHitChance(50, 30, 30, 10) > 0.99, "Hit chance high ACC");
        checkEq(4, ClassicFormulas.mesoDropAmount(1, 90), "Meso drop Lv 1 low roll");
        checkEq(5, ClassicFormulas.mesoDropAmount(1, 110), "Meso drop Lv 1 high roll");

        // Respawn on the global 7.56 s tick after the cooldown
        checkEq(7560L, ClassicFormulas.respawnDelay(0L, 5000L), "Respawn first tick");
        checkEq(5000L, ClassicFormulas.respawnDelay(2560L, 5000L), "Respawn exactly on tick");
        checkEq(15120L - 3000L, ClassicFormulas.respawnDelay(3000L, 5000L), "Respawn next tick");

        // Hit bound: weapon families and highest action
        checkClose(3.5, ClassicFormulas.maxWeaponMultiplier(143), 1e-9, "Spear highest action");
        checkClose(2.5, ClassicFormulas.maxWeaponMultiplier(147), 1e-9, "Claw highest action");
        checkEq(30, ClassicFormulas.weaponStats(147, 10, 20, 30)[0], "Claw primary LUK");
        checkEq(30, ClassicFormulas.weaponStats(147, 10, 20, 30)[1], "Claw secondary STR + DEX");
        checkEq(20, ClassicFormulas.weaponStats(145, 10, 20, 30)[0], "Bow primary DEX");
        checkClose(120.0, ClassicFormulas.hitUpperBound(100.0, 1.0, 30, 30, true, 0.20), 1e-9, "Critical bound");
        checkClose(100.0 / 1.005, ClassicFormulas.hitUpperBound(100.0, 1.0, 30, 31, false, 0.20), 1e-9, "Level gap bound");
    }

    private static void testRuntimeStoreProgressionAndSafetyCharm() throws Exception {
        FakeDb db = new FakeDb();
        db.level = 1;
        db.job = 0;
        db.hp = 50;
        db.mp = 5;
        db.maxHp = 50;
        db.maxMp = 5;
        db.luk = 4;

        // Grant enough EXP to jump directly from Lv 1 Beginner to Lv 11 Beginner, then late-advance to Warrior (100)
        long totalExpToLv11 = 0L;
        for (int lv = 1; lv <= 10; lv++) {
            totalExpToLv11 += ExpTable.getExpNeededForLevel(lv);
        }
        try (Connection c = db.connection()) {
            ProgressionStore.addExperience(c, 1L, totalExpToLv11);
            c.commit();
        }
        checkEq(11, db.level, "Db level after Lv 1..11 EXP");
        checkEq(50, db.ap, "Beginner Lv 11 AP (+50, no extra)");
        checkEq(210, db.maxHp, "Beginner Lv 11 MaxHP = 50 + 16*10");
        checkEq(125, db.maxMp, "Beginner Lv 11 MaxMP = 5 + 12*10");

        // Late 1st job advancement to Warrior (100): +350/+150 + catchup Lv 11 (+12 HP, +0 MP) = 572/275, no AP bonus, no HP refill
        db.hp = 100;
        db.mp = 50;
        try (Connection c = db.connection()) {
            StatStore.mutate(c, 9L, 1L, StatStore.Column.JOB, 100L);
            c.commit();
        }
        checkEq(100, db.job, "Job changed to Warrior");
        checkEq(50, db.ap, "No AP bonus on job advancement");
        checkEq(572, db.maxHp, "Warrior Lv 11 catch-up + 1st job MaxHP");
        checkEq(275, db.maxMp, "Warrior Lv 11 catch-up + 1st job MaxMP");
        checkEq(100, db.hp, "Job advancement does not refill current HP");
        checkEq(50, db.mp, "Job advancement does not refill current MP");

        // Fatal damage WITH Safety Charm: consumes charm, loses 0 EXP
        db.level = 30;
        db.exp = 20_000L;
        db.luk = 4;
        db.hp = 80;
        db.maxHp = 1000;
        db.mp = 200;
        db.maxMp = 300;
        db.charmQuantity = 1;
        VitalsStore.HurtResult charmed;
        try (Connection c = db.connection()) {
            charmed = VitalsStore.hurt(c, 9L, 1L, 500, 0, 1000L);
            c.commit();
        }
        checkEq(0, charmed.state.hp, "Fatal damage drops HP to 0");
        checkEq(0L, charmed.expLost, "Safety Charm prevents EXP loss");
        checkEq(20_000L, db.exp, "EXP untouched with Safety Charm");
        checkTrue(charmed.safetyCharm != null && charmed.safetyCharm.item.quantity == 0 && db.charmQuantity == 0, "Safety Charm consumed");
        checkTrue(db.safetyCharmRevive, "Full revive entitlement persisted with death");

        // A new connection models reconnect: no MapleCharacter memory is needed.
        try (Connection c = db.connection()) {
            checkTrue(VitalsStore.revive(c, 1L, 50), "Charmed revive updates dead character");
            c.rollback();
        }
        checkEq(0, db.hp, "Rolled-back revive leaves character dead");
        checkTrue(db.safetyCharmRevive, "Rolled-back revive preserves entitlement");
        try (Connection c = db.connection()) {
            checkTrue(VitalsStore.revive(c, 1L, 50), "Charmed revive can be retried");
            c.commit();
        }
        checkEq(1000, db.hp, "Charmed revive restores full HP");
        checkEq(300, db.mp, "Charmed revive restores full MP");
        checkTrue(!db.safetyCharmRevive, "Successful revive consumes entitlement");
        try (Connection c = db.connection()) {
            checkTrue(!VitalsStore.revive(c, 1L, 50), "Alive character cannot revive twice");
        }

        // Fatal damage WITHOUT Safety Charm: deducts 10% of Lv 30 EXP to next (9,570)
        db.hp = 80;
        VitalsStore.HurtResult uncharmed;
        try (Connection c = db.connection()) {
            uncharmed = VitalsStore.hurt(c, 9L, 1L, 500, 0, 1000L);
            c.commit();
        }
        checkEq(9570L, uncharmed.expLost, "Uncharmed death EXP loss reported");
        checkEq(20_000L - 9570L, db.exp, "Uncharmed death EXP loss deducted");
        checkTrue(!db.safetyCharmRevive, "Uncharmed death grants no full revive");
        db.mp = 12;
        try (Connection c = db.connection()) {
            checkTrue(VitalsStore.revive(c, 1L, 50), "Normal revive succeeds");
            c.commit();
        }
        checkEq(50, db.hp, "Normal revive restores only requested HP");
        checkEq(12, db.mp, "Normal revive preserves MP");
    }

    private static void testRuntimeGrowthByJob() throws Exception {
        // Cross the level 10 boundary in a single reward. Expected totals include
        // Beginner growth at level 10 and class growth at level 11, even for Magicians.
        for (int[] job : new int[][] { {0,32,24}, {100,44,24}, {200,32,34}, {300,38,29},
                {400,38,29}, {210,32,34}, {310,38,29}, {410,38,29} }) {
            FakeDb db = new FakeDb();
            db.level = db.rewardedLevel = 9;
            db.job = job[0];
            db.rewardedAdvancement = constants.ClassicJobs.advancement(db.job);
            db.maxHp = 500;
            db.maxMp = 300;
            db.hp = 20;
            db.mp = 10;
            try (Connection c = db.connection()) {
                ProgressionStore.addExperience(c, 1L, ExpTable.getExpNeededForLevel(9) + ExpTable.getExpNeededForLevel(10));
                c.commit();
            }
            checkEq(11, db.level, "Multi-level reward reaches level 11: " + db.job);
            checkEq(500 + job[1], db.maxHp, "Persisted class HP growth: " + db.job);
            checkEq(300 + job[2], db.maxMp, "Persisted class MP growth: " + db.job);
            checkEq(db.maxHp, db.hp, "Level-up refills HP: " + db.job);
            checkEq(db.maxMp, db.mp, "Level-up refills MP: " + db.job);
            db.hp = 20;
            db.mp = 10;
            try (Connection c = db.connection()) {
                ProgressionStore.addExperience(c, 1L, 1L);
                c.commit();
            }
            checkEq(500 + job[1], db.maxHp, "No repeated HP reward: " + db.job);
            checkEq(300 + job[2], db.maxMp, "No repeated MP reward: " + db.job);
            checkEq(20, db.hp, "EXP without level-up does not refill HP: " + db.job);
            checkEq(10, db.mp, "EXP without level-up does not refill MP: " + db.job);
        }
    }

    private static void testCashCrates() throws Exception {
        int[][] expectedCrates = {
                { CashCrateFactory.MYSTERY_FASHION_CRATE, 50 },
                { CashCrateFactory.FOUNDERS_MYSTERY_FASHION_CRATE, 50 },
                { CashCrateFactory.HALLOWEEN_MYSTERY_FASHION_CRATE, 50 },
                { CashCrateFactory.BLACK_FRIDAY_MYSTERY_FASHION_CRATE, 50 },
                { CashCrateFactory.AURORA_MYSTERY_FASHION_CRATE, 26 },
                { CashCrateFactory.SIGNATURE_STYLE_COLLECTION, 10 }
        };
        for (int[] spec : expectedCrates) {
            int crateId = spec[0];
            checkTrue(CashCrateFactory.isCrate(crateId), "Crate supported: " + crateId);
            java.util.List<CashCrateFactory.Entry> entries = CashCrateFactory.entries(crateId);
            checkEq(spec[1], entries.size(), "Crate item count: " + crateId);
            checkEq(CashCrateFactory.BASIS_TOTAL, CashCrateFactory.totalWeight(crateId), "Crate weight sums to 100.00%: " + crateId);
            int sum = 0;
            for (CashCrateFactory.Entry entry : entries) {
                sum += entry.basisPoints;
                checkTrue(entry.basisPoints > 0, "Positive weight: " + entry.itemId);
                if (crateId == CashCrateFactory.SIGNATURE_STYLE_COLLECTION) {
                    checkEq(568, entry.itemId / 10_000, "Outfit set coupon range: " + entry.itemId);
                } else {
                    checkEq(1, entry.itemId / 1_000_000, "Cash equipment range: " + entry.itemId);
                    checkTrue(ClassicEquipment.slotFor(entry.itemId) != 0, "Valid ClassicEquipment slot: " + entry.itemId);
                }
            }
            checkEq(CashCrateFactory.BASIS_TOTAL, sum, "Sum of entry basisPoints: " + crateId);
        }
        checkTrue(!CashCrateFactory.isCrate(9999999), "Unknown crate rejected");

        CashCrateFactory.Entry first = CashCrateFactory.roll(CashCrateFactory.MYSTERY_FASHION_CRATE, 0.0);
        CashCrateFactory.Entry last = CashCrateFactory.roll(CashCrateFactory.MYSTERY_FASHION_CRATE, 0.999999);
        checkEq(1007205, first.itemId, "First Mystery Fashion Crate item (Gothic Mini Hat)");
        checkEq(1087043, last.itemId, "Last Mystery Fashion Crate item (Snowflake Gloves)");
        checkEq(200, first.basisPoints, "Gothic Mini Hat rate = 2.00%");
        checkEq(200, last.basisPoints, "Snowflake Gloves rate = 2.00%");

        CashCrateFactory.Entry bfFirst = CashCrateFactory.roll(CashCrateFactory.BLACK_FRIDAY_MYSTERY_FASHION_CRATE, 0.0);
        checkEq(1007157, bfFirst.itemId, "First Black Friday Crate item (Dark Musician Headphones)");

        // Transaction test for single-slot crate opening
        FakeDb db = new FakeDb();
        db.crateId = CashCrateFactory.BLACK_FRIDAY_MYSTERY_FASHION_CRATE;
        db.crateSlot = 3;
        db.crateQuantity = 2;
        CashShopStore.CrateReward opened;
        try (Connection c = db.connection()) {
            opened = CashShopStore.openCrate(c, 9L, 1L, CashCrateFactory.BLACK_FRIDAY_MYSTERY_FASHION_CRATE, 3, 1702024, 1000L);
            c.commit();
        }
        checkEq(1, opened.sources.size(), "One crate stack updated");
        checkEq(1, opened.sources.get(0).item.quantity, "Crate stack decremented 2 -> 1");
        checkEq(1, db.crateQuantity, "Persisted crate stack decremented");
        checkEq(1, opened.rewards.size(), "One reward item granted");
        checkEq(CashShopStore.CASH_EQUIPMENT, opened.rewards.get(0).type, "Reward goes into CASH_EQUIPMENT bag");
        checkEq(1702024, opened.rewards.get(0).item.itemId, "Reward item matches rolled item (Blazing Sword)");
        checkTrue(db.rewardInserted && db.rewardItemId == 1702024, "Reward item inserted into bag slot");
        checkEq(CashShopStore.CASH_EQUIPMENT, db.rewardInventoryType, "Equip reward row written as CASH_EQUIPMENT");
        checkEq(1000L + 90L * 86_400_000L, db.rewardExpiration, "Crate reward expires after 90 days");
        checkEq(1000L + 90L * 86_400_000L, opened.rewards.get(0).item.expiresMs, "Crate reward carries its 90-day expiry");

        int signature = CashCrateFactory.SIGNATURE_STYLE_COLLECTION;
        checkEq(5680002, CashCrateFactory.roll(signature, 0.0).itemId, "Signature box first roll (Frieren 0.00%)");
        checkEq(5680002, CashCrateFactory.roll(signature, 0.0149).itemId, "Signature box roll 1.49% stays Frieren");
        checkEq(5680003, CashCrateFactory.roll(signature, 0.0151).itemId, "Signature box roll 1.51% is Frieren (Ringlets)");
        checkEq(5680007, CashCrateFactory.roll(signature, 0.0451).itemId, "Signature box roll 4.51% is Himmel");
        checkEq(5680005, CashCrateFactory.roll(signature, 0.0701).itemId, "Signature box roll 7.01% is Fern");
        checkEq(5680010, CashCrateFactory.roll(signature, 0.6999).itemId, "Signature box roll 69.99% is Linie");
        checkEq(5680011, CashCrateFactory.roll(signature, 0.7001).itemId, "Signature box roll 70.01% is L\u00fcgner");
        checkEq(5680011, CashCrateFactory.roll(signature, 0.999999).itemId, "Signature box last roll is L\u00fcgner");

        FakeDb couponDb = new FakeDb();
        couponDb.crateId = signature;
        couponDb.crateSlot = 4;
        couponDb.crateQuantity = 1;
        CashShopStore.CrateReward coupon;
        try (Connection c = couponDb.connection()) {
            coupon = CashShopStore.openCrate(c, 9L, 1L, signature, 4, 5680009, 1000L);
            c.commit();
        }
        checkEq(0, coupon.sources.get(0).item.quantity, "Last Signature box consumed");
        checkEq(CashShopStore.CASH_ITEMS, coupon.rewards.get(0).type, "Outfit coupon goes into the CASH_ITEMS bag");
        checkEq(5680009, coupon.rewards.get(0).item.itemId, "Outfit coupon matches rolled item (Aura)");
        checkEq(CashShopStore.CASH_ITEMS, couponDb.rewardInventoryType, "Outfit coupon row written as CASH_ITEMS");

        tools.data.input.SeekableLittleEndianAccessor field = Reflect.slea(tools.PacketIO.unhex(
                "1301a806ce05030070ae4f000100000083010000000000000300000005000000"));
        field.skip(10);
        List<CashShopStore.CrateUse> fieldUses = parseCrateUses(field, 3, false, false);
        checkEq(387, fieldUses.get(0).id, "Field crate cash serial");
        checkEq(3, fieldUses.get(0).slot, "Field crate source slot");
        checkEq(5, fieldUses.get(0).quantity, "Field crate quantity");

        tools.data.input.SeekableLittleEndianAccessor shop = Reflect.slea(tools.PacketIO.unhex(
                "ce03400170ae4f00010000008801000000000000000000000100000000"));
        shop.skip(6);
        List<CashShopStore.CrateUse> shopUses = parseCrateUses(shop, 0, true, true);
        checkEq(392, shopUses.get(0).id, "Locker crate cash serial");
        checkEq(0, shopUses.get(0).slot, "Locker crate position");
        checkEq(1, shopUses.get(0).quantity, "Locker crate quantity");
        checkEq(0, shop.available(), "Shop request consumed the trailing context byte");

        FakeDb lockerDb = new FakeDb();
        lockerDb.crateId = signature;
        lockerDb.crateQuantity = 3;
        CashShopStore.CrateReward lockerReward;
        try (Connection c = lockerDb.connection()) {
            lockerReward = (CashShopStore.CrateReward) Reflect.call("client.CashShopStore", "openCrate",
                    Reflect.t(Connection.class, long.class, long.class, int.class, List.class, List.class, boolean.class, long.class),
                    c, 9L, 1L, signature, java.util.Collections.singletonList(new CashShopStore.CrateUse(202L, 0, 2)),
                    java.util.Arrays.asList(5680002, 5680011), true, 1000L);
            c.commit();
        }
        checkEq(1, lockerDb.crateQuantity, "Opening twice reduces the persisted locker stack by two");
        checkEq(0, lockerReward.sources.size(), "Locker has no character source slot to update");
        checkEq(2, lockerReward.rewards.size(), "Two rewards for two crates");
        checkEq(CashShopStore.CASH_ITEMS, lockerReward.rewards.get(0).type, "Locker coupon goes to character Cash tab");
        checkTrue(lockerReward.rewards.get(0).slot != lockerReward.rewards.get(1).slot, "Batch rewards get distinct slots");
    }

    @SuppressWarnings("unchecked")
    private static List<CashShopStore.CrateUse> parseCrateUses(tools.data.input.SeekableLittleEndianAccessor reader,
            int firstSlot, boolean shop, boolean locker) throws Exception {
        return (List<CashShopStore.CrateUse>) Reflect.call("server.CashCrates", "readUses",
                Reflect.t(tools.data.input.SeekableLittleEndianAccessor.class, int.class, boolean.class, boolean.class),
                reader, firstSlot, shop, locker);
    }

    private static void testBeautyCoupons() throws Exception {
        int[] coupons = { BeautyCouponFactory.MYSTERY_HAIR_COUPON, BeautyCouponFactory.MYSTERY_FACE_COUPON };
        for (int coupon : coupons) {
            checkTrue(BeautyCouponFactory.isCoupon(coupon), "Beauty coupon supported: " + coupon);
            for (int gender = 0; gender <= 1; gender++) {
                java.util.List<BeautyCouponFactory.Style> styles = BeautyCouponFactory.styles(coupon, gender);
                checkEq(6, styles.size(), "Six styles per gender: " + coupon + "/" + gender);
                java.util.Set<Integer> ids = new java.util.HashSet<>();
                for (BeautyCouponFactory.Style style : styles) {
                    ids.add(style.baseId);
                    int expectedPrefix = (coupon == BeautyCouponFactory.MYSTERY_HAIR_COUPON ? 30 : 20) + gender;
                    checkEq(expectedPrefix, style.baseId / 1000, "Style ID matches coupon and gender: " + style.baseId);
                }
                checkEq(6, ids.size(), "Distinct styles: " + coupon + "/" + gender);
                checkEq(styles.get(0).baseId, BeautyCouponFactory.roll(coupon, gender, 0.0).baseId, "First style at 0.0");
                checkEq(styles.get(0).baseId, BeautyCouponFactory.roll(coupon, gender, 0.1666).baseId, "First style below 1/6");
                checkEq(styles.get(1).baseId, BeautyCouponFactory.roll(coupon, gender, 0.1667).baseId, "Second style from 1/6");
                checkEq(styles.get(5).baseId, BeautyCouponFactory.roll(coupon, gender, 0.999999).baseId, "Last style below 1.0");
            }
            checkEq(0, BeautyCouponFactory.styles(coupon, 2).size(), "Unknown gender has no styles");
        }
        checkTrue(!BeautyCouponFactory.isCoupon(5150001), "Other hair coupons are not Mystery coupons");
        BeautyCouponFactory.Style metro = BeautyCouponFactory.roll(BeautyCouponFactory.MYSTERY_HAIR_COUPON, 0, 0.7);
        checkEq(30050, metro.baseId, "Fifth male hair is Metro");
        checkEq(30057, BeautyCouponFactory.colored(BeautyCouponFactory.MYSTERY_HAIR_COUPON, metro, 30037), "Hair keeps colour digit");
        BeautyCouponFactory.Style timid = BeautyCouponFactory.roll(BeautyCouponFactory.MYSTERY_FACE_COUPON, 1, 0.2);
        checkEq(21038, timid.baseId, "Second female face is Timid Face");
        checkEq(21338, BeautyCouponFactory.colored(BeautyCouponFactory.MYSTERY_FACE_COUPON, timid, 21302), "Face keeps eye colour digit");
        checkEq(21038, BeautyCouponFactory.colored(BeautyCouponFactory.MYSTERY_FACE_COUPON, timid, 21001), "Eye colour 0 stays base");
    }

    private static void testDamageLockOrdering() throws Exception {
        FakeDb db = new FakeDb();
        db.level = 30;
        db.exp = 20000;
        db.hp = 50;
        db.refillAtLock = true;
        try (Connection c = db.connection()) {
            VitalsStore.HurtResult result = VitalsStore.hurt(c, 9L, 1L, 100, 0, 1000L);
            checkEq(100, result.state.hp, "Damage uses HP committed before lock acquisition");
            checkEq(0L, result.expLost, "Concurrent refill does not cause false death penalty");
            checkEq(20000L, db.exp, "Concurrent refill preserves EXP");
            c.commit();
        }
        checkTrue(db.accountLocked && db.characterLocked, "Damage locks account then character before reading");
    }

    @SuppressWarnings("unchecked")
    private static void testDotIntegration() throws Exception {
        String values = "<int name='dot' value='40'/><int name='dotTime' value='3'/><int name='dotInterval' value='1'/>";
        checkTrue(SkillCases.effect(1100001, values).isPhysicalBleed(), "Axe Mastery uses physical bleed");
        checkTrue(SkillCases.effect(1111002, values).isPhysicalBleed(), "Classic Coma uses physical bleed");
        checkTrue(!SkillCases.effect(2101004, values).isPhysicalBleed(), "Fire DoT uses magic damage");
        for (String element : new String[] { "", "F2", "F1" }) {
            server.maps.MapleMap map = new server.maps.MapleMap(100000000L, 0, null);
            client.MapleCharacter chr = new client.MapleCharacter(null, (client.CharacterStore.Stored) PacketCases.stored(1));
            chr.setMap(map);
            server.maps.MapleMap.LifeListener listener = new server.maps.MapleMap.LifeListener() {
                public void spawn(server.life.MonsterSnapshot monster) { }
                public void remove(server.life.MonsterSnapshot monster, long killer) { }
                public void controller(server.life.MonsterSnapshot monster, boolean owns) { }
            };
            Object membership = Reflect.make("server.maps.MapleMap$Membership", Reflect.t(long.class, client.MapleCharacter.class,
                    server.maps.MapleMap.LifeListener.class), 1L, chr, listener);
            ((Map<Long,Object>) Reflect.field(map, "members")).put(1L, membership);
            server.life.MapleMonster monster = (server.life.MapleMonster) Reflect.make("server.life.MapleMonster",
                    Reflect.t(long.class, server.life.SpawnPoint.class, MapleMonsterStats.class, int.class, int.class, int.class, int.class),
                    900L, null, new MapleMonsterStats(100100, 10, 100, 0, 100, 0, false, element, 0, 0, false), 0, 0, 0, 0);
            ((Map<Long,server.life.MapleMonster>) Reflect.field(map, "monsters")).put(900L, monster);
            map.applyMonsterDot(1, 900, "F", 2101004, 75, 600000, 3);
            checkEq(element.equals("F1") ? 0 : 1, ((Map<?,?>) Reflect.field(monster, "dots")).size(),
                    "DoT scheduling respects immunity but permits resistance: " + element);
            ((Map<?,?>) Reflect.field(monster, "dots")).clear();
        }
    }

    /** Minimal in-memory JDBC mock implementing the SQL statements used by the runtime stores + CashShopStore.consumeFirst. */
    private static final class FakeDb {
        int str = 4, dex = 4, intel = 4, luk = 4;
        int level = 1, job = 0, hp = 50, mp = 5, maxHp = 50, maxMp = 5, ap = 0;
        int rewardedLevel = 1, rewardedAdvancement = 0;
        int beginnerSp = 0, sp = 0, secondJobSp = 0, thirdJobSp = 0, fame = 0;
        long exp = 0L;
        int charmQuantity = 0;
        boolean safetyCharmRevive;
        boolean refillAtLock, accountLocked, characterLocked;
        int crateId, crateQuantity, crateSlot, rewardItemId;
        int rewardInventoryType;
        long rewardExpiration;
        boolean rewardInserted;

        Connection connection() {
            final Map<java.lang.reflect.Field, Object> committed = new HashMap<>();
            for (java.lang.reflect.Field field : FakeDb.class.getDeclaredFields()) {
                try { committed.put(field, field.get(this)); }
                catch (IllegalAccessException failure) { throw new AssertionError(failure); }
            }
            return (Connection) Proxy.newProxyInstance(FakeDb.class.getClassLoader(), new Class<?>[] { Connection.class }, (p, m, args) -> {
                switch (m.getName()) {
                    case "getAutoCommit": return false;
                    case "setAutoCommit":
                    case "commit":
                        for (java.lang.reflect.Field field : committed.keySet()) committed.put(field, field.get(this));
                        return null;
                    case "rollback":
                        for (Map.Entry<java.lang.reflect.Field, Object> field : committed.entrySet()) field.getKey().set(this, field.getValue());
                        return null;
                    case "releaseSavepoint":
                    case "close": return null;
                    case "setSavepoint": return (Savepoint) Proxy.newProxyInstance(FakeDb.class.getClassLoader(), new Class<?>[] { Savepoint.class }, (spP, spM, spA) -> spM.getName().equals("getSavepointId") ? 1 : "");
                    case "prepareStatement": return statement((String) args[0]);
                    default: throw new UnsupportedOperationException("Connection." + m.getName());
                }
            });
        }

        private PreparedStatement statement(String sql) {
            Map<Integer, Object> params = new HashMap<>();
            return (PreparedStatement) Proxy.newProxyInstance(FakeDb.class.getClassLoader(), new Class<?>[] { PreparedStatement.class }, (p, m, args) -> {
                switch (m.getName()) {
                    case "setInt":
                    case "setLong":
                    case "setString":
                    case "setBoolean":
                        params.put((Integer) args[0], args[1]);
                        return null;
                    case "close": return null;
                    case "executeQuery": return query(sql, params);
                    case "executeUpdate": return update(sql, params);
                    case "getGeneratedKeys": return rows(new Object[] { 303L });
                    default: throw new UnsupportedOperationException("PreparedStatement." + m.getName() + " for " + sql);
                }
            });
        }

        private ResultSet query(String sql, Map<Integer, Object> params) {
            if (sql.contains("FROM characters") && sql.contains("FOR UPDATE")) {
                if (refillAtLock) {
                    if (!accountLocked) throw new AssertionError("Character locked before account");
                    hp = maxHp = 200;
                    refillAtLock = false;
                }
                characterLocked = true;
            }
            if (sql.startsWith("SELECT hp,safetyCharmRevive FROM characters")) {
                return rows(new Object[] { hp, safetyCharmRevive });
            }
            if (sql.contains("FROM characters ch LEFT JOIN skills k")) {
                if (refillAtLock) throw new AssertionError("Vitals read before character lock");
                return rows(new Object[] {
                        (long) str, (long) dex, (long) intel, (long) luk, (long) level, (long) job,
                        (long) hp, (long) mp, exp, 0L, ap, rewardedLevel, 0, 0, (long) maxHp, (long) maxMp, fame
                });
            }
            if (sql.startsWith("SELECT skillid,skilllevel FROM skills")) {
                return rows();
            }
            if (sql.startsWith("SELECT level,exp FROM characters")) {
                return rows(new Object[] { level, exp });
            }
            if (sql.startsWith("SELECT level,job FROM characters")) {
                return rows(new Object[] { level, job });
            }
            if (sql.contains("rewardedLevel,rewardedAdvancement,beginnerSp")) {
                return rows(new Object[] { rewardedLevel, rewardedAdvancement, beginnerSp, sp, secondJobSp, thirdJobSp });
            }
            if (sql.startsWith("SELECT banned,gm FROM accounts")) {
                return rows(new Object[] { false, true });
            }
            if (sql.startsWith("SELECT banned FROM accounts")) {
                accountLocked = true;
                return rows(new Object[] { false });
            }
            if (sql.startsWith("SELECT id FROM characters WHERE id=? AND accountid=?")) {
                return rows(new Object[] { 1L });
            }
            if (sql.startsWith("SELECT id FROM characters WHERE id=?")) {
                return rows(new Object[] { 1L });
            }
            if (sql.contains("FROM inventoryitems l")) {
                if (sql.contains("l.inventoryitemid=?")) {
                    if (crateQuantity > 0 && Long.valueOf(202L).equals(params.get(2))) {
                        return rows(new Object[] { 202L, 777, crateId, crateQuantity, "", 0L, 0L });
                    }
                    return rows();
                }
                if (sql.contains("AND l.position=? AND l.consumed=FALSE")) {
                    if (crateQuantity > 0 && Integer.valueOf(CashShopStore.CASH_ITEMS).equals(params.get(3)) && Integer.valueOf(crateSlot).equals(params.get(4))) {
                        return rows(new Object[] { 202L, 777, crateId, crateQuantity, "", 0L, 0L });
                    }
                    return rows();
                }
                if (charmQuantity <= 0 || !Integer.valueOf(CashShopStore.SAFETY_CHARM).equals(params.get(2))) {
                    return rows();
                }
                return rows(new Object[] { 101L, 555, CashShopStore.SAFETY_CHARM, charmQuantity, "", 0L, 0L, 1 });
            }
            if (sql.startsWith("SELECT position FROM inventoryitems WHERE cash=TRUE")) {
                return rows();
            }
            throw new UnsupportedOperationException("Unhandled query: " + sql);
        }

        private int update(String sql, Map<Integer, Object> params) throws SQLException {
            if (sql.startsWith("UPDATE characters SET safetyCharmRevive=?")) {
                safetyCharmRevive = Boolean.TRUE.equals(params.get(1));
                return 1;
            }
            if (sql.startsWith("UPDATE characters SET hp=?,mp=?,safetyCharmRevive=FALSE")) {
                if (hp != 0) return 0;
                hp = ((Number) params.get(1)).intValue();
                mp = ((Number) params.get(2)).intValue();
                safetyCharmRevive = false;
                return 1;
            }
            if (sql.startsWith("UPDATE characters SET level=?,exp=? WHERE id=?")) {
                level = ((Number) params.get(1)).intValue();
                exp = ((Number) params.get(2)).longValue();
                return 1;
            }
            if (sql.startsWith("UPDATE characters SET hp=maxhp+?,mp=maxmp+?,maxhp=maxhp+?,maxmp=maxmp+?")) {
                int addHp = ((Number) params.get(1)).intValue();
                int addMp = ((Number) params.get(2)).intValue();
                maxHp += addHp;
                maxMp += addMp;
                hp = maxHp;
                mp = maxMp;
                return 1;
            }
            if (sql.startsWith("UPDATE characters SET hp=?,mp=? WHERE id=?")) {
                hp = ((Number) params.get(1)).intValue();
                mp = ((Number) params.get(2)).intValue();
                return 1;
            }
            if (sql.startsWith("UPDATE characters SET maxhp=maxhp+?,maxmp=maxmp+?")) {
                maxHp += ((Number) params.get(1)).intValue();
                maxMp += ((Number) params.get(2)).intValue();
                return 1;
            }
            if (sql.contains("rewardedLevel=?,rewardedAdvancement=?")) {
                ap += ((Number) params.get(1)).intValue();
                beginnerSp += ((Number) params.get(2)).intValue();
                sp += ((Number) params.get(3)).intValue();
                secondJobSp += ((Number) params.get(4)).intValue();
                thirdJobSp += ((Number) params.get(5)).intValue();
                rewardedLevel = ((Number) params.get(6)).intValue();
                rewardedAdvancement = ((Number) params.get(7)).intValue();
                return 1;
            }
            if (sql.startsWith("UPDATE characters SET job=? WHERE id=?")) {
                job = ((Number) params.get(1)).intValue();
                return 1;
            }
            if (sql.startsWith("UPDATE characters SET hp=GREATEST(0,hp-?),mp=GREATEST(0,mp-?)")) {
                hp = Math.max(0, hp - ((Number) params.get(1)).intValue());
                mp = Math.max(0, mp - ((Number) params.get(2)).intValue());
                return 1;
            }
            if (sql.startsWith("UPDATE characters SET exp=GREATEST(0,exp-?)")) {
                exp = Math.max(0L, exp - ((Number) params.get(1)).longValue());
                return 1;
            }
            if (sql.startsWith("UPDATE inventoryitems l SET l.characterid=NULL,l.position=0")) {
                return 0;
            }
            if (sql.startsWith("INSERT INTO inventoryitems(accountid,sn,itemid")) {
                rewardItemId = ((Number) params.get(2)).intValue();
                rewardExpiration = ((Number) params.get(3)).longValue();
                rewardInventoryType = ((Number) params.get(4)).intValue();
                return 1;
            }
            if (sql.startsWith("UPDATE inventoryitems SET characterid=?,inventorytype=?,position=?")) {
                rewardInserted = true;
                return 1;
            }
            if (sql.startsWith("UPDATE inventoryitems SET characterid=NULL,position=0")) {
                return 1;
            }
            if (sql.startsWith("UPDATE inventoryitems SET quantity=?,consumed=?")) {
                boolean consumed = Boolean.TRUE.equals(params.get(2));
                if (Long.valueOf(202L).equals(params.get(3))) {
                    crateQuantity = consumed ? 0 : ((Number) params.get(1)).intValue();
                } else {
                    charmQuantity = consumed ? 0 : ((Number) params.get(1)).intValue();
                }
                return 1;
            }
            if (sql.startsWith("UPDATE inventoryitems SET consumed=TRUE WHERE id=?")) {
                charmQuantity = 0;
                return 1;
            }
            if (sql.startsWith("DELETE FROM inventoryitems WHERE id=?")) {
                charmQuantity = 0;
                return 1;
            }
            throw new SQLException("Unhandled update: " + sql);
        }

        private ResultSet rows(Object[]... data) {
            final int[] index = { -1 };
            final boolean[] wasNull = { false };
            return (ResultSet) Proxy.newProxyInstance(FakeDb.class.getClassLoader(), new Class<?>[] { ResultSet.class }, (p, m, args) -> {
                switch (m.getName()) {
                    case "next":
                        index[0]++;
                        return index[0] < data.length;
                    case "close": return null;
                    case "wasNull": return wasNull[0];
                    case "getInt": {
                        Object v = data[index[0]][(Integer) args[0] - 1];
                        wasNull[0] = v == null;
                        return v == null ? 0 : ((Number) v).intValue();
                    }
                    case "getLong": {
                        Object v = data[index[0]][(Integer) args[0] - 1];
                        wasNull[0] = v == null;
                        return v == null ? 0L : ((Number) v).longValue();
                    }
                    case "getBoolean": {
                        Object v = data[index[0]][(Integer) args[0] - 1];
                        wasNull[0] = v == null;
                        return v != null && (Boolean) v;
                    }
                    case "getString": {
                        Object v = data[index[0]][(Integer) args[0] - 1];
                        wasNull[0] = v == null;
                        return (String) v;
                    }
                    default: throw new UnsupportedOperationException("ResultSet." + m.getName());
                }
            });
        }
    }

    private static void checkEq(long expected, long actual, String name) {
        checks++;
        if (expected != actual) {
            throw new AssertionError(name + ": expected " + expected + ", got " + actual);
        }
    }

    private static void checkClose(double expected, double actual, double eps, String name) {
        checks++;
        if (Double.isNaN(actual) || Math.abs(expected - actual) > eps) {
            throw new AssertionError(name + ": expected " + expected + " +/- " + eps + ", got " + actual);
        }
    }

    private static void checkTrue(boolean condition, String name) {
        checks++;
        if (!condition) {
            throw new AssertionError(name + ": expected true");
        }
    }

    /** Verifies DirectWZFile + WzMapleData reading straight from a synthetic PKG1 .wz archive (no XML dump). */
    private static void testDirectBinaryWzReader() throws Exception {
        byte[] img = buildTestImg();
        byte[] wz = buildPkg1Archive("Test.img", img, 100);
        withTempWzPath("mscw-direct-wz-test", tempRoot -> {
            Path dataDir = tempRoot.resolve("Data");
            Files.createDirectories(dataDir.resolve("String"));
            Files.write(dataDir.resolve("String/String_000.wz"), wz);

            checkTrue(MapleDataProviderFactory.getWzProvider("String.wz") instanceof DirectWZFile,
                    "DirectWZFile selected for Data/String");
            checkTrue(MapleDataProviderFactory.hasImage("String.wz", "Test.img"), "hasImage Test.img");
            checkTrue(!MapleDataProviderFactory.hasImage("String.wz", "Missing.img"), "missing image false");
            List<String> images = MapleDataProviderFactory.listImages("String.wz", null);
            checkEq(1, images.size(), "listImages count");
            checkTrue("Test.img".equals(images.get(0)), "listImages name");

            MapleData root = MapleDataProviderFactory.getImage("String.wz", "Test.img");
            checkEq(250, MapleDataTool.getInt("hp", root), "short hp");
            checkEq(123456, MapleDataTool.getInt("exp", root), "int exp");
            checkEq(9876543210L, MapleDataTool.getLong("big", root), "long big");
            checkClose(1.5, MapleDataTool.getFloat(root.getChildByPath("speed")), 1e-6, "float speed");
            checkTrue("Hello Classic".equals(MapleDataTool.getString("label", root)), "string label");
            Point vec = MapleDataTool.getPoint("vec", root);
            checkEq(12, vec.x, "vector x");
            checkEq(-34, vec.y, "vector y");
            MapleData resolved = MapleDataTool.resolveUol(root.getChildByPath("sub/alias"));
            checkTrue(resolved != null && "Hello Classic".equals(MapleDataTool.valueText(resolved)), "uol resolved");
        });
    }

    private static byte[] buildTestImg() throws IOException {
        ByteArrayOutputStream sub = new ByteArrayOutputStream();
        writeWzCount(sub, 1);
        writeWzStringBlock(sub, "alias");
        sub.write(9);
        byte[] uolPayload = buildExtendedUol("../label");
        writeLe32(sub, uolPayload.length);
        sub.write(uolPayload);

        ByteArrayOutputStream prop = new ByteArrayOutputStream();
        writeWzStringBlock(prop, "Property");
        writeLe16(prop, 0);
        writeWzCount(prop, 7);

        writeWzStringBlock(prop, "hp");
        prop.write(2);
        writeLe16(prop, 250);

        writeWzStringBlock(prop, "exp");
        prop.write(3);
        writeWzCompact(prop, 123456);

        writeWzStringBlock(prop, "big");
        prop.write(20);
        writeWzCompactLong(prop, 9876543210L);

        writeWzStringBlock(prop, "speed");
        prop.write(4);
        prop.write(128);
        writeLe32(prop, Float.floatToRawIntBits(1.5f));

        writeWzStringBlock(prop, "label");
        prop.write(8);
        writeWzStringBlock(prop, "Hello Classic");

        writeWzStringBlock(prop, "vec");
        prop.write(9);
        ByteArrayOutputStream vecBuf = new ByteArrayOutputStream();
        writeWzStringBlock(vecBuf, "Shape2D#Vector2D");
        writeWzCompact(vecBuf, 12);
        writeWzCompact(vecBuf, -34);
        byte[] vecBytes = vecBuf.toByteArray();
        writeLe32(prop, vecBytes.length);
        prop.write(vecBytes);

        writeWzStringBlock(prop, "sub");
        prop.write(9);
        ByteArrayOutputStream subExt = new ByteArrayOutputStream();
        writeWzStringBlock(subExt, "Property");
        writeLe16(subExt, 0);
        subExt.write(sub.toByteArray());
        byte[] subBytes = subExt.toByteArray();
        writeLe32(prop, subBytes.length);
        prop.write(subBytes);
        return prop.toByteArray();
    }

    private static byte[] buildExtendedUol(String target) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeWzStringBlock(out, "UOL");
        out.write(0);
        writeWzStringBlock(out, target);
        return out.toByteArray();
    }

    private static byte[] buildPkg1Archive(String imgName, byte[] imgBytes, int version) throws IOException {
        int headerSize = 20;
        int hash = 0;
        for (char c : Integer.toString(version).toCharArray()) {
            hash = hash * 32 + c + 1;
        }
        int encodedVersion = ~(hash ^ (hash >>> 8) ^ (hash >>> 16) ^ (hash >>> 24)) & 255;

        ByteArrayOutputStream dirPrefix = new ByteArrayOutputStream();
        writeWzCount(dirPrefix, 1);
        dirPrefix.write(4);
        writeWzString(dirPrefix, imgName);
        writeWzCompact(dirPrefix, imgBytes.length);
        writeWzCompact(dirPrefix, 0);
        int offsetPos = headerSize + 2 + dirPrefix.size();
        int imgOffset = offsetPos + 4;

        int value = (~(offsetPos - headerSize)) * hash - 0x581c3f6d;
        value = Integer.rotateLeft(value, value & 31);
        int encryptedOffset = (imgOffset - 2 * headerSize) ^ value;

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] { 'P', 'K', 'G', '1' });
        writeLe64(out, (long) (imgOffset + imgBytes.length - headerSize));
        writeLe32(out, headerSize);
        writeLe32(out, 0);
        writeLe16(out, encodedVersion);
        out.write(dirPrefix.toByteArray());
        writeLe32(out, encryptedOffset);
        out.write(imgBytes);
        return out.toByteArray();
    }

    private static void writeWzCount(ByteArrayOutputStream out, int n) throws IOException {
        writeWzCompact(out, n);
    }

    private static void writeWzCompact(ByteArrayOutputStream out, int v) throws IOException {
        if (v > -128 && v <= 127) {
            out.write((byte) v);
        } else {
            out.write(-128);
            writeLe32(out, v);
        }
    }

    private static void writeWzCompactLong(ByteArrayOutputStream out, long v) throws IOException {
        if (v > -128 && v <= 127) {
            out.write((byte) v);
        } else {
            out.write(-128);
            writeLe64(out, v);
        }
    }

    private static void writeWzStringBlock(ByteArrayOutputStream out, String s) throws IOException {
        out.write(0x73);
        writeWzString(out, s);
    }

    private static void writeWzString(ByteArrayOutputStream out, String s) {
        if (s.isEmpty()) {
            out.write(0);
            return;
        }
        int len = s.length();
        out.write((byte) (-len));
        for (int i = 0; i < len; i++) {
            out.write((byte) (s.charAt(i) ^ ((0xaa + i) & 255)));
        }
    }

    private static void writeLe16(ByteArrayOutputStream out, int v) {
        out.write(v & 255);
        out.write((v >>> 8) & 255);
    }

    private static void writeLe32(ByteArrayOutputStream out, int v) throws IOException {
        byte[] b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array();
        out.write(b);
    }

    private static void writeLe64(ByteArrayOutputStream out, long v) throws IOException {
        byte[] b = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array();
        out.write(b);
    }
}
