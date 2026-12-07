// Credits: NagasakiGG
package tools.test;

import static tools.test.Reflect.t;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Stackable items (USE/SETUP/ETC): ItemStore against the JDBC fixture, the INVENTORY_CHANGED packet built
 * from its changes, and a quest completion with an item reward.
 */
final class ItemCases {

    private static final String STORE = "client.inventory.ItemStore";
    private static final String STACKS = "SELECT inventoryitemid,inventorytype";

    /** CLOSE_RANGE_ATTACK with Super Dragon Roar 8001001 level 1, captured 2026-11-25 (two targets, one hit each). */
    static final String DRAGON_ROAR = "e1000002e9157a000100af234d42acbcf8a501240000009857f0e301020000006bd9782ea2038b0100000000a2038b010000"
            + "00000000000000000000000000000000000000000000000000000000000000000000170055736572204d656c656520536b69"
            + "6c6c2053797374656dee02000000000000000000000000000000020000000000000000000000120040000200000001000030"
            + "090000000000000101000776028b0176028b0176027e01ee0200000000000001000002000000000000016402710189028b01"
            + "000000007e6c3c6600000000020000000000d5c057820100000092e9bc270000150040000200000001000031080000000000"
            + "000100060760028b0160028b0161027e01480300000000000001000002000000000000014f02720173028b01000000007e6c"
            + "3c6600000000020000000000d5c057820100000092e9bc27000080e8da8f0100000000ffffffff";

