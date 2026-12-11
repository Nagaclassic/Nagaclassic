// Credits: NagasakiGG
package tools.test;

import static tools.test.Reflect.bytes;
import static tools.test.Reflect.make;
import static tools.test.Reflect.t;
import static tools.test.Reflect.type;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;

/**
 * Fixed inputs for every deterministic outgoing packet builder. No case may read data/ (WZ):
 * job 0 keeps skill points out of Skill.wz and non-pet items avoid String.wz. Builders that read the clock, the
 * database or live sessions are covered by client testing instead.
 */
final class PacketCases {

    // Builder owners; a refactor only changes these names, never the expected bytes.
    static final String LOGIN = "tools.packets.LoginPackets";
    static final String CHARACTERS = LOGIN;
    static final String REDIRECT = LOGIN;
    static final String REDIRECT_METHOD = "redirect";
    static final String WORLD = "tools.packets.FieldPackets";
    static final String STATS = "tools.packets.StatPackets";
    static final String NPC = "tools.packets.NpcPackets";
    static final String CASH_BALANCE = "tools.packets.CashShopPackets";
    static final String MOB = "tools.packets.MobPackets";
    static final String SOCIAL = "tools.packets.SocialPackets";
    static final String INVENTORY = "tools.packets.InventoryPackets";
    static final String ROGER = INVENTORY;
    static final String CASH = "tools.packets.CashShopPackets";
    static final String PETS = "tools.packets.PetPackets";
    static final String PLAYER = "tools.packets.FieldPackets";
    static final String MOVEMENT = "tools.packets.FieldPackets";
    static final String MOVEMENT_METHOD = "playerMovement";
    static final String MOVEMENT_TYPE = "net.server.channel.ClassicPlayerMovement$Movement";
    static final String ALBUM = "tools.packets.BeautyAlbumPackets";

    private static final Class<?> L = long.class, I = int.class, Z = boolean.class, S = String.class, B = byte[].class;

    private PacketCases() {
    }

    static Map<String, Callable<byte[]>> all() throws Exception {
        Map<String, Callable<byte[]>> c = new LinkedHashMap<>();
        writer(c);
        handshake(c);
        DispatchCases.all(c);
        ModelCases.all(c);
        SocialCases.all(c);
        StorageCases.all(c);
        KeymapCases.all(c);
        WzCases.all(c);
        LoaderCases.all(c);
        QuestDbCases.all(c);
        ItemCases.all(c);
        CraftingCases.all(c);
        RecurringCases.all(c);
        AutobanCases.all(c);
        SkillCases.all(c);
        EquipmentCases.all(c);
        MapSearchCases.all(c);
        GmSearchCases.all(c);
        UnlockCases.all(c);
        ScriptApiCases.all(c);
        LoginWorldCases.all(c);
        LoginTransitionCases.all(c);
        MsPackCases.all(c);
        login(c);
        world(c);
        mob(c);
        social(c);
        inventory(c);
        player(c);
        return c;
    }

    private static void writer(Map<String, Callable<byte[]>> c) {
        // The Moople aliases must produce exactly the bytes of the native field methods.
        c.put("writer.aliases", () -> {
            byte[] names = new tools.data.output.PacketWriter().u8(0x7f).u8(1).u16(0xbeef).u32(-1).u32(0x12345678).u64(-2L)
                    .u8(0x80).raw(new byte[] { 1, 2 }).raw(new byte[3]).text("Ä-text").bytes();
            byte[] aliases = new tools.data.output.PacketWriter().writeByte(0x7f).writeBool(true).writeShort(0xbeef).writeInt(-1)
                    .writeInt(0x12345678).writeLong(-2L).write(0x80).write(new byte[] { 1, 2 }).skip(3)
                    .writeMapleAsciiString("Ä-text").getPacket();
            if (!Arrays.equals(names, aliases)) {
                throw new AssertionError("PacketWriter aliases differ from native field methods");
            }
            return aliases;
        });
    }

