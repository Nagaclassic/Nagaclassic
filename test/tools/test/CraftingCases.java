// Credits: NagasakiGG
package tools.test;

import static tools.test.Reflect.t;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Crafting: recipe keys from the fixture CraftRecipe.img, the client's level/EXP rules, the result packet,
 * and one craft through server.Crafting against the JDBC fixture.
 */
final class CraftingCases {

    private static final String FACTORY = "server.CraftingFactory";
    private static final String STACKS = "SELECT inventoryitemid,inventorytype";

    private CraftingCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("crafting.recipes", () -> WzCases.withFixtures(CraftingCases::recipes));
        c.put("crafting.levels", CraftingCases::levels);
        c.put("crafting.result.started", () -> Reflect.bytes("tools.packets.CraftingPackets", "result", t(int.class, int.class), 4, 0));
        c.put("crafting.result.completed", () -> Reflect.bytes("tools.packets.CraftingPackets", "result", t(int.class, int.class), 7, 0));
        c.put("crafting.result.failed", () -> Reflect.bytes("tools.packets.CraftingPackets", "result", t(int.class, int.class), 7, 1));
        c.put("crafting.result.reset", () -> Reflect.bytes("tools.packets.CraftingPackets", "result", t(int.class, int.class), 5, 0));
        // Fixture recipe 1000: 5x 2010000 + 100 meso -> 2000000, 3 crafting EXP, Smithing level 1.
        c.put("crafting.craft", () -> WzCases.withFixtures(() -> craft(new FakeJdbc()
                .rows("SELECT skilllevel FROM skills", new Object[] { (long) (1 << 24) })
                .rows("COALESCE(SUM(quantity)", new Object[] { 5L })
                .rows("SELECT meso FROM characters", new Object[] { 500L })
                .rows("SELECT id FROM characters", new Object[] { 42L })
                .rows(STACKS, new Object[] { 7L, 2L, 1L, 2010000L, 5L })
                .updates("DELETE FROM inventoryitems", 1).updates("UPDATE characters SET meso", 1)
                .updates("INSERT INTO inventoryitems", 1).updates("INSERT INTO skills", 1))));
        c.put("crafting.craftNotLearned", () -> WzCases.withFixtures(() -> craft(new FakeJdbc())));
        c.put("crafting.kits", CraftingCases::kits);
    }

    private static byte[] recipes() throws Exception {
        StringBuilder out = new StringBuilder();
        Map<?, ?> recipes = (Map<?, ?>) Reflect.call(FACTORY, "getRecipes", t());
        for (Object key : new java.util.TreeSet<>(recipes.keySet())) {
            Object recipe = recipes.get(key);
            out.append(key).append(' ').append(LoaderCases.fields(recipe).replaceAll("ingredients=\\[[^\\]]*\\]", "")).append('\n');
            for (Object part : (List<?>) recipe.getClass().getField("ingredients").get(recipe)) {
                out.append("  ").append(LoaderCases.fields(part)).append('\n');
            }
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] levels() throws Exception {
        StringBuilder out = new StringBuilder("expToNext:");
        for (int level = 1; level <= 9; level++) {
            out.append(' ').append(Reflect.call(FACTORY, "expToNext", t(int.class), level));
        }
        out.append("\nmaxLevel:");
        for (int level : new int[] { 9, 10, 14, 15, 39, 40, 44, 45, 200 }) {
            out.append(' ').append(level).append('=').append(Reflect.call(FACTORY, "maxLevel", t(int.class), level));
        }
        out.append('\n');
        int[][] steps = { { 0, 1, 10 }, { 1 << 24, 49, 10 }, { 1 << 24, 50, 10 }, { 1 << 24, 400, 10 }, { 2 << 24 | 100, 400, 15 }, { 2 << 24 | 100, 4000, 40 }, { 8 << 24, 5000, 44 }, { 8 << 24, 5000, 45 }, { 9 << 24, 100, 200 } };
        for (int[] step : steps) {
            int value = (int) Reflect.call(FACTORY, "addExp", t(int.class, int.class, int.class), step[0], step[1], step[2]);
            out.append("addExp(").append(step[0] >>> 24).append('/').append(step[0] & 0xffffff).append(" +").append(step[1]).append(" lv").append(step[2])
               .append(") = ").append(value >>> 24).append('/').append(value & 0xffffff).append('\n');
        }
        out.append("profession(92030000)=").append(Reflect.call(FACTORY, "profession", t(int.class), 92030000))
           .append(" profession(92030001)=").append(Reflect.call(FACTORY, "profession", t(int.class), 92030001))
           .append(" skill(5)=").append(Reflect.call(FACTORY, "professionSkill", t(int.class), 5)).append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Profession kits: item -> profession, and the crafting EXP percent while a kit runs (MapleCharacter). */
    private static byte[] kits() throws Exception {
        StringBuilder out = new StringBuilder();
        for (int item = 2002004; item <= 2002011; item++) {
            out.append(item).append("->").append(Reflect.call(FACTORY, "kitProfession", t(int.class), item)).append(' ');
        }
        client.MapleClient client = new client.MapleClient((body, reason) -> { }, message -> { }, 0, 0, 0);
        client.MapleCharacter player = new client.MapleCharacter(client, (client.CharacterStore.Stored) PacketCases.stored(42L));
        long now = 1_000_000L;
        player.useCraftingKit(2, now);
        out.append("\ntailoring now=").append(player.craftingExpPercent(2, now)).append(" smithing now=").append(player.craftingExpPercent(0, now))
           .append(" tailoring after 15 min=").append(player.craftingExpPercent(2, now + 15 * 60 * 1000L)).append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] craft(FakeJdbc db) throws Exception {
        Object recipe = Reflect.call(FACTORY, "getRecipe", t(int.class), 1000);
        Connection connection = db.connection();
        StringBuilder out = new StringBuilder();
        try {
            Object result = Reflect.call("server.Crafting", "craft",
                    t(Connection.class, Reflect.type("client.CharacterStore$Stored"), Reflect.type(FACTORY + "$Recipe"), boolean.class),
                    connection, PacketCases.stored(42L), recipe, false);
            db.log.forEach(line -> out.append(line).append('\n'));
            out.append("result=").append(LoaderCases.fields(result)).append('\n');
        } catch (Exception failure) {
            db.log.forEach(line -> out.append(line).append('\n'));
            out.append("refused=").append(failure.getClass().getSimpleName()).append(' ').append(failure.getMessage()).append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }
}
