// Credits: NagasakiGG
package tools.test;

import client.inventory.Equip;
import client.inventory.Item;
import client.inventory.MapleInventory;
import client.inventory.MapleInventoryType;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Phase 3 object model, recorded as golden text. In-memory only: no database, socket or data/.
 */
final class ModelCases {

    private ModelCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("model.inventory", ModelCases::inventory);
        c.put("model.character", ModelCases::character);
        c.put("model.map.visibility", ModelCases::mapVisibility);
        c.put("model.character.matchesPersistedState", ModelCases::matchesPersistedState);
        c.put("social.buddyChannel.mapping", ModelCases::buddyChannelMapping);
    }

    /** matchesPersistedState only confirms: idempotent, never replaces the record, never throws. */
    private static byte[] matchesPersistedState() throws Exception {
        return WzCases.withFixtures(() -> {
            client.MapleClient client = new client.MapleClient((body, reason) -> { }, message -> { }, 0, 0, 0);
            client.CharacterStore.Stored held = (client.CharacterStore.Stored) PacketCases.stored(42L);
            client.MapleCharacter player = new client.MapleCharacter(client, held);
            Callable<java.sql.Connection>[] source = new Callable[1];
            StringBuilder out = new StringBuilder();
            Class<?> db = tools.DatabaseConnection.class;
            java.lang.reflect.Field poolField = db.getDeclaredField("dataSource");
            java.lang.reflect.Field configField = db.getDeclaredField("cachedConfig");
            poolField.setAccessible(true);
            configField.setAccessible(true);
            Object previousPool = poolField.get(null);
            Object previousConfig = configField.get(null);
            java.lang.reflect.Method keyMethod = db.getDeclaredMethod("configSourceKey");
            keyMethod.setAccessible(true);
            String sourceKey = (String) keyMethod.invoke(null);
            Class<?> resolvedClass = Class.forName("tools.DatabaseConnection$ResolvedConfig");
            java.lang.reflect.Constructor<?> resolvedCtor = resolvedClass.getDeclaredConstructor(
                    String.class, String.class, String.class, String.class, int.class, int.class, long.class, long.class, long.class);
            resolvedCtor.setAccessible(true);
            Object stubConfig = resolvedCtor.newInstance(sourceKey, "jdbc:fake://model", "u", "p", 1, 0, 1000L, 10000L, 30000L);
            com.zaxxer.hikari.HikariDataSource stubPool = new com.zaxxer.hikari.HikariDataSource() {
                @Override
                public java.sql.Connection getConnection() throws java.sql.SQLException {
                    try {
                        return source[0].call();
                    } catch (java.sql.SQLException ex) {
                        throw ex;
                    } catch (Exception ex) {
                        throw new java.sql.SQLException(ex);
                    }
                }

                @Override
                public boolean isClosed() {
                    return false;
                }
            };
            poolField.set(null, stubPool);
            configField.set(null, stubConfig);
            try {
                FakeJdbc sameDb = persistedCharacterDb(42L);
                source[0] = sameDb::connection;
                out.append("in sync, 1st=").append(player.matchesPersistedState()).append('\n');
                out.append("in sync, 2nd=").append(player.matchesPersistedState()).append('\n');
                FakeJdbc driftedDb = persistedCharacterDb(62L);
                source[0] = driftedDb::connection;
                out.append("drifted=").append(player.matchesPersistedState()).append(" record kept=").append(player.getRecord() == held).append('\n');
                FakeJdbc missingDb = new FakeJdbc();
                source[0] = missingDb::connection;
                out.append("missing=").append(player.matchesPersistedState()).append('\n');
                source[0] = () -> {
                    throw new java.sql.SQLException("down");
                };
                out.append("database down=").append(player.matchesPersistedState()).append(" record kept=").append(player.getRecord() == held).append('\n');
            } finally {
                poolField.set(null, previousPool);
                configField.set(null, previousConfig);
            }
            return out.toString().getBytes(StandardCharsets.UTF_8);
        });
    }

    private static FakeJdbc persistedCharacterDb(long id) {
        return new FakeJdbc()
                .rows("FROM characters c WHERE", new Object[] { id, 9L, "Walker", 33, 100000000L, 0, 1, 20000, 30000, false, 0 })
                .rows("FROM characters ch LEFT JOIN", new Object[] { 25, 14, 9, 7, 33, 100, 300, 50, 123456789L, 0, 5, 33, 0, 0, 400, 60, 0 })
                .rows("FROM inventoryitems i LEFT JOIN",
                        new Object[] { 1L, 1040002, 5, -5, 1 },
                        new Object[] { 2L, 1060002, 6, -6, 1 },
                        new Object[] { 3L, 1302000, 11, -11, 1 })
                .rows("FROM inventoryitems l WHERE",
                        new Object[] { 4L, 10000001, 1002186, 1, "", 0L, 0L, 6, 101 });
    }

    /** Channel in a buddy record: the online buddy's channel, -1 when offline or hidden (World PlayerStorage). */
    private static byte[] buddyChannelMapping() throws Exception {
        StringBuilder out = new StringBuilder();
        client.MapleCharacter buddy = player(77L, "buddy", new StringBuilder());
        net.server.channel.ClassicGameSession session = buddy.getClient().getGameSession();
        java.lang.reflect.Field channel = session.getClass().getDeclaredField("channel");
        channel.setAccessible(true);
        channel.setInt(session, 2);
        Object online = SocialCases.contact(77L, "Pal", true, 42L);
        Object offline = SocialCases.contact(78L, "Away", true, 42L);
        Class<?> contact = Reflect.type("client.ClassicBuddyStore$Contact");
        net.server.PlayerStorage storage = net.server.world.World.getInstance(0).getPlayerStorage();
        storage.addPlayer(buddy);
        try {
            out.append("online=").append(Reflect.call(SocialCases.BUDDIES, "channel", Reflect.t(contact), online))
               .append(" offline=").append(Reflect.call(SocialCases.BUDDIES, "channel", Reflect.t(contact), offline)).append('\n');
            java.lang.reflect.Method hide = session.getClass().getDeclaredMethod("setBuddyHidden", boolean.class);
            hide.setAccessible(true);
            hide.invoke(session, true);
            out.append("hidden=").append(Reflect.call(SocialCases.BUDDIES, "channel", Reflect.t(contact), online)).append('\n');
        } finally {
            storage.removePlayer(buddy);
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Two characters on one map: enter, move and leave as seen by the other client. */
    private static byte[] mapVisibility() throws Exception {
        // Fixture map 100000000 (test/fixtures/wz): portal 0 at (-10, 200).
        server.maps.ClassicMaps.MapData data = (server.maps.ClassicMaps.MapData) WzCases.withFixturesValue(
                () -> server.maps.ClassicMaps.load(100000000L));
        server.maps.MapleMap map = new server.maps.MapleMap(100000000L, 0, data);
        StringBuilder out = new StringBuilder();
        client.MapleCharacter a = player(42L, "A", out), b = player(62L, "B", out);
        map.addPlayer(a);
        out.append("-- B enters\n");
        map.addPlayer(b);
        out.append("-- B moves\n");
        byte[] move = new tools.data.output.PacketWriter().opcode(net.RecvOpcode.MOVE_PLAYER).bytes();
        try {
            map.movePlayer(b, move);
        } catch (java.io.IOException unparsable) {
            out.append("move rejected: ").append(unparsable.getMessage()).append('\n');
        }
        out.append("-- B leaves\n");
        map.removePlayer(b);
        out.append("on map=").append(map.getCharacters().size()).append(" b.map=").append(b.getMap()).append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static client.MapleCharacter player(long id, String label, StringBuilder out) throws Exception {
        client.MapleClient client = new client.MapleClient((body, reason) -> out.append(label).append(" <- ").append(reason).append(' ')
                .append(tools.PacketIO.hex(body)).append('\n'), message -> { }, 0, 0, 0);
        client.MapleCharacter player = new client.MapleCharacter(client, (client.CharacterStore.Stored) PacketCases.stored(id));
        client.setGameSession(new net.server.channel.ClassicGameSession(player, 0, client.getSender()::packet));
        return player;
    }

    private static byte[] character() throws Exception {
        client.MapleClient client = new client.MapleClient((body, reason) -> { }, message -> { }, 0, 2, 0);
        client.MapleCharacter player = new client.MapleCharacter(client, (client.CharacterStore.Stored) PacketCases.stored(42L));
        String text = "id=" + player.getId() + " account=" + player.getAccountID() + " name=" + player.getName() + " level=" + player.getLevel()
                + " job=" + player.getJob() + " exp=" + player.getExp() + " str/dex/int/luk=" + player.getStr() + "/" + player.getDex() + "/" + player.getInt() + "/" + player.getLuk()
                + " hp=" + player.getHp() + "/" + player.getMaxHp() + " mp=" + player.getMp() + "/" + player.getMaxMp() + " ap=" + player.getRemainingAp()
                + " sp0=" + player.getRemainingSp(0) + " map=" + player.getMapId() + " spawn=" + player.getInitialSpawnpoint() + " gender=" + player.getGender()
                + " skin=" + player.getSkinColor() + " face=" + player.getFace() + " hair=" + player.getHair() + " gm=" + player.isGM()
                + " client=" + (player.getClient() == client) + "\n";
        player.setRecord((client.CharacterStore.Stored) PacketCases.stored(62L));
        text += "after setRecord id=" + player.getId() + "\n";
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] inventory() {
        StringBuilder out = new StringBuilder();
        for (MapleInventoryType type : MapleInventoryType.values()) {
            out.append(type).append('=').append(type.getType()).append(" byType=").append(MapleInventoryType.getByType(type.getType())).append('\n');
        }
        MapleInventory bag = new MapleInventory(MapleInventoryType.EQUIP, (short) 3);
        bag.addFromDB(new Equip(1302000, (short) 2, 11));
        out.append("next free=").append(bag.getNextFreeSlot()).append('\n');
        out.append("added at=").append(bag.addItem(new Equip(1040002, (short) 0, 5))).append('\n');
        out.append("added at=").append(bag.addItem(new Equip(1060002, (short) 0, 6))).append('\n');
        out.append("full=").append(bag.isFull()).append(" add when full=").append(bag.addItem(new Item(2000000, (short) 0, (short) 1))).append('\n');
        bag.move((short) 1, (short) 2);
        for (Item item : bag.list()) {
            out.append(item.getPosition()).append(':').append(item.getItemId()).append(" type=").append(item.getType()).append('\n');
        }
        bag.removeSlot((short) 3);
        out.append("after remove free=").append(bag.getNumFreeSlot()).append(" count1302000=").append(bag.countById(1302000)).append('\n');
        MapleInventory equipped = new MapleInventory(MapleInventoryType.EQUIPPED, (short) 31);
        equipped.addFromDB(new Equip(1002186, (short) -101, 1));
        MapleInventory cash = new MapleInventory(MapleInventoryType.CASH, (short) 24);
        cash.addFromDB(new Item(5150000, (short) -1, (short) 1));
        out.append("equipped worn cash=").append(equipped.getItem((short) -101) != null).append(" cash negative ignored=").append(cash.list().isEmpty()).append('\n');
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }
}