    // Must-not-break invariants: hello, heartbeat and frame codec with the configured header versions.
    private static void handshake(Map<String, Callable<byte[]>> c) {
        byte[] receiveIv = { 0x11, 0x22, 0x33, 0x44 }, sendIv = { (byte) 0xa1, (byte) 0xb2, (byte) 0xc3, (byte) 0xd4 };
        byte[] plain = new tools.data.output.PacketWriter().u16(0x0074).u8(0).text("password").text("account").raw(new byte[26]).bytes();
        c.put("handshake.hello", () -> tools.PacketIO.classicExperimentalHello(1, 1L, "0", receiveIv, sendIv, 1, 1));
        c.put("handshake.hello.alternate", () -> tools.PacketIO.classicExperimentalAlternateHello(1, 1L, "0", receiveIv, sendIv, 1, 1, 100L, 100L, 100L, 0, 0));
        c.put("keepalive.ping", () -> bytes(LOGIN, "getPing", t()));
        c.put("login.startupUpdateComplete", () -> bytes(LOGIN, "startupUpdateComplete", t()));
        c.put("login.localLoginMode", () -> bytes(LOGIN, "localLoginMode", t()));
        c.put("login.returnToLogin", () -> bytes(LOGIN, "returnToLogin", t(S), "Logged out."));
        c.put("codec.iv.chain", () -> {
            byte[] a = net.codec.ClassicSimpleCodec.nextIv(receiveIv), b = net.codec.ClassicSimpleCodec.nextIv(a);
            return new tools.data.output.PacketWriter().raw(a).raw(b).raw(net.codec.ClassicSimpleCodec.nextIv(b)).bytes();
        });
        c.put("codec.simple.sendFrame", () -> net.codec.ClassicSimpleCodec.encodeFrame(plain, sendIv, constants.ServerConstants.SEND_HEADER_VERSION));
        c.put("codec.mode1.sendFrame", () -> net.codec.ClassicMode1Codec.encodeFrame(plain, sendIv, constants.ServerConstants.SEND_HEADER_VERSION));
        c.put("codec.mode1.receiveRoundTrip", () -> {
            byte[] frame = net.codec.ClassicMode1Codec.encodeFrame(plain, receiveIv, constants.ServerConstants.RECV_HEADER_VERSION);
            if (!Arrays.equals(plain, net.codec.ClassicMode1Codec.decodeFrame(frame, receiveIv, constants.ServerConstants.RECV_HEADER_VERSION))) {
                throw new AssertionError("Mode 1 receive frame does not decode to its plaintext");
            }
            return frame;
        });
    }

    private static void login(Map<String, Callable<byte[]>> c) {
        c.put("login.result.failure", () -> bytes(LOGIN, "result", t(I, L, S), 4, 0L, ""));
        c.put("login.result.success", () -> bytes(LOGIN, "result", t(I, L, S), 0, 1234L, "tester"));
        c.put("login.result.successGm", () -> bytes(LOGIN, "result", t(I, L, S, Z), 0, 77L, "admin", true));
        c.put("login.world", () -> bytes(LOGIN, "world", t()));
        c.put("login.endWorlds", () -> bytes(LOGIN, "endWorlds", t()));
        c.put("login.endWorlds.selected", () -> bytes(LOGIN, "endWorlds", t(I), 0));
        c.put("login.worldCheck", () -> bytes(LOGIN, "worldCheck", t(L), 0L));
        c.put("login.channelStatus", () -> bytes(LOGIN, "channelStatus", t(L), 0L));
        c.put("login.worldAccount", () -> bytes(LOGIN, "worldAccount", t(L, S), 1234L, "tester"));
        c.put("login.worldAccount.gm", () -> bytes(LOGIN, "worldAccount", t(L, S, Z), 77L, "admin", true));
        c.put("login.characters.empty", () -> bytes(LOGIN, "characters", t(I, I, List.class, I), 0, 1, Collections.emptyList(), 3));
        c.put("login.characters.two", () -> {
            byte[] a = new byte[455], b = new byte[460];
            for (int i = 0; i < b.length; i++) {
                b[i] = (byte) i;
                if (i < a.length) {
                    a[i] = (byte) (255 - i);
                }
            }
            return bytes(LOGIN, "characters", t(I, I, List.class, I), 0, 0, Arrays.asList(a, b), 6);
        });
        c.put("characters.creationFailure", () -> bytes(CHARACTERS, "creationFailure", t(I), 10));
        c.put("characters.deletionResult.ok", () -> bytes(CHARACTERS, "deletionResult", t(L, Z), 42L, true));
        c.put("characters.deletionResult.failed", () -> bytes(CHARACTERS, "deletionResult", t(L, Z), 42L, false));
        c.put("characters.creationOpenResult", () -> bytes(CHARACTERS, "creationOpenResult", t()));
        c.put("characters.nameResult.free", () -> bytes(CHARACTERS, "nameResult", t(S, Z), "Alpha", false));
        c.put("characters.nameResult.taken", () -> bytes(CHARACTERS, "nameResult", t(S, Z), "Alpha", true));
        c.put("redirect.encode", () -> bytes(REDIRECT, REDIRECT_METHOD, t(L, I, L, L), 42L, 8485, 0x12345678L, 0x0badf00dL));
    }

