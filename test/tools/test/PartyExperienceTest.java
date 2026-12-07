// Credits: NagasakiGG
package tools.test;

import client.CharacterStore;
import client.MapleCharacter;
import constants.ServerConstants;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Logger;
import net.server.world.MapleParty;
import server.life.MapleMonster;
import server.life.MapleMonster.PartyExperience;
import server.life.MapleMonster.PartyExperience.Member;
import tools.DatabaseConnection;
import server.life.MapleMonster.PartyExperience.Share;
import server.life.MapleMonsterStats;
import server.life.MonsterSnapshot;
import server.life.SpawnPoint;
import server.maps.MapleMap;

/** Formula examples, real monster/map accounting and atomic reward persistence, without a live database. */
public final class PartyExperienceTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        formulas();
        activity();
        monsterAccounting();
        mapEligibility();
        WzCases.withFixtures(() -> { transactions(); return null; });
        System.out.println("All " + checks + " party EXP checks passed");
    }

    private static Member member(long id, int party, int level, long damage, boolean eligible) {
        return new Member(id, party, level, damage, eligible);
    }

    private static Map<Long, Share> allocate(long exp, long hp, Member... members) {
        return PartyExperience.allocate(exp, hp, Arrays.asList(members));
    }

    private static void share(Share value, long base, long bonus) {
        check(value != null && value.base == base && value.bonus == bonus && value.total == base + bonus,
                "Expected share " + base + " + " + bonus);
    }

    private static void formulas() {
        share(allocate(100, 100, member(1, 0, 20, 100, true)).get(1L), 100, 0);
        Map<Long, Share> two = allocate(100, 100, member(1, 7, 20, 100, true), member(2, 7, 20, 0, true));
        share(two.get(1L), 60, 6);
        share(two.get(2L), 40, 4); // active buffer gets the level portion
        two = allocate(100, 100, member(1, 7, 20, 50, true), member(2, 7, 20, 50, true));
        share(two.get(1L), 50, 8); // 7.5 bonus rounds up
        share(two.get(2L), 50, 8);
        two = allocate(100, 100, member(1, 7, 10, 100, true), member(2, 7, 30, 0, true));
        share(two.get(1L), 40, 4);
        share(two.get(2L), 60, 6);
        Map<Long, Share> split = allocate(100, 100, member(1, 7, 20, 25, true), member(2, 7, 20, 0, true),
                member(3, 0, 20, 75, true), member(4, 8, 20, 0, true));
        share(split.get(1L), 15, 2);
        share(split.get(2L), 10, 1);
        share(split.get(3L), 75, 0);
        check(!split.containsKey(4L), "Uninvolved party received EXP");
        int[][] percentages = { {0}, {10,15}, {20,25,30}, {30,35,40,45}, {30,35,40,45,50}, {30,35,40,45,50,55} };
        for (int count = 1; count <= 6; count++) {
            for (int hits = 1; hits <= count; hits++) {
                List<Member> members = new ArrayList<>();
                for (int i = 1; i <= count; i++) members.add(member(i, 7, 20, i <= hits ? 100 : 0, true));
                for (Share value : PartyExperience.allocate(600, hits * 100, members).values()) {
                    check(value.bonusPercent == percentages[count - 1][hits - 1], "Bonus table differs");
                }
            }
        }
        List<Member> six = new ArrayList<>();
        for (int i = 1; i <= 6; i++) six.add(member(i, 7, 20, 100, true));
        for (Share value : PartyExperience.allocate(600, 600, six).values()) share(value, 100, 55);
        share(allocate(3, 2, member(1, 0, 1, 1, true)).get(1L), 2, 0); // fractional pool kept until share rounding
        share(allocate(15, 2, member(1, 7, 1, 1, true), member(2, 7, 1, 1, true)).get(1L), 8, 1);
        share(allocate(1, 2, member(1, 7, 1, 1, true), member(2, 7, 1, 1, true)).get(1L), 1, 1);
        share(allocate(1, 100, member(1, 0, 1, 1, true)).get(1L), 1, 0);
        Map<Long, Share> inactive = allocate(100, 100, member(1, 7, 20, 40, true), member(2, 7, 20, 60, false));
        check(inactive.size() == 1, "Inactive member received EXP");
        share(inactive.get(1L), 88, 0); // inactive damage remains in the pool, but not eligible levels/attacker count
        share(allocate(100, 100, member(1, 7, 20, 0, true), member(2, 7, 20, 100, false)).get(1L), 80, 0);
        check(allocate(100, 100, member(1, 7, 20, 100, false)).isEmpty(), "No eligible recipients");
        long huge = Long.MAX_VALUE / 2;
        share(allocate(huge, Long.MAX_VALUE, member(1, 0, 200, Long.MAX_VALUE, true)).get(1L), huge, 0);
    }

    private static void activity() {
        long now = 50000000000L;
        check(PartyExperience.isActive(now, now), "Current activity");
        check(PartyExperience.isActive(now - PartyExperience.ACTIVITY_WINDOW_NANOS, now), "Ten-second boundary");
        check(!PartyExperience.isActive(now - PartyExperience.ACTIVITY_WINDOW_NANOS - 1, now), "Expired activity");
        check(!PartyExperience.isActive(PartyExperience.NO_ACTIVITY, now), "New character must act first");
        check(!PartyExperience.isActive(now + 1, now), "Future activity");
    }

    private static MapleMonster monster() throws Exception {
        return (MapleMonster) Reflect.make("server.life.MapleMonster", Reflect.t(long.class, SpawnPoint.class,
                MapleMonsterStats.class, int.class, int.class, int.class, int.class), 900L, null,
                new MapleMonsterStats(100100, 10, 100, 0, 100, 0, false, "", 0, 0, false), 0, 0, 0, 0);
    }

    @SuppressWarnings("unchecked")
    private static void monsterAccounting() throws Exception {
        MapleMonster mob = monster();
        check(mob.damage(1, 7, 30) == 30, "First counted hit");
        check(mob.damage(2, 7, 20) == 20, "Second counted hit");
        MonsterSnapshot preview = new MonsterSnapshot(mob, 1, 8, 50);
        check(preview.attackers.size() == 2 && mob.getHp() == 50, "Party-at-hit and uncommitted HP");
        check(preview.attackers.get(0).damage.get(1L) == 30 && preview.attackers.get(0).damage.get(2L) == 20,
                "Party damage accounting");
        check(mob.damage(1, 8, Long.MAX_VALUE) == 50, "Overkill must be capped");
        check(mob.damage(1, 8, 100) == 0, "Dead monster cannot accrue damage");
        check(preview.attackers.get(1).damage.get(1L) == 50, "Snapshot changed after damage");

        MapleMap map = new MapleMap(100000000L, 0, null);
        MapleCharacter chr = character(1, map);
        addMember(map, chr);
        MapleMonster live = monster();
        ((Map<Long, MapleMonster>) Reflect.field(map, "monsters")).put(900L, live);
        map.damageMonster(1, 900, 30, null);
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                map.damageMonster(1, 900, 1000, snapshot -> {
                    check(snapshot.attackers.get(0).damage.get(1L) == 100, "Final hit counted once on retry");
                    throw new SQLException("Reward failed");
                });
                throw new AssertionError("Reward failure was swallowed");
            } catch (SQLException expected) {
                check(live.getHp() == 70 && live.getAttackers(0, 0, 0).get(0).damage.get(1L) == 30,
                        "Failed reward mutated monster HP/damage");
            }
        }
    }

    private static MapleCharacter character(long id, MapleMap map) throws Exception {
        MapleCharacter chr = new MapleCharacter(null, (CharacterStore.Stored) PacketCases.stored(id));
        chr.setMap(map);
        return chr;
    }

    @SuppressWarnings("unchecked")
    private static void addMember(MapleMap map, MapleCharacter chr) throws Exception {
        MapleMap.LifeListener listener = new MapleMap.LifeListener() {
            public void spawn(MonsterSnapshot monster) { }
            public void remove(MonsterSnapshot monster, long killer) { }
            public void controller(MonsterSnapshot monster, boolean owns) { }
        };
        Object member = Reflect.make("server.maps.MapleMap$Membership", Reflect.t(long.class, MapleCharacter.class,
                MapleMap.LifeListener.class), chr.getId(), chr, listener);
        ((Map<Long, Object>) Reflect.field(map, "members")).put(chr.getId(), member);
    }

    @SuppressWarnings("unchecked")
    private static void mapEligibility() throws Exception {
        MapleMap map = new MapleMap(100000000L, 0, null);
        MapleMap otherChannel = new MapleMap(100000000L, 1, null);
        MapleMap otherMap = new MapleMap(200000000L, 0, null);
        long now = 50000000000L;
        Field activity = MapleCharacter.class.getDeclaredField("expActivityNanos");
        activity.setAccessible(true);
        Field registry = MapleParty.class.getDeclaredField("PARTIES");
        registry.setAccessible(true);
        Map<Long, MapleParty> parties = (Map<Long, MapleParty>) registry.get(null);
        MapleParty party = (MapleParty) Reflect.make("net.server.world.MapleParty", Reflect.t(int.class, MapleParty.Options.class,
                CharacterStore.Stored.class), 7, new MapleParty.Options("EXP test", 0, 0), PacketCases.stored(1));
        MapleCharacter stale = null;
        try {
            for (long id = 1; id <= 7; id++) {
                MapleCharacter chr = character(id, id == 5 ? otherMap : id == 6 ? otherChannel : map);
                activity.setLong(chr, id == 3 ? now - PartyExperience.ACTIVITY_WINDOW_NANOS - 1
                        : id == 7 ? PartyExperience.NO_ACTIVITY : now);
                addMember(map, chr);
                if (id != 4) parties.put(id, party); // unrelated solo player is not eligible for this party's pool
                if (id == 3) stale = chr;
            }
            Method plan = MapleMap.class.getDeclaredMethod("experienceShares", MonsterSnapshot.class, long.class);
            plan.setAccessible(true);
            MonsterSnapshot killed = new MonsterSnapshot(monster(), 1, 7, 100);
            Map<Long, Long> shares = (Map<Long, Long>) plan.invoke(map, killed, now);
            check(shares.size() == 2 && shares.get(1L) == 66 && shares.get(2L) == 44,
                    "Map/channel/activity/party filtering or zero-damage buffer share");
            activity.setLong(stale, now - PartyExperience.ACTIVITY_WINDOW_NANOS);
            shares = (Map<Long, Long>) plan.invoke(map, killed, now);
            check(shares.size() == 3 && shares.get(1L) == 56 && shares.get(2L) == 32 && shares.get(3L) == 32,
                    "Active member at exactly ten seconds excluded");
        } finally {
            for (long id = 1; id <= 7; id++) parties.remove(id);
        }
    }

    private static FakeJdbc rewardDatabase() {
        return new FakeJdbc().rows("SELECT c.level", new Object[] { 50L })
                .rows("SELECT level,exp", new Object[] { 50L, 0L })
                .rows("SELECT ch.`str`", new Object[] { 4L, 4L, 4L, 4L, 50L, 0L, 50L, 50L, 0L, 0L, 0L, 50L, 0L, 0L, 50L, 50L, 0L })
                .updates("UPDATE characters SET level=?,exp=?", 1);
    }

    private static void transactions() throws Exception {
        ServerConstants.load();
        String oldUrl = ServerConstants.DB_URL;
        int oldRate = ServerConstants.EXP_RATE;
        FakeJdbc[] current = { rewardDatabase() };
        Driver driver = new Driver() {
            public boolean acceptsURL(String url) { return "jdbc:party-exp-test".equals(url); }
            public Connection connect(String url, Properties properties) { return acceptsURL(url) ? current[0].connection() : null; }
            public DriverPropertyInfo[] getPropertyInfo(String url, Properties properties) { return new DriverPropertyInfo[0]; }
            public int getMajorVersion() { return 1; }
            public int getMinorVersion() { return 0; }
            public boolean jdbcCompliant() { return false; }
            public Logger getParentLogger() { return Logger.getLogger("party-exp-test"); }
        };
        DriverManager.registerDriver(driver);
        try {
            ServerConstants.DB_URL = "jdbc:party-exp-test";
            ServerConstants.EXP_RATE = 2;
            Map<Long, Long> shares = new LinkedHashMap<>();
            shares.put(2L, 44L);
            shares.put(1L, 66L); // deliberately reversed; row locking must be in ID order
            Map<Long, MapleMonster.ExpReward> rewards = MapleMonster.giveExpToParty(100100, shares);
            check(new ArrayList<>(rewards.keySet()).equals(Arrays.asList(1L, 2L)), "Reward lock order");
            check(rewards.get(1L).experience == 132 && rewards.get(2L).experience == 88, "EXP rate applied once after formula");
            check(Collections.frequency(current[0].log, "COMMIT") == 1 && !current[0].log.contains("ROLLBACK"), "One commit for the whole kill");
            DatabaseConnection.closePool();
            current[0] = rewardDatabase().rowsFor("SELECT c.level", 2L);
            try {
                MapleMonster.giveExpToParty(100100, shares);
                throw new AssertionError("Missing second recipient was accepted");
            } catch (SQLException expected) {
                check(current[0].log.contains("ROLLBACK") && !current[0].log.contains("COMMIT"), "Partial party reward committed");
                check(current[0].log.stream().anyMatch(line -> line.startsWith("UPDATE ")), "Failure must occur after first recipient's update");
            }
        } finally {
            DatabaseConnection.closePool();
            ServerConstants.DB_URL = oldUrl;
            ServerConstants.EXP_RATE = oldRate;
            DriverManager.deregisterDriver(driver);
        }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