    private ItemCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("item.store.addTopUpAndNewSlot", () -> add(4000000, 3, 200, new FakeJdbc()
                .rows("SELECT id FROM characters", new Object[] { 42L })
                .rows(STACKS, new Object[] { 7L, 4L, 1L, 4000000L, 199L }, new Object[] { 8L, 4L, 2L, 4031000L, 1L })
                .updates("UPDATE inventoryitems SET quantity", 1).updates("INSERT INTO inventoryitems", 1)));
        c.put("item.store.addFull", () -> add(4031000, 1, 1, full()));
        c.put("item.store.remove", () -> remove(4031000, 1, new FakeJdbc()
                .rows("SELECT id FROM characters", new Object[] { 42L })
                .rows(STACKS, new Object[] { 9L, 4L, 3L, 4031000L, 1L })
                .updates("DELETE FROM inventoryitems", 1)));
        c.put("item.store.removePartial", () -> remove(4000000, 3, new FakeJdbc()
                .rows("SELECT id FROM characters", new Object[] { 42L })
                .rows(STACKS, new Object[] { 7L, 4L, 1L, 4000000L, 2L }, new Object[] { 10L, 4L, 5L, 4000000L, 4L })
                .updates("DELETE FROM inventoryitems", 1).updates("UPDATE inventoryitems SET quantity", 1)));
        c.put("item.store.removeMissing", () -> remove(4000000, 3, new FakeJdbc()
                .rows("SELECT id FROM characters", new Object[] { 42L })
                .rows(STACKS, new Object[] { 7L, 4L, 1L, 4000000L, 2L })));
        // ITEM_MOVE inside the ETC tab: move to an empty slot, swap with another item, merge, partial merge.
        c.put("item.store.moveToEmpty", () -> moveStack(1, 5, 200, new FakeJdbc()
                .rows("SELECT id FROM characters", new Object[] { 42L })
                .rows(STACKS, new Object[] { 7L, 4L, 1L, 4000000L, 3L })
                .updates("UPDATE inventoryitems SET position", 1)));
        c.put("item.store.moveSwap", () -> moveStack(1, 2, 200, new FakeJdbc()
                .rows("SELECT id FROM characters", new Object[] { 42L })
                .rows(STACKS, new Object[] { 7L, 4L, 1L, 4000000L, 3L }, new Object[] { 8L, 4L, 2L, 4031000L, 1L })
                .updates("UPDATE inventoryitems SET position", 1)));
        c.put("item.store.moveMerge", () -> moveStack(1, 2, 200, new FakeJdbc()
                .rows("SELECT id FROM characters", new Object[] { 42L })
                .rows(STACKS, new Object[] { 7L, 4L, 1L, 4000000L, 3L }, new Object[] { 8L, 4L, 2L, 4000000L, 10L })
                .updates("UPDATE inventoryitems SET quantity", 1).updates("DELETE FROM inventoryitems", 1)));
        c.put("item.store.moveMergePartial", () -> moveStack(1, 2, 12, new FakeJdbc()
                .rows("SELECT id FROM characters", new Object[] { 42L })
                .rows(STACKS, new Object[] { 7L, 4L, 1L, 4000000L, 3L }, new Object[] { 8L, 4L, 2L, 4000000L, 10L })
                .updates("UPDATE inventoryitems SET quantity", 1)));
        c.put("item.store.moveEmptySource", () -> moveStack(3, 2, 200, new FakeJdbc()
                .rows("SELECT id FROM characters", new Object[] { 42L })
                .rows(STACKS, new Object[] { 7L, 4L, 1L, 4000000L, 3L })));
        c.put("drop.enter.player", () -> {
            Object item = Reflect.make("server.maps.MapleMapItem",
                    t(long.class, int.class, int.class, long.class, int.class, int.class, int.class, int.class, long.class, int.class, int.class, long.class),
                    0x400125L, 4000000, 2, 42L, 2, 0, 30, 150, 0x10L, 30, 150, 1700000000000L);
            return Reflect.bytes("tools.packets.DropPackets", "enter", t(Reflect.type("server.maps.MapleMapItem"), int.class), item, 1);
        });
        // Temporary stats: Sword Booster (standard), Haste (indie, movement), a
        // speed potion (standard, movement), and the reset of Haste.
        c.put("skill.cooldown", () -> Reflect.bytes("tools.packets.BuffPackets", "skillCooldown", t(int.class, int.class), 1001, 120));
        // Duration 0: a toggle. Dark Sight carries its two extra values.
        c.put("buff.give.magicGuard", () -> buff(2001000, 0, "MAGIC_GUARD", 30));
        c.put("buff.give.darkSight", () -> buff(4001001, 0, "DARK_SIGHT", 1));
        c.put("buff.give.soulArrow", () -> buff(3101003, 60000, "SOUL_ARROW", 100));
        c.put("buff.give.recovery", () -> buff(1001, 30000, "REGEN", 4));
        c.put("buff.give.booster", () -> buff(1101002, 300000, "BOOSTER", -2));
        c.put("buff.give.hasteIndie", () -> buff(4101001, 300000, "INDIE_SPEED", 30, "INDIE_JUMP", 10));
        c.put("buff.give.speedPotion", () -> buff(-2002004, 600000, "SPEED", 8));
        c.put("buff.give.rage", () -> buff(1101004, 300000, "INDIE_PAD", 40, "INDIE_PDD", -40));
        c.put("buff.foreign.haste", () -> foreignBuff(4101001, 300000, "INDIE_SPEED", 30, "INDIE_JUMP", 10));
        c.put("buff.foreign.speedPotion", () -> foreignBuff(-2002004, 600000, "SPEED", 8));
        c.put("buff.foreign.booster", () -> foreignBuff(1101002, 300000, "BOOSTER", -2));
        c.put("buff.foreign.cancel", () -> {
            Class<?> type = Reflect.type("client.TemporaryStat");
            java.util.Set<Object> stats = new java.util.HashSet<>();
            stats.add(enumValue(type, "SPEED"));
            return Reflect.bytes("tools.packets.BuffPackets", "cancelForeignBuff", t(long.class, java.util.Set.class), 42L, stats);
        });
        c.put("buff.cancel.haste", () -> {
            Class<?> type = Reflect.type("client.TemporaryStat");
            java.util.Set<Object> stats = new java.util.HashSet<>();
            stats.add(enumValue(type, "INDIE_SPEED"));
            stats.add(enumValue(type, "INDIE_JUMP"));
            return Reflect.bytes("tools.packets.BuffPackets", "cancelBuff", t(java.util.Set.class, java.util.Collection.class), stats, java.util.Collections.emptyList());
        });
        // Iron Will ends while Magic Armor's INDIE_PDD entry stays (60 s of 300 s passed): the reset carries it.
        c.put("buff.cancel.indieShared", () -> tools.packets.BuffPackets.cancelBuff(java.util.EnumSet.of(client.TemporaryStat.INDIE_PDD),
                indie(2001001, 60000, 300000, "INDIE_PDD", 20)));
        c.put("buff.cancel.ironWill", () -> tools.packets.BuffPackets.cancelBuff(java.util.EnumSet.of(client.TemporaryStat.INDIE_PDD), java.util.Collections.emptyList()));
        c.put("buff.cancel.booster", () -> tools.packets.BuffPackets.cancelBuff(java.util.EnumSet.of(client.TemporaryStat.BOOSTER), java.util.Collections.emptyList()));
        c.put("buff.cancel.darkSight", () -> tools.packets.BuffPackets.cancelBuff(java.util.EnumSet.of(client.TemporaryStat.DARK_SIGHT), java.util.Collections.emptyList()));
        c.put("buff.foreign.cancelHaste", () -> tools.packets.BuffPackets.cancelForeignBuff(42L,
                java.util.EnumSet.of(client.TemporaryStat.INDIE_SPEED, client.TemporaryStat.INDIE_JUMP)));
        // ITEM_PICKUP (18.11 0x032A) as captured on 2026-11-24 for the Sentinel quest drop 0x0040000A.
        c.put("pickup.request.objectId", () -> {
            byte[] packet = tools.PacketIO.unhex("2a030017f6a829000000005b015f000a004000d65ed95b01e20a1800e20a180023000000");
            tools.data.input.SeekableLittleEndianAccessor slea = Reflect.slea(packet);
            long length = slea.available();
            Object request = Reflect.call("net.server.channel.handlers.ItemPickupHandler$Request", "read", t(tools.data.input.SeekableLittleEndianAccessor.class), slea);
            Object id = Reflect.field(request, "objectId");
            return ("bodyLength=" + length + " objectId=0x" + Long.toHexString((Long) id) + "\n").getBytes(StandardCharsets.UTF_8);
        });
        // CLOSE_RANGE_ATTACK with Super Dragon Roar 8001001 level 1 (captured 2026-11-25): skill, level byte,
        // targets, and the optional attack context set by the skill.
        c.put("attack.skill.dragonRoar", () -> {
            byte[] packet = tools.PacketIO.unhex(DRAGON_ROAR);
            Object attack = Reflect.call("net.server.channel.handlers.AbstractDealDamageHandler", "parseDamage", t(tools.data.input.SeekableLittleEndianAccessor.class, boolean.class), Reflect.slea(packet), false);
            StringBuilder out = new StringBuilder();
            out.append("skill=").append(attack.getClass().getField("skillId").get(attack))
               .append(" level=").append(attack.getClass().getField("skillLevel").get(attack));
            for (Object target : (List<?>) attack.getClass().getField("targets").get(attack)) {
                out.append(" target=0x").append(Long.toHexString((Long) target.getClass().getField("objectId").get(target)))
                   .append(':').append(java.util.Arrays.toString((long[]) target.getClass().getField("damage").get(target)));
            }
            return out.append('\n').toString().getBytes(StandardCharsets.UTF_8);
        });
        // SPECIAL_MOVE as captured: Blunt Weapon Booster 1201003 level 20 (2026-11-24), GM's Haste 8001000 level 1 (2026-11-25).
        c.put("skill.use.header", () -> {
            StringBuilder out = new StringBuilder();
            for (String hex : new String[] {
                    "3e016b531200140000007969622968fc6caff83cdab1000000000000000000000000006000d7000080e8da8f0100000000ffffffff",
                    "3e01e8157a0001000000e3e8782e1acb8c086ddc29df00000000008000000000000000a2038b010080e8da8f0100000000ffffffff" }) {
                Object use = Reflect.call("net.server.channel.handlers.SpecialMoveHandler", "parseSkillUse", t(tools.data.input.SeekableLittleEndianAccessor.class), Reflect.slea(tools.PacketIO.unhex(hex)));
                out.append("skill=").append(use.getClass().getField("skillId").get(use)).append(" level=").append(use.getClass().getField("level").get(use)).append(';');
            }
            return out.toString().getBytes(StandardCharsets.UTF_8);
        });
        c.put("drop.enter.fall", () -> dropEnter(1));
        c.put("drop.enter.existing", () -> dropEnter(2));
        c.put("drop.leave.expired", () -> Reflect.bytes("tools.packets.DropPackets", "leave", t(long.class, int.class, long.class), 0x400123L, 0, 0L));
        c.put("drop.leave.pickedUp", () -> Reflect.bytes("tools.packets.DropPackets", "leave", t(long.class, int.class, long.class), 0x400123L, 2, 42L));
        c.put("item.characterData.stacks", () -> WzCases.withFixtures(() -> characterData(false, 0)));
        c.put("item.characterData.stacksAndRogerApple", () -> WzCases.withFixtures(() -> characterData(true, 0)));
        c.put("potion.recoveryStat", () -> Reflect.bytes("tools.packets.StatPackets", "recovery", t(Reflect.type("client.GameRuntimeStore$Snapshot")), PacketCases.snapshot(0, 300, 400, 50, 60)));
        c.put("potion.recoveryFixture", () -> WzCases.withFixtures(ItemCases::recovery));
        c.put("potion.removeFromSlot", () -> removeFromSlot(2000000, new FakeJdbc()
                .rows("SELECT id FROM characters", new Object[] { 42L })
                .rows(STACKS, new Object[] { 7L, 2L, 3L, 2000000L, 5L })
                .updates("UPDATE inventoryitems SET quantity", 1)));
        c.put("potion.removeFromSlotWrongItem", () -> removeFromSlot(2000001, new FakeJdbc()
                .rows("SELECT id FROM characters", new Object[] { 42L })
                .rows(STACKS, new Object[] { 7L, 2L, 3L, 2000000L, 5L })));
        c.put("meso.characterData", () -> WzCases.withFixtures(() -> characterData(false, 123456)));
        c.put("equipment.added", () -> WzCases.withFixtures(() -> Reflect.bytes("tools.packets.InventoryPackets", "equipmentAdded", t(int.class, int.class), 3, 1040002)));
        c.put("message.itemGained", () -> Reflect.bytes("tools.packets.StatPackets", "itemGained", t(int.class, int.class), 4000000, 3));
        c.put("message.itemLost", () -> Reflect.bytes("tools.packets.StatPackets", "itemGained", t(int.class, int.class), 4031000, -1));
        c.put("message.mesoGained", () -> Reflect.bytes("tools.packets.StatPackets", "mesoGained", t(long.class), 50L));
        c.put("message.mesoReward", () -> Reflect.bytes("tools.packets.StatPackets", "mesoReward", t(long.class), 1000L));
        c.put("meso.stat", () -> Reflect.bytes("tools.packets.StatPackets", "meso", t(long.class, boolean.class), 2147483647L, true));
        c.put("meso.drop.enter.fall", () -> mesoDrop(1));
        c.put("meso.drop.enter.existing", () -> mesoDrop(2));
        c.put("meso.gain", () -> gainMeso(50, new FakeJdbc().rows("SELECT meso FROM characters", new Object[] { 100L }).updates("UPDATE characters SET meso", 1)));
        c.put("meso.costTooHigh", () -> gainMeso(-150, new FakeJdbc().rows("SELECT meso FROM characters", new Object[] { 100L })));
        c.put("meso.overflow", () -> gainMeso(1, new FakeJdbc().rows("SELECT meso FROM characters", new Object[] { 2147483647L })));
        // Fixture quest 1000 completion: needs 4000000 x5 and 3 kills of 100100, gives 20 EXP and 2000000 x3.
        c.put("quest.db.completeItemReward", () -> WzCases.withFixtures(() -> completeQuest(new FakeJdbc()
                .rows("SELECT queststatusid FROM queststatus", new Object[] { 5L })
                .rows("SELECT progress FROM questprogress", new Object[] { "3" })
                .rows("COALESCE(SUM(quantity)", new Object[] { 5L })
                .rows("SELECT level,exp FROM characters", new Object[] { 10L, 0L })
                .rows("SELECT id FROM characters", new Object[] { 42L })
                .rows(STACKS, new Object[] { 7L, 4L, 1L, 4000000L, 5L })
                .rows("SELECT quest, CASE", new Object[] { 1000L, 1700000000000L, 5L })
                .updates("UPDATE queststatus SET status=2", 1).updates("UPDATE characters", 1)
                .updates("INSERT INTO inventoryitems", 1))));
    }

    /** Sentinel quest drop: 4000000 x1 for character 42, quest 1005, falling from monster 0x400100 at (-120, 200). */
    private static byte[] dropEnter(int enterType) throws Exception {
        Object item = Reflect.make("server.maps.MapleMapItem",
                t(long.class, int.class, int.class, long.class, int.class, int.class, int.class, int.class, long.class, int.class, int.class, long.class),
                0x400123L, 4000000, 1, 42L, 0, 1005, -95, 200, 0x400100L, -120, 200, 1700000000000L);
        return Reflect.bytes("tools.packets.DropPackets", "enter", t(Reflect.type("server.maps.MapleMapItem"), int.class), item, enterType);
    }

    /** Meso drop of 50 from monster 0x400100 for character 42 (isMoney: amount instead of item, no expiry). */
    private static byte[] mesoDrop(int enterType) throws Exception {
        Object item = Reflect.make("server.maps.MapleMapItem",
                t(long.class, int.class, int.class, long.class, int.class, int.class, int.class, int.class, long.class, int.class, int.class, long.class),
                0x400124L, 0, 50, 42L, 0, 0, -70, 200, 0x400100L, -120, 200, 1700000000000L);
        return Reflect.bytes("tools.packets.DropPackets", "enter", t(Reflect.type("server.maps.MapleMapItem"), int.class), item, enterType);
    }

    /** Fixture 2000000 (spec hp 50) and 2010000 (spec hp 30, time 0): instant HP recovery only. */
    private static byte[] recovery() throws Exception {
        Object provider = Reflect.call("server.MapleItemInformationProvider", "getInstance", t());
        StringBuilder out = new StringBuilder();
        for (int itemId : new int[] { 2000000, 2010000 }) {
            Object recovery = provider.getClass().getMethod("getRecovery", int.class).invoke(provider, itemId);
            out.append(itemId).append(' ').append(LoaderCases.fields(recovery)).append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] removeFromSlot(int itemId, FakeJdbc db) throws Exception {
        Class<?> type = Reflect.type("client.inventory.MapleInventoryType");
        Object change = Reflect.call(STORE, "removeFromSlot", t(Connection.class, long.class, type, int.class, int.class, int.class),
                db.connection(), 42L, enumValue(type, "USE"), 3, itemId, 1);
        StringBuilder out = new StringBuilder();
        log(db, out);
        out.append("change=").append(change).append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] gainMeso(long gain, FakeJdbc db) throws Exception {
        Object total = Reflect.call("client.GameRuntimeStore", "gainMeso", t(Connection.class, long.class, long.class), db.connection(), 42L, gain);
        StringBuilder out = new StringBuilder();
        log(db, out);
        out.append("result=").append(total).append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** CharacterData with USE (Roger apple + 2000000), SETUP and ETC stacks: masks 3/4/5, lists, counts. */
    private static byte[] characterData(boolean rogerApple, long meso) throws Exception {
        Object stored = PacketCases.stored(42L);
        byte[] record = (byte[]) stored.getClass().getMethod("record").invoke(stored);
        Class<?> stack = Reflect.type(STORE + "$Stack");
        Class<?> type = Reflect.type("client.inventory.MapleInventoryType");
        Class<?>[] shape = t(long.class, type, int.class, int.class, int.class);
        List<Object> stacks = new java.util.ArrayList<>();
        stacks.add(Reflect.make(STORE + "$Stack", shape, 1L, enumValue(type, "USE"), 2, 2000000, 3));
        stacks.add(Reflect.make(STORE + "$Stack", shape, 2L, enumValue(type, "SETUP"), 1, 3010000, 1));
        stacks.add(Reflect.make(STORE + "$Stack", shape, 3L, enumValue(type, "ETC"), 1, 4031000, 1));
        stacks.add(Reflect.make(STORE + "$Stack", shape, 4L, enumValue(type, "ETC"), 4, 4000000, 7));
        return (byte[]) Reflect.call("tools.packets.FieldEntryPackets", "fullData",
                t(byte[].class, Map.class, List.class, int.class, Map.class, List.class, boolean.class, List.class, long.class, Map.class, Map.class),
                record, new java.util.TreeMap<Integer, Integer>(), new java.util.ArrayList<>(), 24, new java.util.TreeMap<Integer, Integer>(),
                new java.util.ArrayList<>(), rogerApple, stacks, meso, java.util.Collections.emptyMap(), java.util.Collections.emptyMap());
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static Object enumValue(Class<?> type, String name) {
        return Enum.valueOf((Class) type, name);
    }

    private static FakeJdbc full() {
        Object[][] rows = new Object[24][];
        for (int slot = 1; slot <= 24; slot++) {
            rows[slot - 1] = new Object[] { (long) slot, 4L, (long) slot, 4000000L, 200L };
        }
        return new FakeJdbc().rows("SELECT id FROM characters", new Object[] { 42L }).rows(STACKS, rows);
    }

    private static Object rules(int slotMax) {
        Class<?> type = Reflect.type(STORE + "$Rules");
        return Proxy.newProxyInstance(ItemCases.class.getClassLoader(), new Class<?>[] { type },
                (proxy, method, args) -> method.getName().equals("slotMax") ? (Object) slotMax : (Object) false);
    }

    private static byte[] add(int itemId, int quantity, int slotMax, FakeJdbc db) throws Exception {
        StringBuilder out = new StringBuilder();
        try {
            Object changes = Reflect.call(STORE, "add", t(Connection.class, long.class, long.class, int.class, int.class, Reflect.type(STORE + "$Rules")),
                    db.connection(), 9L, 42L, itemId, quantity, rules(slotMax));
            log(db, out);
            describe(changes, out);
        } catch (Exception failure) {
            log(db, out);
            out.append("failure=").append(failure.getClass().getSimpleName()).append(' ').append(failure.getMessage()).append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static List<tools.packets.BuffPackets.Indie> indie(int reason, int elapsed, int duration, Object... statValues) {
        List<tools.packets.BuffPackets.Indie> entries = new java.util.ArrayList<>();
        for (int i = 0; i < statValues.length; i += 2) {
            client.TemporaryStat stat = client.TemporaryStat.valueOf((String) statValues[i]);
            if (stat.indie) entries.add(new tools.packets.BuffPackets.Indie(stat, reason, (Integer) statValues[i + 1], elapsed, duration));
        }
        return entries;
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static byte[] buff(int reason, int duration, Object... statValues) throws Exception {
        Class<?> type = Reflect.type("client.TemporaryStat");
        Map stats = new java.util.EnumMap(type);
        for (int i = 0; i < statValues.length; i += 2) {
            stats.put(enumValue(type, (String) statValues[i]), statValues[i + 1]);
        }
        return Reflect.bytes("tools.packets.BuffPackets", "giveBuff", t(Map.class, int.class, int.class, java.util.Collection.class, int.class),
                stats, reason, duration, indie(reason, 0, duration, statValues), 20);
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static byte[] foreignBuff(int reason, int duration, Object... statValues) throws Exception {
        Class<?> type = Reflect.type("client.TemporaryStat");
        Map stats = new java.util.EnumMap(type);
        for (int i = 0; i < statValues.length; i += 2) {
            stats.put(enumValue(type, (String) statValues[i]), statValues[i + 1]);
        }
        return Reflect.bytes("tools.packets.BuffPackets", "giveForeignBuff", t(long.class, Map.class, java.util.Collection.class), 42L, stats, indie(reason, 0, duration, statValues));
    }

    private static byte[] moveStack(int src, int dst, int slotMax, FakeJdbc db) throws Exception {
        Class<?> type = Reflect.type("client.inventory.MapleInventoryType");
        Object changes = Reflect.call(STORE, "moveStack", t(Connection.class, long.class, type, int.class, int.class, Reflect.type(STORE + "$Rules")),
                db.connection(), 42L, enumValue(type, "ETC"), src, dst, rules(slotMax));
        StringBuilder out = new StringBuilder();
        log(db, out);
        if (changes == null) {
            out.append("result=null\n");
        } else {
            describe(changes, out);
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] remove(int itemId, int quantity, FakeJdbc db) throws Exception {
        StringBuilder out = new StringBuilder();
        Object changes = Reflect.call(STORE, "remove", t(Connection.class, long.class, int.class, int.class), db.connection(), 42L, itemId, quantity);
        log(db, out);
        if (changes == null) {
            out.append("result=null\n");
        } else {
            describe(changes, out);
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] completeQuest(FakeJdbc db) throws Exception {
        Object character = PacketCases.stored(42L);
        Object progress = Reflect.call("server.quest.ClassicQuests", "apply",
                t(Connection.class, Reflect.type("client.CharacterStore$Stored"), long.class, long.class, boolean.class, boolean.class, int.class),
                db.connection(), character, 1000L, 2100L, true, false, -1);
        StringBuilder out = new StringBuilder();
        db.log.forEach(line -> out.append(line.replaceAll("\\b1[7-9][0-9]{11}\\b", "<now>")).append('\n'));
        if (progress == null) {
            out.append("result=null\n");
        } else {
            out.append("experience=").append(progress.getClass().getField("experience").get(progress)).append('\n');
            describe(progress.getClass().getField("items").get(progress), out);
            byte[] packet = (byte[]) progress.getClass().getMethod("packet").invoke(progress);
            out.append("quest packet=").append(tools.PacketIO.hex(packet)).append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void log(FakeJdbc db, StringBuilder out) {
        db.log.forEach(line -> out.append(line).append('\n'));
    }

    private static void describe(Object changes, StringBuilder out) throws Exception {
        for (Object change : (List<?>) changes) {
            out.append("change ").append(change).append('\n');
        }
        try {
            byte[] packet = (byte[]) Reflect.call("tools.packets.InventoryPackets", "changes", t(List.class, boolean.class), changes, true);
            out.append("packet=").append(tools.PacketIO.hex(packet)).append('\n');
        } catch (InvocationTargetException failure) {
            throw failure;
        }
    }
}