    static Object snapshot(int job, int hp, int maxHp, int mp, int maxMp) throws Exception {
        return snapshot(job, hp, maxHp, mp, maxMp, 0);
    }

    static Object snapshot(int job, int hp, int maxHp, int mp, int maxMp, int fame) throws Exception {
        return make("client.StatStore$Snapshot",
                t(L, I, I, I, I, I, I, I, I, I, I, L, Z, I, int[].class, I, I, I),
                42L, 25, 14, 9, 7, 33, job, hp, mp, maxHp, maxMp, 123456789L, false, 5, new int[] { 3, 1, 0, 0, 0, 0 }, 10, 0, fame);
    }

    private static void world(Map<String, Callable<byte[]>> c) {
        Class<?> snapshot = type("client.StatStore$Snapshot");
        Class<?> column = type("client.StatStore$Column");
        Class<?> allocation = type("client.SkillStore$SkillAllocation");
        // Extended SP after a job change: every book up to the advancement, also with 0 (3rd job without points).
        c.put("stat.job.thirdJobZeroSp", () -> WzCases.withFixtures(() -> bytes("tools.packets.StatPackets", "runtimeStats", t(snapshot, column),
                snapshot(121, 300, 400, 50, 60), Enum.valueOf((Class) column, "JOB"))));
        c.put("world.npcController", () -> bytes(NPC, "npcController", t(L), 1001L));
        c.put("world.say", () -> bytes(NPC, "say", t(I, S, Z, Z), 2100, "Hello #bworld#k", true, false));
        c.put("world.menu", () -> bytes(NPC, "menu", t(I, S), 2100, "#L0#One#l"));
        c.put("world.acceptDecline", () -> bytes(NPC, "acceptDecline", t(I, S, I), 2100, "Will you help me?", 0));
        c.put("world.acceptDecline.complete", () -> bytes(NPC, "acceptDecline", t(I, S, I), 2100, "Done?", 0x100));
        c.put("world.number", () -> bytes(NPC, "number", t(I, S, L, L, L), 2100, "How many?", 5L, 1L, 100L));
        c.put("world.cashBalances", () -> bytes(CASH_BALANCE, "cashBalances", t(I), 12345));
        c.put("world.rogerInventory.add", () -> bytes(ROGER, "rogerInventory", t(Z), true));
        c.put("world.rogerInventory.remove", () -> bytes(ROGER, "rogerInventory", t(Z), false));
        c.put("world.currentHp", () -> bytes(STATS, "currentHp", t(I), 321));
        c.put("world.abilityStats.all", () -> bytes(STATS, "abilityStats", t(snapshot, I), snapshot(100, 300, 400, 50, 60), 0x3fc0));
        c.put("world.abilityStats.str", () -> bytes(STATS, "abilityStats", t(snapshot, I, I), snapshot(100, 300, 400, 50, 60), 0x40, 299));
        c.put("world.skillPoints.beginner", () -> bytes(STATS, "skillPoints", t(snapshot), snapshot(0, 50, 50, 5, 5)));
        c.put("world.skillUpdate.none", () -> bytes(STATS, "skillUpdate", t(allocation), (Object) null));
        c.put("world.skillUpdate.one", () -> bytes(STATS, "skillUpdate", t(allocation),
                make("client.SkillStore$SkillAllocation", t(snapshot, I, I, I), snapshot(100, 50, 50, 5, 5), 1000001, 3, 20)));
        c.put("world.skillUpdates", () -> {
            Map<Integer, Integer> ranks = new TreeMap<>();
            ranks.put(1000000, 1);
            ranks.put(1000002, 10);
            return bytes(STATS, "skillUpdates", t(Map.class), ranks);
        });
        c.put("world.experienceGained", () -> bytes(STATS, "experienceGained", t(L), 987654321L));
        c.put("world.experienceProgress.plain", () -> bytes(STATS, "experienceProgress", t(snapshot, Z), snapshot(100, 300, 400, 50, 60), false));
        c.put("world.experienceProgress.leveled", () -> bytes(STATS, "experienceProgress", t(snapshot, Z), snapshot(0, 440, 400, 60, 60), true));  // full HP: base 400 + 10 % passive
        for (Object value : column.getEnumConstants()) {
            String name = ((Enum<?>) value).name();
            if (Arrays.asList("LEVEL", "JOB", "STR", "DEX", "INT", "LUK", "HP", "MP", "EXPERIENCE").contains(name)) {
                c.put("world.runtimeStats." + name, () -> bytes(STATS, "runtimeStats", t(snapshot, column), snapshot(0, 300, 400, 50, 60), value));
            }
        }
        c.put("world.playerChat", () -> bytes(WORLD, "playerChat", t(L, Z, B), 42L, false, "hi there".getBytes(StandardCharsets.UTF_8)));
        c.put("world.playerChat.gm", () -> bytes(WORLD, "playerChat", t(L, Z, B), 42L, true, "Ä umlaut".getBytes(StandardCharsets.UTF_8)));
        c.put("world.citizenshipContributionGain", () -> bytes(STATS, "citizenshipContributionGain", t(I, I), 1, 250));
        c.put("world.showEffect.citizenshipGet", () -> bytes(WORLD, "showEffect", t(I), 0x53));
        c.put("world.showEffect.citizenshipGradeUp", () -> bytes(WORLD, "showEffect", t(I), 0x54));
        c.put("world.citizenshipOath", () -> bytes(NPC, "citizenshipOath", t(I, I, L), 229, 1, 42L));
        c.put("world.citizenshipTransfer", () -> bytes(NPC, "citizenshipTransfer", t(I, I, I, L), 425, 2, 1, 42L));
        c.put("world.citizenshipRenounce", () -> bytes(NPC, "citizenshipRenounce", t(I, I, I, L), 229, 1, 3, 42L));
        c.put("world.citizenshipGradeUpdate", () -> bytes(NPC, "citizenshipGradeUpdate", t(I, I, I, L), 229, 1, 10, 42L));
        c.put("world.citizenshipContractResult.ok", () -> bytes(NPC, "citizenshipContractResult", t(I, Z), 229, true));
        c.put("shop.confirmError", () -> bytes("tools.packets.ShopPackets", "confirm", t(I), 0x08));
        c.put("shop.open", () -> tools.packets.ShopPackets.openShop(410, Collections.singletonList(
                new server.MapleShopItem(410, 1002000, 800, 1, 0, 0, 0, 0, 0)),
                server.MapleItemInformationProvider.getInstance()));
        c.put("shop.citizenshipRequired", () -> bytes("tools.packets.ShopPackets", "citizenshipRequired", t(I), 1));
        c.put("shop.citizenshipGradeRequired", () -> bytes("tools.packets.ShopPackets", "citizenshipGradeRequired", t(I, I), 2, 5));
    }

    private static void mob(Map<String, Callable<byte[]>> c) {
        c.put("mob.controller", () -> bytes(MOB, "controller", t(L, I, I, I, I, I, I, L, I), 5001L, 100100, -120, 35, 12, 1, 100, 8L, 2));
        c.put("mob.movementAck", () -> bytes(MOB, "movementAck", t(L, I, L), 5001L, 7, 0L));
        c.put("mob.death", () -> bytes(MOB, "death", t(L), 5001L));
        c.put("mob.health", () -> bytes(MOB, "health", t(L, I), 5001L, 37));
        c.put("mob.movementBroadcast", () -> bytes(MOB, "movementBroadcast", t(type("server.life.MonsterMovement")),
                new server.life.MonsterMovement(5001L, 3, 10, 20, 4, 1, true, new byte[] { 1, 2, 3, 4, 5 })));
        c.put("mob.damageMonster.normal", () -> bytes(MOB, "damageMonster", t(L, L, Z, L, L), 5001L, 30L, false, 70L, 100L));
        c.put("mob.damageMonster.friendly", () -> bytes(MOB, "damageMonster", t(L, L, Z, L, L), 5001L, 30L, true, 4970L, 5000L));
        c.put("mob.damageFriendly.parse", () -> {
            byte[] payload = new tools.data.output.PacketWriter().u32(5002L).u32(42L).u32(5001L).bytes();
            tools.data.input.SeekableLittleEndianAccessor slea = new tools.data.input.GenericSeekableLittleEndianAccessor(
                    new tools.data.input.ByteArrayByteStream(payload));
            Object req = Reflect.call("net.server.channel.handlers.MobDamageMobFriendlyHandler", "parse",
                    t(tools.data.input.SeekableLittleEndianAccessor.class), slea);
            Class<?> reqType = req.getClass();
            java.lang.reflect.Field f1 = reqType.getDeclaredField("attackerOid");
            java.lang.reflect.Field f2 = reqType.getDeclaredField("characterId");
            java.lang.reflect.Field f3 = reqType.getDeclaredField("targetOid");
            f1.setAccessible(true);
            f2.setAccessible(true);
            f3.setAccessible(true);
            return (f1.getLong(req) + "," + f2.getLong(req) + "," + f3.getLong(req) + "," + slea.available())
                    .getBytes(StandardCharsets.UTF_8);
        });
    }

    private static void social(Map<String, Callable<byte[]>> c) {
        c.put("social.buddyStatus.hidden", () -> bytes(SOCIAL, "buddyStatus", t(Z), true));
        c.put("social.buddyStatus.visible", () -> bytes(SOCIAL, "buddyStatus", t(Z), false));
        c.put("social.buddyLocationResult", () -> bytes(SOCIAL, "buddyLocationResult", t(S, I, L), "Friend", 1, 100000000L));
        c.put("social.groupChat.buddy", () -> bytes(SOCIAL, "groupChat", t(I, L, L, S, S), 0, 9L, 42L, "Alice", "hi"));
        c.put("social.groupChat.party", () -> bytes(SOCIAL, "groupChat", t(I, L, L, S, S), 1, 9L, 42L, "Alice", "hi"));
    }

    static Object cashItem(long id, int itemId, int quantity, String sender, long expiresMs) throws Exception {
        return make("client.CashShopStore$Item", t(L, L, I, I, I, S, L, L), id, 9L, 10000001, itemId, quantity, sender, expiresMs, 0L);
    }

    static Object bagItem(Object item, int type, int slot) throws Exception {
        return make("client.CashShopStore$BagItem", t(type("client.CashShopStore$Item"), I, I), item, type, slot);
    }

    private static void inventory(Map<String, Callable<byte[]>> c) {
        Class<?> item = type("client.CashShopStore$Item");
        Class<?> bag = type("client.CashShopStore$BagItem");
        c.put("inventory.quantityChanged", () -> bytes(INVENTORY, "quantityChanged", t(bag), bagItem(cashItem(55L, 2000000, 7, "", 0L), 2, 4)));
        c.put("inventory.quantityChanged.removed", () -> bytes(INVENTORY, "quantityChanged", t(bag), bagItem(cashItem(55L, 2000000, 0, "", 0L), 2, 4)));
        c.put("inventory.equipmentMoved.bag", () -> bytes(INVENTORY, "equipmentMoved", t(I, I, I), 1, 3, 8));
        c.put("inventory.equipmentMoved.worn", () -> bytes(INVENTORY, "equipmentMoved", t(I, I, I), 1, 3, -5));
        c.put("inventory.acknowledgeAction", () -> bytes(INVENTORY, "acknowledgeAction", t()));
        c.put("cash.withdrawalResult", () -> bytes(CASH, "withdrawalResult", t(bag), bagItem(cashItem(56L, 5072000, 1, "", 0L), 5, 2)));
        c.put("cash.entryTail", () -> bytes(CASH, "entryTail", t()));
        c.put("cash.depositResult", () -> bytes(CASH, "depositResult", t(item), cashItem(57L, 1002000, 1, "Giver", 1700000000000L)));
        c.put("pets.show", () -> bytes(PETS, "show", t(L, I, L, S, I, I, Z), 42L, 5000000, 88L, "Kitty", -50, 120, false));
        c.put("pets.show.restore", () -> bytes(PETS, "show", t(L, I, L, S, I, I, Z), 42L, 5000000, 88L, "Kitty", -50, 120, true));
        c.put("pets.hide", () -> bytes(PETS, "hide", t(L), 42L));
        c.put("album.result.failure", () -> bytes(ALBUM, "result", t(I, I, Map.class), 1, 0, null));
        c.put("album.result.saved", () -> bytes(ALBUM, "result", t(I, I, Map.class), 1, 2, looks()));
        c.put("album.snapshot", () -> bytes(ALBUM, "snapshot", t(List.class), Arrays.asList(looks(), Collections.emptyMap())));
    }

    private static Map<Integer, Integer> looks() {
        Map<Integer, Integer> looks = new TreeMap<>();
        looks.put(0, 30000);
        looks.put(1, 30030);
        return looks;
    }

    static Object stored(long id) throws Exception {
        Map<Integer, Integer> equipment = new TreeMap<>();
        equipment.put(5, 1040002);
        equipment.put(6, 1060002);
        equipment.put(11, 1302000);
        Map<Integer, Integer> cash = new TreeMap<>();
        cash.put(1, 1002186);
        return make("client.CharacterStore$Stored", t(L, L, S, I, L, I, I, I, I, Map.class, Map.class, type("client.StatStore$Snapshot"), Z, I),
                id, 9L, "Walker", 33, 100000000L, 0, 1, 20000, 30000, equipment, cash, snapshot(100, 300, 400, 50, 60), false, 0);
    }

    private static void player(Map<String, Callable<byte[]>> c) {
        Class<?> stored = type("client.CharacterStore$Stored");
        Class<?> guild = type("client.GuildStore$NameTag");
        Object noGuild = client.GuildStore.NameTag.NONE;
        c.put("player.enter", () -> bytes(PLAYER, "enter", t(stored, guild, I, I, I, I), stored(42L), noGuild, -10, 200, 15, 4));
        c.put("player.enter.escapedId", () -> bytes(PLAYER, "enter", t(stored, guild, I, I, I, I), stored(62L), noGuild, 0, 0, 0, 5));
        c.put("player.leave", () -> bytes(PLAYER, "leave", t(L), 42L));
        c.put("player.movement", () -> bytes(MOVEMENT, MOVEMENT_METHOD, t(L, type(MOVEMENT_TYPE)), 42L,
                make(MOVEMENT_TYPE, t(I, I, I, I, Z, Z, B), 1, 2, 3, 4, true, true, new byte[] { 9, 8, 7, 6 })));
    }
}
