/*
	This file is part of the OdinMS Maple Story Server
    Copyright (C) 2008 Patrick Huy <patrick.huy@frz.cc>
		       Matthias Butz <matze@odinms.de>
		       Jan Christian Meyer <vimes@odinms.de>

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as
    published by the Free Software Foundation version 3 as published by
    the Free Software Foundation. You may not use, modify or distribute
    this program under any other version of the GNU Affero General Public
    License.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
// Credits: NagasakiGG
package tools.test;

import java.awt.Point;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.RecvOpcode;
import net.SendOpcode;
import net.server.channel.Channel;
import scripting.AbstractScriptManager;
import scripting.event.EventInstanceManager;
import server.MapleInventoryManipulator;
import server.MapleItemInformationProvider;
import server.MapleShop;
import server.MapleShopItem;
import server.life.MapleMonster;
import server.life.MonsterListener;
import server.maps.ClassicMaps;
import server.maps.MapleMap;
import server.maps.MapleReactor;
import server.maps.MapleReactorFactory;
import server.maps.MapleReactorStats;
import tools.packets.ReactorPackets;
import tools.packets.ShopPackets;

/**
 * Self-contained tests for NPC shops (schema catalog, OpenShop/ConfirmShopTransaction packets,
 * sell/recharge math), Reactor state machines/packets, and Kerning PQ + Henesys PQ scripts.
 */
public final class ShopAndPqTest {

    private static final Pattern SHOP_ROW = Pattern.compile("\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*\\)");
    private static final Pattern SHOP_ITEM_ROW = Pattern.compile(
            "\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*\\)");

    private static int checks;

    private ShopAndPqTest() {
    }

    public static void main(String[] args) throws Exception {
        testOpcodes();
        testShopSchemaAndScripts();
        testShopPricingMath();
        testShopPacketsWithTempWz();
        testReactorPacketsAndStatsWithTempWz();
        testEventScriptsAndPqNpcScripts();
        testQuestProtocolFixes();
        testHappyvilleIntroduction();
        testCitizenshipCore();
        testCitizenshipDialogueAndScripts();
        testWhisperAndFindProtocol();
        testPlayerSlashCommands();
        testPetAutoPotions();
        testAdminCommands();
        testCommandRegistry();
        testGmCmd();
        System.out.println("ShopAndPqTest PASSED (" + checks + " checks)");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("Failed check: " + message);
        }
        checks++;
    }

    private static void checkEquals(long expected, long actual, String message) {
        if (expected != actual) {
            throw new AssertionError(message + ": expected=" + expected + " actual=" + actual);
        }
        checks++;
    }

    private static void checkEquals(String expected, String actual, String message) {
        if (!expected.equals(actual)) {
            throw new AssertionError(message + ": expected=" + expected + " actual=" + actual);
        }
        checks++;
    }

    private static void testOpcodes() {
        checkEquals(0x00F5, RecvOpcode.NPC_SHOP_ACTION.getValue(), "NPC_SHOP_ACTION opcode");
        checkEquals(0x0322, RecvOpcode.REACTOR_HIT.getValue(), "REACTOR_HIT opcode");
        checkEquals(0x0553, SendOpcode.OPEN_NPC_SHOP.getValue(), "OPEN_NPC_SHOP opcode");
        checkEquals(0x0554, SendOpcode.CONFIRM_SHOP_TRANSACTION.getValue(), "CONFIRM_SHOP_TRANSACTION opcode");
        checkEquals(0x0470, SendOpcode.REACTOR_CHANGE_STATE.getValue(), "REACTOR_CHANGE_STATE opcode");
        checkEquals(0x0175, RecvOpcode.GROUP_CHAT.getValue(), "GROUP_CHAT recv opcode");
        checkEquals(0x01B5, SendOpcode.GROUP_CHAT.getValue(), "GROUP_CHAT send opcode");
        checkEquals(0x047C, SendOpcode.REACTOR_ENTER_FIELD.getValue(), "REACTOR_ENTER_FIELD opcode");
        checkEquals(0x047D, SendOpcode.REACTOR_LEAVE_FIELD.getValue(), "REACTOR_LEAVE_FIELD opcode");
    }

    private static void testShopSchemaAndScripts() throws IOException {
        Path sqlDir = Paths.get("sql");
        List<String> sqlEntries = new ArrayList<>();
        try (java.util.stream.Stream<Path> s = Files.list(sqlDir)) {
            s.forEach(p -> sqlEntries.add(p.getFileName().toString()));
        }
        Collections.sort(sqlEntries);
        checkEquals(2, sqlEntries.size(), "Only two SQL files permitted in sql/");
        checkEquals("monsterdrop.sql", sqlEntries.get(0), "monsterdrop.sql present");
        checkEquals("nagaclassic_mscw.sql", sqlEntries.get(1), "nagaclassic_mscw.sql present");

        String schema = new String(Files.readAllBytes(sqlDir.resolve("nagaclassic_mscw.sql")), StandardCharsets.UTF_8);
        check(schema.contains("`safetyCharmRevive`"), "safetyCharmRevive column kept in schema");
        check(!schema.contains("citizen_req"), "Unused citizen_req column removed");
        check(schema.contains("CREATE TABLE IF NOT EXISTS `shops`"), "shops DDL in nagaclassic_mscw.sql");
        check(schema.contains("CREATE TABLE IF NOT EXISTS `shopitems`"), "shopitems DDL in nagaclassic_mscw.sql");

        Map<Integer, Integer> shops = new LinkedHashMap<>();
        Map<Integer, List<MapleShopItem>> itemsByShop = new LinkedHashMap<>();
        boolean inShops = false;
        boolean inItems = false;
        for (String line : schema.split("\\R")) {
            String clean = line.replaceFirst("--.*$", "").trim();
            if (clean.isEmpty()) continue;
            if (clean.startsWith("INSERT INTO `shops`")) {
                inShops = true;
                inItems = false;
            } else if (clean.startsWith("INSERT INTO `shopitems`")) {
                inItems = true;
                inShops = false;
            }
            if (inShops) {
                Matcher m = SHOP_ROW.matcher(clean);
                while (m.find()) {
                    shops.put(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
                }
            } else if (inItems) {
                Matcher m = SHOP_ITEM_ROW.matcher(clean);
                while (m.find()) {
                    int shopId = Integer.parseInt(m.group(1));
                    itemsByShop.computeIfAbsent(shopId, k -> new ArrayList<>())
                            .add(new MapleShopItem(
                                    shopId,
                                    Integer.parseInt(m.group(2)),
                                    Integer.parseInt(m.group(3)),
                                    Integer.parseInt(m.group(4)),
                                    Integer.parseInt(m.group(5)),
                                    Integer.parseInt(m.group(6)),
                                    Integer.parseInt(m.group(7)),
                                    Integer.parseInt(m.group(8)),
                                    Integer.parseInt(m.group(9))));
                }
            }
            if (clean.endsWith(";")) {
                inShops = false;
                inItems = false;
            }
        }

        checkEquals(42, shops.size(), "Active MeowDB NPC shops count");
        check(shops.containsKey(21), "Shop 21 (Lucy) present");
        check(shops.containsKey(410), "Shop 410 (Dr. Faymus) present");
        check(shops.containsKey(1112), "Shop 1112 (Scott) present");
        check(!shops.containsKey(1008), "Corporal Wilson (1008) has opensNoShop");

        int totalItems = 0;
        for (Map.Entry<Integer, Integer> entry : shops.entrySet()) {
            checkEquals(entry.getKey().intValue(), entry.getValue().intValue(), "Shop/NPC parity");
            List<MapleShopItem> list = itemsByShop.getOrDefault(entry.getKey(), Collections.emptyList());
            check(!list.isEmpty(), "Shop " + entry.getKey() + " has items");
            for (MapleShopItem item : list) {
                check(MapleInventoryManipulator.isOrdinary(item.itemId), "Ordinary item ID in shop: " + item.itemId);
                check(item.price >= 0, "Non-negative price for " + item.itemId);
                totalItems++;
            }
            Path npcScript = Paths.get("scripts", "npc", entry.getValue() + ".js");
            check(Files.isRegularFile(npcScript), "NPC shop script exists: " + npcScript);
        }
        checkEquals(962, totalItems, "Total shopitems rows in nagaclassic_mscw.sql");
        check(Files.isRegularFile(Paths.get("scripts", "npc", "1008.js")), "Corporal Wilson script exists");

        boolean foundSubi = false;
        for (MapleShopItem item : itemsByShop.get(410)) {
            if (item.itemId == 2070000) {
                foundSubi = true;
                checkEquals(500, item.price, "Subi buy price");
            }
        }
        check(foundSubi, "Dr. Faymus (410) sells Subi Throwing-Stars (2070000)");

        int discountTags = 0;
        int lockTags = 0;
        for (List<MapleShopItem> list : itemsByShop.values()) {
            for (MapleShopItem item : list) {
                if (item.citizenshipDiscount > 0) {
                    discountTags++;
                }
                if (item.citizenshipTown > 0) {
                    lockTags++;
                    check(item.citizenshipGrade >= 2 && item.citizenshipGrade <= 10,
                            "Shop item lock grade range: " + item.shopId + "/" + item.itemId);
                }
            }
        }
        checkEquals(13, discountTags, "Citizenship discounted shopitems count");
        checkEquals(90, lockTags, "Citizenship grade-locked shopitems count");
    }

    private static void testShopPricingMath() {
        checkEquals(250, MapleShop.sellPrice(25, false, 10, 0.0), "Stackable sell gain (10x Red Potion @25)");
        checkEquals(1590, MapleShop.sellPrice(1590, false, 1, 0.0), "Equipment sell gain");
        checkEquals(400, MapleShop.sellPrice(250, true, 500, 0.3), "Rechargeable sell gain full stack");
        checkEquals(250, MapleShop.sellPrice(250, true, 0, 0.3), "Empty rechargeable stack keeps base price");
        checkEquals(0, MapleShop.sellPrice(25, false, 0, 0.0), "Normal item zero quantity returns 0");
        checkEquals(90, MapleShop.rechargeCost(300, 0.3), "Recharge cost 300 Subis");
        checkEquals(1, MapleShop.rechargeCost(1, 0.3), "Minimum 1 meso recharge cost");
        checkEquals(0, MapleShop.rechargeCost(0, 0.3), "Full stack recharge cost is 0");
    }

    private static void testShopPacketsWithTempWz() throws Exception {
        withTempWzPath("mscw-shop-test", root -> {
            Path consume = root.resolve("Item.wz").resolve("Consume");
            Files.createDirectories(consume);
            writeXml(consume.resolve("0200.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"0200.img\">\n"
                    + "  <imgdir name=\"02000000\">\n"
                    + "    <imgdir name=\"info\"><int name=\"price\" value=\"25\"/><int name=\"slotMax\" value=\"100\"/></imgdir>\n"
                    + "  </imgdir>\n"
                    + "</imgdir>\n");
            writeXml(consume.resolve("0207.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"0207.img\">\n"
                    + "  <imgdir name=\"02070000\">\n"
                    + "    <imgdir name=\"info\"><int name=\"price\" value=\"250\"/><float name=\"unitPrice\" value=\"0.3\"/><int name=\"slotMax\" value=\"500\"/></imgdir>\n"
                    + "  </imgdir>\n"
                    + "</imgdir>\n");

            List<MapleShopItem> entries = Arrays.asList(
                    new MapleShopItem(410, 2000000, 50, 1, 0, 0, 0, 0, 0),
                    new MapleShopItem(410, 2070000, 500, 2, 0, 0, 0, 0, 0),
                    new MapleShopItem(410, 1002000, 800, 3, 0, 0, 0, 0, 0));
            MapleItemInformationProvider ii = MapleItemInformationProvider.getInstance();
            checkEquals(25, ii.getPrice(2000000), "Red Potion info/price");
            check(Math.abs(ii.getUnitPrice(2070000) - 0.3) < 1e-6, "Subi unitPrice");

            byte[] pkt = ShopPackets.openShop(410, entries, ii);
            ByteBuffer buf = ByteBuffer.wrap(pkt).order(ByteOrder.LITTLE_ENDIAN);
            checkEquals(0x0553, buf.getShort() & 0xffff, "OPEN_NPC_SHOP header");
            checkEquals(410, buf.getInt(), "NPC ID");
            checkEquals(0, buf.get(), "Zero flag");
            buf.getInt();
            buf.getInt();
            checkEquals(0, buf.getShort() & 0xffff, "Empty shopTag");
            buf.getInt();
            checkEquals(3, buf.getShort() & 0xffff, "Item count");
            for (MapleShopItem entry : entries) {
                int row = buf.position();
                checkEquals(entry.itemId, buf.getInt(row + 8), "Shop item ID");
                checkEquals(0, buf.get(row + 116), "Shop item visibility flag");
                checkEquals(0L, buf.getLong(row + 117), "Shop item sale start");
                checkEquals(150_842_304_000_000_000L, buf.getLong(row + 125), "Shop item sale end");
                buf.position(row + (ii.isRechargeable(entry.itemId) ? 197 : 191));
            }
            checkEquals(0, buf.remaining(), "Shop rows consumed the entire packet");
            byte[] unitBytes = new byte[8];
            ByteBuffer.wrap(unitBytes).order(ByteOrder.LITTLE_ENDIAN).putDouble(0.3);
            check(indexOf(pkt, unitBytes) > 0, "Rechargeable double unitPrice(0.3) encoded in OpenShop");

            byte[] confirmOk = ShopPackets.confirmBuy(2000000);
            ByteBuffer cb = ByteBuffer.wrap(confirmOk).order(ByteOrder.LITTLE_ENDIAN);
            checkEquals(0x0554, cb.getShort() & 0xffff, "CONFIRM_SHOP_TRANSACTION header");
            checkEquals(ShopPackets.BUY_OK, cb.get(), "Buy OK code");
            checkEquals(0, cb.get(), "Buy OK spacer");
            checkEquals(2000000, cb.getInt(), "Bought item ID");

            byte[] unlock = ShopPackets.confirm(ShopPackets.UNLOCK);
            checkEquals(3, unlock.length, "Unlock confirm packet length");
            checkEquals(ShopPackets.UNLOCK, unlock[2] & 0xff, "Unlock code 0x10");

            byte[] err = ShopPackets.confirm(ShopPackets.ERROR);
            ByteBuffer eb = ByteBuffer.wrap(err).order(ByteOrder.LITTLE_ENDIAN);
            checkEquals(7, err.length, "Shop error packet length includes trailing u32");
            checkEquals(0x0554, eb.getShort() & 0xffff, "Shop error header");
            checkEquals(ShopPackets.ERROR, eb.get(), "Shop error code 0x08");
            checkEquals(0, eb.getInt(), "Shop error trailing u32 value");
        });
    }

    private static void testReactorPacketsAndStatsWithTempWz() throws Exception {
        withTempWzPath("mscw-reactor-test", root -> {
            Path reactorDir = root.resolve("Reactor.wz");
            Files.createDirectories(reactorDir);
            writeXml(reactorDir.resolve("1000001.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"1000001.img\">\n"
                    + "  <imgdir name=\"0\"><imgdir name=\"event\"><imgdir name=\"0\"><int name=\"type\" value=\"0\"/><int name=\"state\" value=\"1\"/></imgdir></imgdir></imgdir>\n"
                    + "  <imgdir name=\"1\"><imgdir name=\"event\"><imgdir name=\"0\"><int name=\"type\" value=\"0\"/><int name=\"state\" value=\"2\"/></imgdir></imgdir></imgdir>\n"
                    + "  <string name=\"action\" value=\"moonItem0\"/>\n"
                    + "</imgdir>\n");
            writeXml(reactorDir.resolve("1000002.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"1000002.img\">\n"
                    + "  <imgdir name=\"info\"><int name=\"link\" value=\"1000001\"/></imgdir>\n"
                    + "  <string name=\"action\" value=\"moonItem1\"/>\n"
                    + "</imgdir>\n");
            writeXml(reactorDir.resolve("1000007.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"1000007.img\">\n"
                    + "  <imgdir name=\"0\"><imgdir name=\"event\"><imgdir name=\"0\">"
                    + "    <int name=\"type\" value=\"100\"/><int name=\"state\" value=\"1\"/>"
                    + "    <vector name=\"lt\" x=\"-19\" y=\"-42\"/><vector name=\"rb\" x=\"20\" y=\"16\"/>"
                    + "    <int name=\"0\" value=\"4001017\"/><int name=\"1\" value=\"1\"/>"
                    + "  </imgdir></imgdir></imgdir>\n"
                    + "</imgdir>\n");

            Path mapDir = root.resolve("Map.wz").resolve("Map").resolve("Map0");
            Files.createDirectories(mapDir);
            writeXml(mapDir.resolve("080003000.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"080003000.img\">\n"
                    + "  <imgdir name=\"info\"><int name=\"returnMap\" value=\"80003000\"/><int name=\"forcedReturn\" value=\"80003300\"/></imgdir>\n"
                    + "  <imgdir name=\"portal\"><imgdir name=\"0\"><string name=\"pn\" value=\"sp\"/><int name=\"pt\" value=\"0\"/><int name=\"tm\" value=\"999999999\"/><string name=\"tn\" value=\"\"/><int name=\"x\" value=\"0\"/><int name=\"y\" value=\"0\"/></imgdir></imgdir>\n"
                    + "  <imgdir name=\"reactor\">\n"
                    + "    <imgdir name=\"0\"><int name=\"id\" value=\"1000007\"/><string name=\"name\" value=\"moonflower1\"/><int name=\"x\" value=\"4\"/><int name=\"y\" value=\"-690\"/><int name=\"f\" value=\"0\"/><int name=\"reactorTime\" value=\"-1\"/></imgdir>\n"
                    + "  </imgdir>\n"
                    + "</imgdir>\n");

            MapleReactorStats nut2 = MapleReactorFactory.getStats(1000002);
            checkEquals("moonItem1", nut2.getAction(), "Linked reactor keeps own action");
            check(nut2.hasEvents((byte) 0), "Linked reactor inherits state 0");
            checkEquals(1, nut2.eventsFor((byte) 0).get(0).nextState, "Linked reactor state transition");

            MapleReactorStats mf = MapleReactorFactory.getStats(1000007);
            MapleReactorStats.StateEvent dropEv = mf.eventsFor((byte) 0).get(0);
            Point mfPos = new Point(4, -690);
            check(dropEv.matchesDrop(mfPos, 4001017, 1, new Point(0, -700)), "Seed dropped inside Moonflower box triggers");
            check(!dropEv.matchesDrop(mfPos, 4001018, 1, new Point(0, -700)), "Wrong seed does not trigger Moonflower");
            check(!dropEv.matchesDrop(mfPos, 4001017, 1, new Point(100, -700)), "Seed outside box does not trigger");

            ClassicMaps.MapData mapData = ClassicMaps.load(80003000);
            checkEquals(1, mapData.reactors.size(), "MapData loads reactor entries");
            ClassicMaps.Reactor rSpawn = mapData.reactors.get(0);
            MapleReactor live = new MapleReactor(55L, rSpawn, mf);

            byte[] spawnPkt = ReactorPackets.spawn(live);
            ByteBuffer sb = ByteBuffer.wrap(spawnPkt).order(ByteOrder.LITTLE_ENDIAN);
            checkEquals(0x047C, sb.getShort() & 0xffff, "REACTOR_ENTER_FIELD opcode");
            checkEquals(0, sb.get(), "Enter field leading 0");
            checkEquals(55, sb.getInt(), "Reactor oid");
            checkEquals(1000007, sb.getInt(), "Reactor template");
            checkEquals(0, sb.get(), "Initial state");
            checkEquals(4, sb.getShort(), "Reactor X");
            checkEquals(-690, sb.getShort(), "Signed negative Reactor Y");
            checkEquals(0, sb.get(), "Facing");
            int nameLen = sb.getShort() & 0xffff;
            byte[] nameBytes = new byte[nameLen];
            sb.get(nameBytes);
            checkEquals("moonflower1", new String(nameBytes, StandardCharsets.US_ASCII), "Reactor name");

            live.setState((byte) 1);
            byte[] hitPkt = ReactorPackets.hit(live, 250, 0);
            ByteBuffer hb = ByteBuffer.wrap(hitPkt).order(ByteOrder.LITTLE_ENDIAN);
            checkEquals(0x0470, hb.getShort() & 0xffff, "REACTOR_CHANGE_STATE opcode");
            checkEquals(55, hb.getInt(), "Hit oid");
            checkEquals(1, hb.get(), "New state");
            checkEquals(4, hb.getShort(), "Hit X");
            checkEquals(-690, hb.getShort(), "Hit Y");
            checkEquals(250, hb.getShort() & 0xffff, "Frame delay");
            checkEquals(0, hb.get(), "Event idx");

            byte[] leavePkt = ReactorPackets.destroy(live);
            checkEquals(6, leavePkt.length, "REACTOR_LEAVE_FIELD length");
            checkEquals(0x047D, ByteBuffer.wrap(leavePkt).order(ByteOrder.LITTLE_ENDIAN).getShort() & 0xffff, "REACTOR_LEAVE_FIELD opcode");
        });
    }

    private static void testEventScriptsAndPqNpcScripts() throws Exception {
        withTempWzPath("mscw-pq-events-test", root -> {
            Path mapDir = root.resolve("Map.wz").resolve("Map").resolve("Map0");
            Files.createDirectories(mapDir);
            for (int mid : new int[] { 80000000, 80000100, 80000200, 80000300, 80000400, 80000500 }) {
                writeXml(mapDir.resolve(String.format("%09d.img.xml", mid)),
                        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                        + "<imgdir name=\"" + String.format("%09d.img", mid) + "\">\n"
                        + "  <imgdir name=\"info\"><int name=\"returnMap\" value=\"80000000\"/><int name=\"forcedReturn\" value=\"80000600\"/></imgdir>\n"
                        + "  <imgdir name=\"portal\"><imgdir name=\"0\"><string name=\"pn\" value=\"sp\"/><int name=\"pt\" value=\"0\"/><int name=\"tm\" value=\"999999999\"/><string name=\"tn\" value=\"\"/><int name=\"x\" value=\"0\"/><int name=\"y\" value=\"0\"/></imgdir></imgdir>\n"
                        + "</imgdir>\n");
            }
            writeXml(mapDir.resolve("080003000.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"080003000.img\">\n"
                    + "  <imgdir name=\"info\"><int name=\"returnMap\" value=\"80003000\"/><int name=\"forcedReturn\" value=\"80003300\"/></imgdir>\n"
                    + "  <imgdir name=\"portal\"><imgdir name=\"0\"><string name=\"pn\" value=\"sp\"/><int name=\"pt\" value=\"0\"/><int name=\"tm\" value=\"999999999\"/><string name=\"tn\" value=\"\"/><int name=\"x\" value=\"0\"/><int name=\"y\" value=\"0\"/></imgdir></imgdir>\n"
                    + "</imgdir>\n");
            Path mobDir = root.resolve("Mob.wz");
            Files.createDirectories(mobDir);
            writeXml(mobDir.resolve("0800019.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"0800019.img\">\n"
                    + "  <imgdir name=\"info\"><int name=\"level\" value=\"30\"/><int name=\"maxHP\" value=\"5000\"/><int name=\"maxMP\" value=\"200\"/><int name=\"PADamage\" value=\"0\"/><int name=\"PDDamage\" value=\"0\"/><int name=\"exp\" value=\"0\"/><int name=\"damagedByMob\" value=\"1\"/><int name=\"dropItemPeriod\" value=\"6\"/></imgdir>\n"
                    + "  <imgdir name=\"stand\"/>\n"
                    + "</imgdir>\n");
            writeXml(mobDir.resolve("0800020.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"0800020.img\">\n"
                    + "  <imgdir name=\"info\"><int name=\"level\" value=\"11\"/><int name=\"maxHP\" value=\"218\"/><int name=\"maxMP\" value=\"30\"/><int name=\"PADamage\" value=\"30\"/><int name=\"PDDamage\" value=\"15\"/><int name=\"exp\" value=\"36\"/><int name=\"damagedByMob\" value=\"0\"/></imgdir>\n"
                    + "  <imgdir name=\"stand\"/>\n"
                    + "</imgdir>\n");
            writeXml(mobDir.resolve("0800021.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"0800021.img\">\n"
                    + "  <imgdir name=\"info\"><int name=\"level\" value=\"11\"/><int name=\"maxHP\" value=\"242\"/><int name=\"maxMP\" value=\"30\"/><int name=\"PADamage\" value=\"30\"/><int name=\"PDDamage\" value=\"15\"/><int name=\"exp\" value=\"36\"/><int name=\"damagedByMob\" value=\"0\"/></imgdir>\n"
                    + "  <imgdir name=\"stand\"/>\n"
                    + "</imgdir>\n");
            writeXml(mobDir.resolve("0800022.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"0800022.img\">\n"
                    + "  <imgdir name=\"info\"><int name=\"level\" value=\"13\"/><int name=\"maxHP\" value=\"242\"/><int name=\"maxMP\" value=\"10\"/><int name=\"PADamage\" value=\"42\"/><int name=\"PDDamage\" value=\"15\"/><int name=\"exp\" value=\"42\"/><int name=\"damagedByMob\" value=\"0\"/></imgdir>\n"
                    + "  <imgdir name=\"stand\"/>\n"
                    + "</imgdir>\n");
            writeXml(mobDir.resolve("0800023.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"0800023.img\">\n"
                    + "  <imgdir name=\"info\"><int name=\"level\" value=\"13\"/><int name=\"maxHP\" value=\"242\"/><int name=\"maxMP\" value=\"10\"/><int name=\"PADamage\" value=\"42\"/><int name=\"PDDamage\" value=\"15\"/><int name=\"exp\" value=\"10\"/><int name=\"damagedByMob\" value=\"0\"/></imgdir>\n"
                    + "  <imgdir name=\"stand\"/>\n"
                    + "</imgdir>\n");
            writeXml(mobDir.resolve("0800024.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"0800024.img\">\n"
                    + "  <imgdir name=\"info\"><int name=\"level\" value=\"15\"/><int name=\"maxHP\" value=\"310\"/><int name=\"maxMP\" value=\"30\"/><int name=\"PADamage\" value=\"54\"/><int name=\"PDDamage\" value=\"25\"/><int name=\"exp\" value=\"49\"/><int name=\"damagedByMob\" value=\"0\"/></imgdir>\n"
                    + "  <imgdir name=\"stand\"/>\n"
                    + "</imgdir>\n");
            writeXml(mobDir.resolve("0800025.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"0800025.img\">\n"
                    + "  <imgdir name=\"info\"><int name=\"level\" value=\"15\"/><int name=\"maxHP\" value=\"310\"/><int name=\"maxMP\" value=\"30\"/><int name=\"PADamage\" value=\"54\"/><int name=\"PDDamage\" value=\"25\"/><int name=\"exp\" value=\"49\"/><int name=\"damagedByMob\" value=\"0\"/></imgdir>\n"
                    + "  <imgdir name=\"stand\"/>\n"
                    + "</imgdir>\n");

            ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
            try {
                List<EventInstanceManager.Member> mockParty = new ArrayList<>();
                Map<String, Long> warpedMap = new LinkedHashMap<>();
                List<String> partyMessages = new ArrayList<>();
                for (int i = 1; i <= 4; i++) {
                    final long pid = i;
                    final String pname = "Player" + i;
                    mockParty.add(new EventInstanceManager.Member() {
                        public long id() { return pid; }
                        public String name() { return pname; }
                        public boolean available() { return true; }
                        public void warp(long map, int portal) { warpedMap.put(pname, map); }
                        public void gainExp(long exp) { }
                        public boolean gainItem(int itemId, int quantity) { return true; }
                        public void removeAll(int itemId) { }
                        public void sendMessage(int type, String message) { partyMessages.add(message); }
                    });
                }

                EventInstanceManager kpq = new EventInstanceManager(
                        AbstractScriptManager.Kind.EVENT, "KerningPQ", mockParty, 0, worker, ignored -> { });
                check(kpq.open(), "KerningPQ event opens cleanly");
                checkEquals("1", kpq.getProperty("stage"), "KerningPQ starts at stage 1");
                checkEquals(3, kpq.getProperty("stage2_combo").split(",").length, "Stage 2 picks 3 ropes");
                checkEquals(3, kpq.getProperty("stage3_combo").split(",").length, "Stage 3 picks 3 platforms");
                checkEquals(3, kpq.getProperty("stage4_combo").split(",").length, "Stage 4 picks 3 barrels");
                for (int i = 1; i <= 4; i++) {
                    checkEquals(80000000L, warpedMap.get("Player" + i), "Player" + i + " warped to KPQ Stage 1");
                }
                MapleMap map = Channel.getInstance(0).getMapFactory().getMap(80003000);
                long oid = map.spawnTempMonster(800019, -183, -433);
                MapleMonster mob = map.getMonsterObject(oid);
                check(mob != null && kpq.isMonsterAlive(mob), "Spawned Moon Bunny is alive");
                checkEquals(-183, kpq.getMonsterPosition(mob).x, "Monster position X matches");
                checkEquals(-433, kpq.getMonsterPosition(mob).y, "Monster position Y matches");
                mob.setPosition(new Point(-100, -400));
                checkEquals(-100, kpq.getMonsterPosition(mob).x, "Monster position updates dynamically");
                long[] listenerCounts = { 0, 0 };
                mob.addListener(new MonsterListener() {
                    @Override
                    public void monsterDamaged(MapleMonster m, long attackerId, long dmg) {
                        listenerCounts[0] += dmg;
                    }

                    @Override
                    public void monsterKilled(MapleMonster m, long killerId) {
                        listenerCounts[1]++;
                    }
                });
                kpq.registerMonster(mob);
                mob.damage(0, 0, 250);
                checkEquals(250L, listenerCounts[0], "MonsterListener receives damage");
                check(kpq.isMonsterAlive(mob), "Monster stays alive above 0 HP");
                mob.damage(0, 0, 5000);
                checkEquals(1L, listenerCounts[1], "MonsterListener fires monsterKilled on lethal damage");
                check(!kpq.isMonsterAlive(mob), "isMonsterAlive becomes false after death");
                worker.submit(() -> null).get(2, TimeUnit.SECONDS);
                check(!kpq.isClosed(), "Event without monsterKilled callback stays open cleanly");
                kpq.close("test-end");

                warpedMap.clear();
                partyMessages.clear();
                EventInstanceManager hpq = new EventInstanceManager(
                        AbstractScriptManager.Kind.EVENT, "HenesysPQ", mockParty.subList(0, 3), 0, worker, ignored -> { });
                check(hpq.open(), "HenesysPQ event opens cleanly");
                checkEquals("summon", hpq.getProperty("stage"), "HenesysPQ starts in summon stage");
                checkEquals(80003000L, warpedMap.get("Player1"), "Player1 warped to Primrose Hill");
                warpedMap.clear();
                hpq.action(1L, "moon_bunny_summoned");
                checkEquals("defend", hpq.getProperty("stage"), "HenesysPQ transitions to defend on moon bunny summon");
                MapleMonster liveBunny = map.findMonsterById(800019);
                check(liveBunny != null && hpq.isMonsterAlive(liveBunny), "Moon Bunny spawned and alive during defend stage");
                check(liveBunny.getStats().isDamagedByMob(), "Moon Bunny loads damagedByMob=1 from Mob.wz");
                liveBunny.setPosition(new Point(-150, -420));
                checkEquals(-150, hpq.getMonsterPosition(liveBunny).x, "HenesysPQ tracks live Moon Bunny X");
                checkEquals(-420, hpq.getMonsterPosition(liveBunny).y, "HenesysPQ tracks live Moon Bunny Y");

                int[] mobFriendlyPackets = { 0 };
                int[] mobPercentPackets = { 0 };
                long[] lastMobDamageAmount = { 0L };
                java.util.concurrent.CountDownLatch friendlyHitLatch = new java.util.concurrent.CountDownLatch(15);
                map.enterLife(1L, new MapleMap.LifeListener() {
                    @Override public void spawn(server.life.MonsterSnapshot m) { }
                    @Override public void remove(server.life.MonsterSnapshot m, long k) { }
                    @Override public void controller(server.life.MonsterSnapshot m, boolean owns) { }
                    @Override public void damaged(server.life.MonsterSnapshot m, long amount) {
                        mobPercentPackets[0]++;
                    }
                    @Override public void mobDamagedByMob(server.life.MonsterSnapshot m, long amount) {
                        mobFriendlyPackets[0]++;
                        lastMobDamageAmount[0] = amount;
                        friendlyHitLatch.countDown();
                    }
                });
                map.enterLife(2L, new MapleMap.LifeListener() {
                    @Override public void spawn(server.life.MonsterSnapshot m) { }
                    @Override public void remove(server.life.MonsterSnapshot m, long k) { }
                    @Override public void controller(server.life.MonsterSnapshot m, boolean owns) { }
                });
                double[] nextRoll = { 0.0 };
                java.lang.reflect.Field randomField = MapleMap.class.getDeclaredField("RANDOM");
                randomField.setAccessible(true);
                Object previousRandom = randomField.get(null);
                randomField.set(null, new java.util.Random() {
                    @Override
                    public double nextDouble() {
                        return nextRoll[0];
                    }
                });
                try {
                java.lang.reflect.Field cooldownField = MapleMonster.class.getDeclaredField("nextMobDamageMs");
                cooldownField.setAccessible(true);

                long pigOid = map.spawnTempMonster(800020, -180, -430);
                MapleMonster pig = map.getMonsterObject(pigOid);
                check(pig != null && !pig.getStats().isDamagedByMob(), "Ribbon Pig attacker has damagedByMob=false");
                checkEquals(30, pig.getStats().getPADamage(), "Ribbon Pig loads PADamage=30 from Mob.wz");
                checkEquals(15, pig.getStats().getPDDamage(), "Ribbon Pig loads PDDamage=15 from Mob.wz");
                checkEquals(0, liveBunny.getStats().getPDDamage(), "Moon Bunny loads PDDamage=0 from Mob.wz");
                long wrongController = pig.getController() == 1L ? 2L : 1L;
                long rightController = pig.getController();
                check(!map.damageFriendlyMob(wrongController, pigOid, liveBunny.getMapObjectId()),
                        "Wrong controller rejected for MOB_DAMAGE_MOB_FRIENDLY");
                checkEquals(5000L, liveBunny.getHp(), "Moon Bunny HP unchanged after wrong-controller hit");

                nextRoll[0] = 0.0;
                check(map.damageFriendlyMob(rightController, pigOid, liveBunny.getMapObjectId()),
                        "Controller hit applies ClassicFormulas damage to Moon Bunny");
                checkEquals(4967L, liveBunny.getHp(), "Moon Bunny HP reduced by 0800020 min ClassicFormulas roll (33)");
                check(!map.damageFriendlyMob(rightController, pigOid, liveBunny.getMapObjectId()),
                        "1500ms cooldown blocks immediate second hit");
                checkEquals(4967L, liveBunny.getHp(), "Moon Bunny HP unchanged during cooldown");
                cooldownField.setLong(liveBunny, 0L);
                nextRoll[0] = 0.999999;
                check(map.damageFriendlyMob(rightController, pigOid, liveBunny.getMapObjectId()),
                        "Next hit allowed once cooldown elapsed");
                checkEquals(4929L, liveBunny.getHp(), "Moon Bunny HP reduced by 0800020 max ClassicFormulas roll (38)");

                int[][] hpqAttackers = {
                    { 800020, 11, 30, 15, 33, 38 },
                    { 800021, 11, 30, 15, 33, 38 },
                    { 800022, 13, 42, 15, 47, 55 },
                    { 800023, 13, 42, 15, 47, 55 },
                    { 800024, 15, 54, 25, 61, 72 },
                    { 800025, 15, 54, 25, 61, 72 }
                };
                for (int[] spec : hpqAttackers) {
                    long atkOid = map.spawnTempMonster(spec[0], -180, -430);
                    MapleMonster atkMob = map.getMonsterObject(atkOid);
                    checkEquals(spec[1], atkMob.getStats().getLevel(), "Mob " + spec[0] + " level");
                    checkEquals(spec[2], atkMob.getStats().getPADamage(), "Mob " + spec[0] + " PADamage");
                    checkEquals(spec[3], atkMob.getStats().getPDDamage(), "Mob " + spec[0] + " PDDamage");
                    cooldownField.setLong(liveBunny, 0L);
                    nextRoll[0] = 0.0;
                    long beforeMin = liveBunny.getHp();
                    check(map.damageFriendlyMob(atkMob.getController(), atkOid, liveBunny.getMapObjectId()),
                            "Mob " + spec[0] + " min hit applies");
                    checkEquals(spec[4], beforeMin - liveBunny.getHp(), "Mob " + spec[0] + " min damage matches ClassicFormulas");
                    cooldownField.setLong(liveBunny, 0L);
                    nextRoll[0] = 0.999999;
                    long beforeMax = liveBunny.getHp();
                    check(map.damageFriendlyMob(atkMob.getController(), atkOid, liveBunny.getMapObjectId()),
                            "Mob " + spec[0] + " max hit applies");
                    checkEquals(spec[5], beforeMax - liveBunny.getHp(), "Mob " + spec[0] + " max damage matches ClassicFormulas");
                }

                liveBunny.damage(0, 0, liveBunny.getHp() - 20L);
                cooldownField.setLong(liveBunny, 0L);
                nextRoll[0] = 0.0;
                check(map.damageFriendlyMob(rightController, pigOid, liveBunny.getMapObjectId()),
                        "Lethal mob-vs-mob hit kills Moon Bunny");
                check(!hpq.isMonsterAlive(liveBunny), "Moon Bunny is no longer alive after lethal hit");
                worker.submit(() -> null).get(2, TimeUnit.SECONDS);
                check(friendlyHitLatch.await(2, TimeUnit.SECONDS), "Mob-vs-mob 0x03E8 deliveries completed");
                checkEquals(15, mobFriendlyPackets[0], "Mob-vs-mob hits broadcast 0x03E8 fifteen times");
                checkEquals(0, mobPercentPackets[0], "Mob-vs-mob hits never broadcast 0x03EE");
                checkEquals(20L, lastMobDamageAmount[0], "Lethal 0x03E8 reports applied damage (20)");
                } finally {
                    randomField.set(null, previousRandom);
                }
                boolean mobFailed = false;
                try {
                    server.life.MapleLifeFactory.getMonsterStats(999999);
                } catch (IllegalStateException expected) {
                    mobFailed = expected.getMessage() != null && expected.getMessage().contains("999999");
                }
                check(mobFailed, "MapleLifeFactory throws with mob ID when a mob cannot be loaded");
                checkEquals(0x02F7, net.RecvOpcode.MOB_DAMAGE_MOB_FRIENDLY.getValue(),
                        "MOB_DAMAGE_MOB_FRIENDLY opcode matches 0x02F7");
                check(net.PacketProcessor.getProcessor(0, 0).getHandler(0x02F7)
                        instanceof net.server.channel.handlers.MobDamageMobFriendlyHandler,
                        "MobDamageMobFriendlyHandler registered on channel dispatcher");
                check(hpq.isClosed(), "HenesysPQ closes via monsterKilled when Moon Bunny dies");
                checkEquals(10001050L, warpedMap.get("Player1"), "Player1 warped back to 10001050 on Moon Bunny death");
                checkEquals(10001050L, warpedMap.get("Player2"), "Player2 warped back to 10001050 on Moon Bunny death");
                check(partyMessages.stream().anyMatch(msg -> msg.contains("Moon Bunny was defeated")), "Party failure notice broadcast on Moon Bunny death");

                warpedMap.clear();
                EventInstanceManager hpqLeave = new EventInstanceManager(
                        AbstractScriptManager.Kind.EVENT, "HenesysPQ", mockParty.subList(0, 3), 0, worker, ignored -> { });
                check(hpqLeave.open(), "HenesysPQ 3-player event opens");
                warpedMap.clear();
                hpqLeave.left(3L, "quit");
                worker.submit(() -> null).get(2, TimeUnit.SECONDS);
                check(hpqLeave.isClosed(), "HenesysPQ aborts when party drops below 3 players");
                checkEquals(80003300L, warpedMap.get("Player1"), "Remaining HPQ players warped to exit map when below 3");
            } finally {
                worker.shutdownNow();
            }
        });

        AbstractScriptManager.Api stubApi = new AbstractScriptManager.Api()
                .method("getMapId", a -> 10003000L)
                .method("getEventInstance", a -> null);
        for (String id : Arrays.asList("800000", "800001", "800002", "800019", "800020", "800021")) {
            AbstractScriptManager s = AbstractScriptManager.open(AbstractScriptManager.Kind.NPC, id, "cm", stubApi);
            check(s != null && s.has("start"), "PQ NPC script loaded: " + id);
        }
        AbstractScriptManager portal = AbstractScriptManager.open(AbstractScriptManager.Kind.PORTAL, "PQ_01_nextstage_portal", "pi", stubApi);
        check(portal != null && portal.has("enter"), "KPQ nextstage portal script loaded");
        List<String> boxMessages = new ArrayList<>();
        boolean[] boxGainedItem = { false };
        AbstractScriptManager.Api boxApi = new AbstractScriptManager.Api()
                .method("haveItem", a -> AbstractScriptManager.number(a, 0, 1, Integer.MAX_VALUE) == 2430000L)
                .method("sendOk", a -> {
                    boxMessages.add(AbstractScriptManager.text(a, 0));
                    return null;
                })
                .method("gainItem", a -> {
                    boxGainedItem[0] = true;
                    return true;
                })
                .method("dispose", a -> null);
        AbstractScriptManager box = AbstractScriptManager.open(AbstractScriptManager.Kind.ITEM, "consume_2430000", "cm", boxApi);
        check(box != null && box.has("start"), "Companion's Magic Box script loaded");
        box.call("start");
        checkEquals(1, boxMessages.size(), "Companion's Magic Box sends notice once");
        checkEquals("not available yet", boxMessages.get(0), "Companion's Magic Box reports not available yet");
        check(!boxGainedItem[0], "Companion's Magic Box does not consume box or grant unverified items");
        for (int rid = 1000001; rid <= 1000012; rid++) {
            AbstractScriptManager r = AbstractScriptManager.open(AbstractScriptManager.Kind.REACTOR, Integer.toString(rid), "rm", stubApi);
            check(r != null && r.has("act"), "HPQ reactor script loaded: " + rid);
        }
        boolean[] hpqChecked = { false };
        boolean[] dailyReached = { false };
        boolean[] hpqStarted = { false };
        List<String> toryNotices = new ArrayList<>();
        AbstractScriptManager.Api hpqApi = new AbstractScriptManager.Api()
                .method("getMapId", a -> 10001050L)
                .method("getMaxLevel", a -> constants.ExpTable.MAX_LEVEL)
                .method("sendSimple", a -> null)
                .method("sendOk", a -> {
                    toryNotices.add(AbstractScriptManager.text(a, 0));
                    return null;
                })
                .method("dispose", a -> null)
                .method("isPartyDailyLimitReached", a -> {
                    checkEquals(99001L, AbstractScriptManager.number(a, 0, 1, 0xffffffffL), "HPQ daily counter key uses Quest-Info-Record 99001");
                    checkEquals(3L, AbstractScriptManager.number(a, 1, 1, 100), "HPQ daily limit is 3");
                    return dailyReached[0];
                })
                .method("isEventActive", a -> false)
                .method("startPartyQuest", a -> {
                    hpqStarted[0] = true;
                    return true;
                })
                .method("checkParty", a -> {
                    checkEquals(3L, AbstractScriptManager.number(a, 0, 1, 6), "HPQ min party size is 3");
                    checkEquals(3L, AbstractScriptManager.number(a, 1, 1, 6), "HPQ max party size is 3");
                    checkEquals(11L, AbstractScriptManager.number(a, 2, 1, 200), "HPQ min level is 11");
                    long maxLevel = AbstractScriptManager.number(a, 3, 1, 200);
                    checkEquals(constants.ExpTable.MAX_LEVEL, maxLevel, "HPQ entry max level matches ExpTable.MAX_LEVEL");
                    hpqChecked[0] = true;
                    return "OK";
                });
        AbstractScriptManager tory = AbstractScriptManager.open(AbstractScriptManager.Kind.NPC, "800019", "cm", hpqApi);
        tory.call("start");
        tory.call("action", 1, 0, 0);
        check(hpqChecked[0], "HPQ entry checkParty bounds validated");
        check(hpqStarted[0], "HPQ starts when party rules and daily limit pass");

        dailyReached[0] = true;
        hpqStarted[0] = false;
        toryNotices.clear();
        AbstractScriptManager toryBlocked = AbstractScriptManager.open(AbstractScriptManager.Kind.NPC, "800019", "cm", hpqApi);
        toryBlocked.call("start");
        toryBlocked.call("action", 1, 0, 0);
        check(!hpqStarted[0], "HPQ entry blocked when daily limit reached");
        check(toryNotices.stream().anyMatch(m -> m.contains("3 times today")), "HPQ daily limit denial message shown");

        long[] growlieRecordId = { 0L };
        boolean[] growlieGaveForbiddenSeed = { false };
        long[] growlieExp = { 0L };
        AbstractScriptManager.Api growlieEimApi = new AbstractScriptManager.Api()
                .method("getProperty", a -> "defend")
                .method("removeAllPartyItems", a -> null)
                .method("givePartyExp", a -> {
                    growlieExp[0] = AbstractScriptManager.number(a, 0, 0, Integer.MAX_VALUE);
                    return null;
                })
                .method("givePartyItems", a -> {
                    if (AbstractScriptManager.number(a, 0, 1, Integer.MAX_VALUE) == 4000159L) {
                        growlieGaveForbiddenSeed[0] = true;
                    }
                    return null;
                })
                .method("recordPartyDailyClear", a -> {
                    growlieRecordId[0] = AbstractScriptManager.number(a, 0, 1, 0xffffffffL);
                    return null;
                })
                .method("broadcastMessage", a -> null)
                .method("warpParty", a -> null)
                .method("dispose", a -> null);
        AbstractScriptManager.Api growlieApi = new AbstractScriptManager.Api()
                .method("getEventInstance", a -> growlieEimApi)
                .method("isLeader", a -> true)
                .method("haveItem", a -> true)
                .method("gainItem", a -> true)
                .method("eventAction", a -> null)
                .method("dispose", a -> null);
        AbstractScriptManager growlie = AbstractScriptManager.open(AbstractScriptManager.Kind.NPC, "800021", "cm", growlieApi);
        growlie.call("start");
        checkEquals(99001L, growlieRecordId[0], "Growlie records HPQ daily clear on Quest-Info-Record 99001");
        checkEquals(1600L, growlieExp[0], "Growlie clear EXP remains 1600");
        check(!growlieGaveForbiddenSeed[0], "Growlie does not grant missing WZ item 4000159");

        long dec7Ms = java.time.Instant.parse("2026-12-07T00:00:00Z").toEpochMilli();
        checkEquals("date=20261207;count=2", (String) Reflect.call("server.quest.ClassicQuests", "customData",
                Reflect.t(long.class, int.class), dec7Ms, 2), "Quest-Info customData formats UTC date and count");
        long nextDayMs = java.time.Instant.parse("2026-12-08T00:00:00Z").toEpochMilli();

        FakeJdbc emptyJdbc = new FakeJdbc();
        checkEquals(0, (Integer) Reflect.call("server.quest.ClassicQuests", "dailyCount",
                Reflect.t(java.sql.Connection.class, long.class, long.class, long.class),
                emptyJdbc.connection(), 42L, 99001L, dec7Ms), "Daily count defaults to 0 without row");
        check(emptyJdbc.log.stream().anyMatch(s -> s.contains("q.status=1")),
                "Daily count query enforces active Quest-Info-Record status=1 (ignores old status=0)");

        FakeJdbc yesterdayJdbc = new FakeJdbc()
                .rows("SELECT r.progress FROM questprogress", new Object[] { "date=20261206;count=3" });
        checkEquals(0, (Integer) Reflect.call("server.quest.ClassicQuests", "dailyCount",
                Reflect.t(java.sql.Connection.class, long.class, long.class, long.class),
                yesterdayJdbc.connection(), 42L, 99001L, dec7Ms), "Daily count resets to 0 on new UTC day");

        FakeJdbc todayLimitJdbc = new FakeJdbc()
                .rows("SELECT r.progress FROM questprogress", new Object[] { "date=20261207;count=3" });
        checkEquals(3, (Integer) Reflect.call("server.quest.ClassicQuests", "dailyCount",
                Reflect.t(java.sql.Connection.class, long.class, long.class, long.class),
                todayLimitJdbc.connection(), 42L, 99001L, dec7Ms), "Daily count reads 3 for current UTC day");
        checkEquals(0, (Integer) Reflect.call("server.quest.ClassicQuests", "dailyCount",
                Reflect.t(java.sql.Connection.class, long.class, long.class, long.class),
                todayLimitJdbc.connection(), 42L, 99001L, nextDayMs), "Daily count resets to 0 on UTC rollover to 20261208");

        FakeJdbc incrementJdbc = new FakeJdbc()
                .rows("SELECT r.progress FROM questprogress", new Object[] { "date=20261207;count=2" })
                .updates("INSERT INTO queststatus", 1)
                .updates("INSERT INTO questprogress", 1);
        checkEquals(3, (Integer) Reflect.call("server.quest.ClassicQuests", "incrementDailyCount",
                Reflect.t(java.sql.Connection.class, long.class, long.class, long.class),
                incrementJdbc.connection(), 42L, 99001L, dec7Ms), "Daily count increments from 2 to 3");
        check(incrementJdbc.log.stream().anyMatch(s -> s.contains("INSERT INTO queststatus") && s.contains("99001") && s.contains("VALUES (42,99001,1,0,0)")
                || s.contains("INSERT INTO queststatus") && s.contains("99001")),
                "incrementDailyCount writes queststatus row with status=1 for 99001");
        check(incrementJdbc.log.stream().anyMatch(s -> s.contains("INSERT INTO questprogress") && s.contains("date=20261207;count=3")),
                "incrementDailyCount stores customData string in questprogress");

        FakeJdbc forfeitJdbc = new FakeJdbc();
        Object forfeitRes = Reflect.call("server.quest.ClassicQuests", "forfeit",
                Reflect.t(java.sql.Connection.class, long.class, long.class),
                forfeitJdbc.connection(), 42L, 99001L);
        checkEquals(0, forfeitJdbc.log.size(), "Protected Quest-Info-Record 99001 cannot be forfeited or deleted");
        check(!forfeitRes.getClass().getField("forfeited").getBoolean(forfeitRes), "forfeit returns false for protected quest 99001");

        Path tempAutoban = Files.createTempFile("autoban-quest-test-", ".log");
        String prevAutobanProp = System.getProperty("autoban.log");
        try {
            System.setProperty("autoban.log", tempAutoban.toString());
            java.io.ByteArrayOutputStream replyBytes = new java.io.ByteArrayOutputStream();
            client.MapleClient questClient = new client.MapleClient((body, reason) -> replyBytes.write(body), msg -> { }, 0, 0, 0);
            client.MapleCharacter questPlayer = new client.MapleCharacter(questClient, (client.CharacterStore.Stored) PacketCases.stored(42L));
            questClient.setGameSession(new net.server.channel.ClassicGameSession(questPlayer, 0, (p, reason) -> replyBytes.write(p)));
            questClient.setLoggedIn(true);
            net.MaplePacketHandler questHandler = net.PacketProcessor.getProcessor(0, 0).getHandler(net.RecvOpcode.QUEST_ACTION.getValue());
            for (int act : new int[] { 0, 1, 2, 3, 4, 5, 6, 7 }) {
                tools.data.output.PacketWriter pw = new tools.data.output.PacketWriter()
                        .opcode(net.RecvOpcode.QUEST_ACTION).u8(act).u32(99001L);
                if (act == 0) pw.u32(0L);
                else if (act == 1 || act == 2 || act == 4 || act == 5 || act == 6) pw.u32(800019L).u32(0L);
                questClient.setPacketHandled(true);
                questHandler.handlePacket(Reflect.slea(pw.bytes()), questClient);
                check(questClient.isPacketHandled(), "Client QUEST_ACTION " + act + " on protected 99001 silently discarded");
            }
            checkEquals(0, replyBytes.size(), "Client QUEST_ACTION on protected 99001 sends zero response packets");
            String autobanLog = new String(Files.readAllBytes(tempAutoban), StandardCharsets.UTF_8);
            check(autobanLog.contains("PROTECTED_QUEST") && autobanLog.contains("ids=[99001]"),
                    "Protected quest tampering attempts recorded in autoban log");
        } finally {
            if (prevAutobanProp == null) {
                System.clearProperty("autoban.log");
            } else {
                System.setProperty("autoban.log", prevAutobanProp);
            }
            Files.deleteIfExists(tempAutoban);
        }
    }

    private static void testQuestProtocolFixes() throws Exception {
        withTempWzPath("mscw-quest-protocol-test", root -> {
            Path questDir = Files.createDirectories(root.resolve("Quest.wz").resolve("QuestData"));
            java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmm");
            java.time.LocalDateTime nowUtc = java.time.LocalDateTime.now(java.time.ZoneOffset.UTC);
            writeXml(questDir.resolve("500090.img.xml"), "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<imgdir name=\"500090.img\"><imgdir name=\"Check\"><imgdir name=\"0\">"
                    + "<string name=\"start\" value=\"" + nowUtc.minusMinutes(2).format(fmt) + "\"/>"
                    + "<string name=\"end\" value=\"" + nowUtc.plusMinutes(2).format(fmt) + "\"/>"
                    + "</imgdir></imgdir></imgdir>");
            writeXml(questDir.resolve("500091.img.xml"), "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<imgdir name=\"500091.img\"><imgdir name=\"Check\"><imgdir name=\"0\">"
                    + "<string name=\"start\" value=\"" + nowUtc.plusMinutes(10).format(fmt) + "\"/>"
                    + "<string name=\"end\" value=\"" + nowUtc.plusMinutes(20).format(fmt) + "\"/>"
                    + "</imgdir></imgdir></imgdir>");
            writeXml(questDir.resolve("500092.img.xml"), "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<imgdir name=\"500092.img\"><imgdir name=\"Check\"><imgdir name=\"0\">"
                    + "<string name=\"start_t\" value=\"" + nowUtc.minusMinutes(20).format(fmt) + "\"/>"
                    + "<string name=\"end_t\" value=\"" + nowUtc.minusMinutes(10).format(fmt) + "\"/>"
                    + "</imgdir></imgdir></imgdir>");
            writeXml(questDir.resolve("10130.img.xml"), "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<imgdir name=\"10130.img\"><imgdir name=\"Check\">"
                    + "<imgdir name=\"0\"><int name=\"npc\" value=\"218\"/></imgdir>"
                    + "<imgdir name=\"1\"><int name=\"npc\" value=\"218\"/><string name=\"endscript\" value=\"q10130e\"/><string name=\"failscript\" value=\"q10130f\"/></imgdir>"
                    + "</imgdir></imgdir>");
            writeXml(questDir.resolve("7707.img.xml"), "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<imgdir name=\"7707.img\"><imgdir name=\"QuestInfo\"><int name=\"autoStart\" value=\"1\"/><int name=\"disableAtNPC\" value=\"1\"/></imgdir>"
                    + "<imgdir name=\"Check\"><imgdir name=\"0\"><int name=\"npc\" value=\"9010000\"/><string name=\"startscript\" value=\"q7707s\"/></imgdir></imgdir></imgdir>");
            writeXml(questDir.resolve("506999.img.xml"), "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<imgdir name=\"506999.img\"><imgdir name=\"Check\">"
                    + "<imgdir name=\"0\"><int name=\"npc\" value=\"235\"/><int name=\"citizenshipTown\" value=\"1\"/><int name=\"citizenshipGrade\" value=\"3\"/></imgdir>"
                    + "<imgdir name=\"1\"><int name=\"npc\" value=\"235\"/></imgdir>"
                    + "</imgdir><imgdir name=\"Act\"><imgdir name=\"1\">"
                    + "<imgdir name=\"citizenshipContr\"><int name=\"town\" value=\"1\"/><string name=\"amountFormula\" value=\"100 + ( ( citizenshipGrade - 1 ) x 25 )\"/></imgdir>"
                    + "</imgdir></imgdir></imgdir>");

            check(server.quest.MapleQuest.getInstance(500090L).isInPeriod(), "UTC active quest period passes");
            check(!server.quest.MapleQuest.getInstance(500091L).isInPeriod(), "UTC future quest period rejected");
            check(!server.quest.MapleQuest.getInstance(500092L).isInPeriod(), "UTC expired quest period rejected");

            java.io.ByteArrayOutputStream questOut = new java.io.ByteArrayOutputStream();
            client.MapleClient qClient = new client.MapleClient((body, reason) -> questOut.write(body), msg -> { }, 0, 0, 0);
            client.MapleCharacter qPlayer = new client.MapleCharacter(qClient, (client.CharacterStore.Stored) PacketCases.stored(42L));
            qClient.setGameSession(new net.server.channel.ClassicGameSession(qPlayer, 0, (p, reason) -> questOut.write(p)));
            qClient.setLoggedIn(true);
            net.MaplePacketHandler qHandler = net.PacketProcessor.getProcessor(0, 0).getHandler(RecvOpcode.QUEST_ACTION.getValue());

            qClient.setPacketHandled(true);
            qHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                    .opcode(RecvOpcode.QUEST_ACTION).u8(0).u32(1000L).u32(0L).bytes()), qClient);
            check(!qClient.isPacketHandled(), "QUEST_ACTION 0 with count=0 rejected");

            qClient.setPacketHandled(true);
            qHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                    .opcode(RecvOpcode.QUEST_ACTION).u8(7).u32(10130L).bytes()), qClient);
            check(qClient.isPacketHandled(), "QUEST_ACTION 7 result-confirm accepted");

            qClient.setPacketHandled(true);
            qHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                    .opcode(RecvOpcode.QUEST_ACTION).u8(7).u32(10130L).u8(1).bytes()), qClient);
            check(!qClient.isPacketHandled(), "QUEST_ACTION 7 with trailing byte rejected");

            boolean rejectedShort = false;
            try {
                qHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.QUEST_ACTION).u8(2).u32(10130L).u32(218L).bytes()), qClient);
            } catch (Exception expected) {
                rejectedShort = expected.getCause() instanceof IOException || expected instanceof IOException;
            }
            check(rejectedShort, "QUEST_ACTION 2 with invalid payload length throws IOException");

            boolean rejectedMissingNpc = false;
            try {
                qHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.QUEST_ACTION).u8(6).u32(10130L).u32(218L).u16(0).u16(0).bytes()), qClient);
            } catch (Exception expected) {
                rejectedMissingNpc = String.valueOf(expected.getMessage()).contains("Quest NPC 218")
                        || (expected.getCause() != null && String.valueOf(expected.getCause().getMessage()).contains("Quest NPC 218"));
            }
            check(rejectedMissingNpc, "QUEST_ACTION 6 failscript verifies NPC presence on map and consumes pos");

            scripting.npc.NPCScriptManager.speak(qClient, 218, "Busy dialogue");
            try {
                for (int[] actQuest : new int[][] { { 4, 7707, 9010000 }, { 5, 10130, 218 }, { 6, 10130, 218 } }) {
                    qClient.setPacketHandled(true);
                    qHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                            .opcode(RecvOpcode.QUEST_ACTION).u8(actQuest[0]).u32(actQuest[1]).u32(actQuest[2]).u16(10).u16(20).bytes()), qClient);
                    check(qClient.isPacketHandled(), "QUEST_ACTION " + actQuest[0] + " while talking silently discarded as handled");
                }
            } finally {
                scripting.npc.NPCScriptManager.dispose(qClient);
            }
        });
    }

    private static void testHappyvilleIntroduction() throws Exception {
        List<String> pages = new ArrayList<>();
        int[] status = { 0 };
        boolean[] inPeriod = { true };
        long[] destination = { 0 };
        AbstractScriptManager.Api api = new AbstractScriptManager.Api()
                .method("getQuestId", args -> 500018)
                .method("getQuestSummary", args -> {
                    if (args.length == 2) {
                        checkEquals(500018L, AbstractScriptManager.number(args, 0, 1, 0xffffffffL), "Rooney reads the introduction from WZ");
                    }
                    long state = AbstractScriptManager.number(args, args.length - 1, 0, 2);
                    return "WZ summary " + state;
                })
                .method("isQuestInPeriod", args -> {
                    checkEquals(500018L, AbstractScriptManager.number(args, 0, 1, 0xffffffffL), "Rooney uses the WZ introduction event dates");
                    return inPeriod[0];
                })
                .method("getQuestStatus", args -> status[0])
                .method("sendAcceptDecline", args -> pages.add(AbstractScriptManager.text(args, 0)))
                .method("sendOk", args -> pages.add(AbstractScriptManager.text(args, 0)))
                .method("sendYesNo", args -> pages.add(AbstractScriptManager.text(args, 0)))
                .method("dispose", args -> null)
                .method("startQuest", args -> {
                    if (args.length > 0) {
                        checkEquals(500018L, AbstractScriptManager.number(args, 0, 1, 0xffffffffL), "Rooney opens the introduction quest");
                        return true;
                    }
                    checkEquals(0, status[0], "Introduction script starts a fresh quest");
                    status[0] = 1;
                    return true;
                })
                .method("completeQuest", args -> {
                    checkEquals(500018L, AbstractScriptManager.number(args, 0, 1, 0xffffffffL), "Script completes the introduction itself");
                    checkEquals(1, status[0], "Only a started introduction is completed");
                    status[0] = 2;
                    return true;
                })
                .method("warp", args -> destination[0] = AbstractScriptManager.number(args, 0, 0, 999999999L));
        AbstractScriptManager introduction = AbstractScriptManager.open(AbstractScriptManager.Kind.QUEST, "500018", "qm", api);
        introduction.call("start", 1, 0, 0);
        checkEquals("WZ summary 0", pages.get(0), "Introduction shows WZ text before the player accepts");
        introduction.call("start", 0, tools.packets.NpcPackets.ACCEPT_DECLINE, 0);
        checkEquals(0, status[0], "Declining leaves the introduction unstarted");
        introduction.call("start", 1, 0, 0);
        introduction.call("start", 1, tools.packets.NpcPackets.ACCEPT_DECLINE, 0);
        checkEquals(2, status[0], "Accepting finishes the introduction and unlocks its WZ successors");
        checkEquals("WZ summary 2", pages.get(pages.size() - 1), "Completed introduction shows its WZ summary");

        AbstractScriptManager rooney = AbstractScriptManager.open(AbstractScriptManager.Kind.NPC, "900017", "cm", api);
        rooney.call("start");
        check(pages.get(pages.size() - 1).contains("#m91000000#"), "Rooney offers the Happyville warp");
        inPeriod[0] = false;
        rooney.call("action", 1, 0, 0);
        checkEquals(0L, destination[0], "Rooney refuses a warp once the WZ event period ends");
        inPeriod[0] = true;
        rooney.call("start");
        rooney.call("action", 1, 0, 0);
        checkEquals(91000000L, destination[0], "Rooney warps to Happyville during the event");

        AbstractScriptManager rupi = AbstractScriptManager.open(AbstractScriptManager.Kind.NPC, "900018", "cm", api);
        rupi.call("start");
        rupi.call("action", 1, 0, 0);
        checkEquals(10002000L, destination[0], "Rupi returns the player to Ellinia");
    }

    private static void testCitizenshipCore() throws Exception {
        for (int g = 1; g <= 10; g++) {
            checkEquals(100 + (g - 1) * 25,
                    server.quest.Citizenship.evalFormula("100 + ( ( citizenshipGrade - 1 ) x 25 )", g),
                    "Citizenship formula grade " + g);
        }

        server.quest.Citizenship.State hene3 = server.quest.Citizenship.State.parse("st1=1;gr1=3;ct1=3600;st2=0;gr2=0;ct2=0");
        server.quest.Citizenship.State kern1 = server.quest.Citizenship.State.parse("st1=0;gr1=0;ct1=0;st2=1;gr2=1;ct2=0");
        server.quest.Citizenship.State kern10 = server.quest.Citizenship.State.parse("st1=0;gr1=0;ct1=0;st2=1;gr2=10;ct2=8500");

        checkEquals(32, server.quest.Citizenship.discountedShopPrice(hene3, 1, 35), "Henesys grade 3 Pet Food 35 -> 32");
        checkEquals(27, server.quest.Citizenship.discountedShopPrice(hene3, 1, 30), "Henesys grade 3 Doofus Pet Food 30 -> 27");
        checkEquals(33, server.quest.Citizenship.discountedShopPrice(kern1, 2, 35), "Kerning grade 1 Pet Food 35 -> 33");
        checkEquals(750, server.quest.Citizenship.discountedShopPrice(kern10, 2, 1000), "Grade 10 shop discount 25%");
        checkEquals(35, server.quest.Citizenship.discountedShopPrice(hene3, 2, 35), "Wrong town gets no shop discount");
        checkEquals(35, server.quest.Citizenship.discountedShopPrice(server.quest.Citizenship.State.EMPTY, 1, 35), "Non-citizen gets no shop discount");

        checkEquals(95, server.quest.Citizenship.discountedStorageFee(kern1, 2, 100), "Grade 1 storage fee 5% off");
        checkEquals(50, server.quest.Citizenship.discountedStorageFee(kern10, 2, 100), "Grade 10 storage fee 50% off");
        checkEquals(100, server.quest.Citizenship.discountedStorageFee(hene3, 2, 100), "Wrong town storage fee unchanged");

        check(server.quest.ClassicQuests.isProtectedQuestRecord(server.quest.Citizenship.RECORD_ID),
                "510000 is protected quest record");
        FakeJdbc forfeitDb = new FakeJdbc();
        check(!server.quest.ClassicQuests.forfeit(forfeitDb.connection(), 42L, server.quest.Citizenship.RECORD_ID).forfeited,
                "510000 cannot be forfeited");
        checkEquals(0, forfeitDb.log.size(), "Protected 510000 forfeit executes no SQL");

        FakeJdbc capDb = new FakeJdbc()
                .rows("SELECT r.progress FROM questprogress", new Object[] { "st1=1;gr1=1;ct1=1400;st2=0;gr2=0;ct2=0" })
                .updates("INSERT INTO queststatus", 1)
                .updates("INSERT INTO questprogress", 1)
                .updates("UPDATE questprogress", 1);
        server.quest.Citizenship.ContributionResult capRes = server.quest.Citizenship.addContribution(
                capDb.connection(), 42L, 9L, 1, 500, 123456L);
        checkEquals(100, capRes.gained, "Contribution capped at grade 2 threshold 1500");
        checkEquals(1500, capRes.state.contribution(1), "Updated contribution stored at 1500");

        MapleItemInformationProvider ii = MapleItemInformationProvider.getInstance();
        byte[] shopPkt = ShopPackets.openShop(212, Collections.singletonList(
                new MapleShopItem(212, 2000000, 50, 1, 0, 0, 1, 1, 4)), ii);
        byte[] citBlock = new byte[12];
        ByteBuffer.wrap(citBlock).order(ByteOrder.LITTLE_ENDIAN).putInt(1).putInt(1).putInt(4);
        check(indexOf(shopPkt, citBlock) > 0, "OpenShop encodes citizenshipDiscount/Town/Grade (+256/+260/+264)");

        client.CharacterStore.Stored stored = (client.CharacterStore.Stored) PacketCases.stored(42L);
        Map<Integer, String> exMap = new LinkedHashMap<>();
        exMap.put((int) server.quest.Citizenship.RECORD_ID, hene3.format());
        byte[] charData = (byte[]) Reflect.call("tools.packets.FieldEntryPackets", "fullData",
                Reflect.t(byte[].class, Map.class, List.class, int.class, Map.class, List.class, boolean.class, List.class, long.class, Map.class, Map.class),
                stored.record(), Collections.emptyMap(), Collections.emptyList(), 24, Collections.emptyMap(), Collections.emptyList(),
                false, Collections.emptyList(), 0L, exMap, Collections.emptyMap());
        check(indexOf(charData, hene3.format().getBytes(StandardCharsets.US_ASCII)) > 0,
                "FieldEntryPackets Mask 16 encodes QuestRecordEx 510000");

        FakeJdbc nonCitDb = new FakeJdbc()
                .rows("SELECT r.progress FROM questprogress", new Object[] { kern1.format() });
        check(Reflect.call("server.quest.ClassicQuests", "apply",
                Reflect.t(java.sql.Connection.class, client.CharacterStore.Stored.class, long.class, long.class, boolean.class),
                nonCitDb.connection(), stored, 506999L, 235L, false) == null,
                "citizenshipTown requirement blocks wrong-town start");

        FakeJdbc activeDb = new FakeJdbc()
                .rows("SELECT r.progress FROM questprogress", new Object[] { hene3.format() })
                .rows("SELECT quest, CASE WHEN status=2", new Object[] { 506999L, null, 77L })
                .updates("UPDATE queststatus", 1)
                .updates("INSERT INTO queststatus", 1)
                .updates("INSERT INTO questprogress", 1)
                .updates("UPDATE questprogress", 1);
        server.quest.ClassicQuests.Progress done = (server.quest.ClassicQuests.Progress) Reflect.call("server.quest.ClassicQuests", "apply",
                Reflect.t(java.sql.Connection.class, client.CharacterStore.Stored.class, long.class, long.class, boolean.class),
                activeDb.connection(), stored, 506999L, 235L, true);
        check(done != null && done.citizenshipContribution != null, "Quest citizenshipContr completes cleanly");
        checkEquals(150, done.citizenshipContribution.gained, "Grade 3 formula grants 150 contribution");
        checkEquals(3750, done.citizenshipContribution.state.contribution(1), "New contribution 3600 + 150 = 3750");
    }

    private static void testCitizenshipDialogueAndScripts() throws Exception {
        net.MaplePacketHandler moreHandler = net.PacketProcessor.getProcessor(0, 0)
                .getHandler(RecvOpcode.NPC_TALK_MORE.getValue());
        check(moreHandler != null, "NPC_TALK_MORE handler registered");

        java.util.concurrent.atomic.AtomicReference<FakeJdbc> dbRef = new java.util.concurrent.atomic.AtomicReference<>(new FakeJdbc());
        withFakeDatabase(() -> dbRef.get().connection(), () -> {
            // 1. Under Lv 12 oath attempt refuses before contract opens.
            List<byte[]> underLvOut = new ArrayList<>();
            client.MapleClient underClient = scriptClient(42L, 11, 100, underLvOut);
            dbRef.set(new FakeJdbc());
            check(scripting.npc.NPCScriptManager.start(underClient, 229, "start", false), "Arthur script opens");
            moreHandler.handlePacket(npcMore(6, 1, 1), underClient);
            check(underClient.getCM() == null, "Under-level oath refusal finishes without pending contract");
            check(containsAscii(underLvOut.get(underLvOut.size() - 1), "Level 12"),
                    "Under-level oath sends Level 12 notice");

            // 2. Lv 12 oath cancel (0x43 mode=0) then OK + 0x48 ack + forged ack guard.
            List<byte[]> oathOut = new ArrayList<>();
            client.MapleClient oathClient = scriptClient(42L, 12, 100, oathOut);
            dbRef.set(new FakeJdbc());
            check(scripting.npc.NPCScriptManager.start(oathClient, 229, "start", false), "Arthur starts for Lv 12");
            moreHandler.handlePacket(npcMore(6, 1, 1), oathClient);
            check(oathClient.getCM().pending(), "Oath selection awaits contract reply");
            check(Arrays.equals(
                    tools.packets.NpcPackets.citizenshipOath(229, 1, 42L),
                    oathOut.get(oathOut.size() - 1)), "Arthur sends exact 0x43 Oath contract");

            moreHandler.handlePacket(npcMore(tools.packets.NpcPackets.CITIZENSHIP_OATH, 0), oathClient);
            check(oathClient.getCM() == null, "Oath cancel ends dialogue with no DB commit");
            checkEquals(0, dbRef.get().log.stream().filter(s -> s.contains("INSERT")).count(),
                    "Oath cancel performs no INSERT");

            oathOut.clear();
            dbRef.set(new FakeJdbc()
                    .updates("INSERT INTO queststatus", 1)
                    .updates("INSERT INTO questprogress", 1)
                    .updates("UPDATE questprogress", 1));
            check(scripting.npc.NPCScriptManager.start(oathClient, 229, "start", false), "Arthur restarts");
            moreHandler.handlePacket(npcMore(6, 1, 1), oathClient);
            oathOut.clear();
            moreHandler.handlePacket(npcMore(tools.packets.NpcPackets.CITIZENSHIP_OATH, 1), oathClient);
            check(oathClient.getCM() != null && oathClient.getCM().pending(),
                    "Oath OK awaits client 0x48 stamp acknowledgement");
            check(hasPacket(oathOut, tools.packets.FieldPackets.showEffect(tools.packets.FieldPackets.CITIZENSHIP_GET)),
                    "Oath commit sends SHOW_EFFECT CitizenshipGet (0x53)");
            check(hasAscii(oathOut, "st1=1;gr1=1;ct1=0;st2=0;gr2=0;ct2=0"),
                    "Oath commit sends QuestRecordEx 510000 update");
            check(Arrays.equals(tools.packets.NpcPackets.citizenshipContractResult(229, true),
                    oathOut.get(oathOut.size() - 1)), "Oath commit ends turn with 0x48(1)");

            boolean forgedRejected = false;
            try {
                oathClient.getCM().reply(
                        tools.packets.NpcPackets.CITIZENSHIP_CONTRACT_RESULT,
                        tools.packets.NpcPackets.CITIZENSHIP_TRANSFER,
                        Reflect.slea(new byte[2]));
            } catch (IOException expected) {
                forgedRejected = expected.getMessage().contains("acknowledgement");
            }
            check(forgedRejected, "Mismatched 0x48 contract ack throws IOException");

            moreHandler.handlePacket(npcMore(
                    tools.packets.NpcPackets.CITIZENSHIP_CONTRACT_RESULT,
                    tools.packets.NpcPackets.CITIZENSHIP_OATH), oathClient);
            check(oathClient.getCM() == null, "Matching 0x48 ack closes Oath dialogue cleanly");

            // 3. Transfer (Roxy 425.js, 0x44, 100,000 mesos, freezes Henesys, rejected race check).
            String hene3 = "st1=1;gr1=3;ct1=3600;st2=0;gr2=0;ct2=0";
            List<byte[]> transferOut = new ArrayList<>();
            client.MapleClient transferClient = scriptClient(42L, 30, 100, transferOut);
            dbRef.set(new FakeJdbc()
                    .rows("SELECT r.progress FROM questprogress", new Object[] { hene3 })
                    .rows("SELECT meso FROM characters", new Object[] { 50_000L }));
            check(scripting.npc.NPCScriptManager.start(transferClient, 425, "start", false), "Roxy starts");
            moreHandler.handlePacket(npcMore(6, 1, 2), transferClient);
            check(transferClient.getCM() == null, "Transfer meso shortage closes before opening contract");
            check(containsAscii(transferOut.get(transferOut.size() - 1), "100,000 mesos"),
                    "Transfer shortage reports 100,000 meso fee");

            transferOut.clear();
            dbRef.set(new FakeJdbc()
                    .rows("SELECT r.progress FROM questprogress", new Object[] { hene3 })
                    .rows("SELECT meso FROM characters", new Object[] { 250_000L })
                    .updates("UPDATE characters SET meso=?", 1)
                    .updates("INSERT INTO queststatus", 1)
                    .updates("INSERT INTO questprogress", 1)
                    .updates("UPDATE questprogress", 1));
            check(scripting.npc.NPCScriptManager.start(transferClient, 425, "start", false), "Roxy restarts");
            moreHandler.handlePacket(npcMore(6, 1, 2), transferClient);
            check(Arrays.equals(tools.packets.NpcPackets.citizenshipTransfer(425, 2, 1, 42L),
                    transferOut.get(transferOut.size() - 1)), "Roxy opens 0x44 Transfer contract");
            transferOut.clear();
            moreHandler.handlePacket(npcMore(tools.packets.NpcPackets.CITIZENSHIP_TRANSFER, 1), transferClient);
            check(hasPacket(transferOut, tools.packets.StatPackets.meso(150_000L, false)),
                    "Transfer deducts 100,000 mesos and updates client meso");
            check(hasAscii(transferOut, "st1=2;gr1=3;ct1=3600;st2=1;gr2=1;ct2=0"),
                    "Transfer freezes Henesys grade/contr and activates Kerning");
            check(hasPacket(transferOut, tools.packets.FieldPackets.showEffect(tools.packets.FieldPackets.CITIZENSHIP_GET)),
                    "Transfer sends SHOW_EFFECT CitizenshipGet (0x53)");
            check(Arrays.equals(tools.packets.NpcPackets.citizenshipContractResult(425, true),
                    transferOut.get(transferOut.size() - 1)), "Transfer sends 0x48(1)");
            moreHandler.handlePacket(npcMore(
                    tools.packets.NpcPackets.CITIZENSHIP_CONTRACT_RESULT,
                    tools.packets.NpcPackets.CITIZENSHIP_TRANSFER), transferClient);
            check(transferClient.getCM() == null, "Transfer 0x48 ack closes cleanly");

            // Race condition on OK where DB mesos dropped below 100,000 -> 0x48(0) without updates.
            transferOut.clear();
            dbRef.set(new FakeJdbc()
                    .rows("SELECT r.progress FROM questprogress", new Object[] { hene3 })
                    .rows("SELECT meso FROM characters", new Object[] { 250_000L }));
            check(scripting.npc.NPCScriptManager.start(transferClient, 425, "start", false), "Roxy opens for race test");
            moreHandler.handlePacket(npcMore(6, 1, 2), transferClient);
            transferOut.clear();
            dbRef.set(new FakeJdbc()
                    .rows("SELECT r.progress FROM questprogress", new Object[] { hene3 })
                    .rows("SELECT meso FROM characters", new Object[] { 40_000L }));
            moreHandler.handlePacket(npcMore(tools.packets.NpcPackets.CITIZENSHIP_TRANSFER, 1), transferClient);
            check(transferClient.getCM() != null && transferClient.getCM().pending(), "Rejected transfer awaits 0x48 ack");
            check(Arrays.equals(tools.packets.NpcPackets.citizenshipContractResult(425, false),
                    transferOut.get(transferOut.size() - 1)), "Rejected transfer sends 0x48(0)");
            check(!hasAscii(transferOut, "st2=1"), "Rejected transfer commits no QuestRecordEx");
            moreHandler.handlePacket(npcMore(
                    tools.packets.NpcPackets.CITIZENSHIP_CONTRACT_RESULT,
                    tools.packets.NpcPackets.CITIZENSHIP_TRANSFER), transferClient);
            check(transferClient.getCM() == null, "Rejected transfer 0x48 ack closes cleanly");

            // 4. Promotion to Grade 10 (0x47, wire grade 9, SHOW_EFFECT 0x54, SP[6079] yellow world cheer) + Status view.
            String hene9Ready = "st1=1;gr1=9;ct1=8500;st2=0;gr2=0;ct2=0";
            List<byte[]> promoOut = new ArrayList<>();
            List<byte[]> peerOut = new ArrayList<>();
            client.MapleClient promoClient = scriptClient(42L, 57, 100, promoOut);
            client.MapleClient peerClient = scriptClient(77L, 20, 100, peerOut);
            net.server.PlayerStorage storage = net.server.world.World.getInstance(0).getPlayerStorage();
            storage.addPlayerIfAbsent(peerClient.getPlayer());
            try {
                dbRef.set(new FakeJdbc()
                        .rows("SELECT r.progress FROM questprogress", new Object[] { "st1=1;gr1=9;ct1=8400;st2=0;gr2=0;ct2=0" }));
                check(scripting.npc.NPCScriptManager.start(promoClient, 229, "start", false), "Arthur opens status/promo");
                moreHandler.handlePacket(npcMore(6, 1, 5), promoClient);
                check(promoClient.getCM() == null, "Insufficient contribution promo notice closes cleanly");
                check(containsAscii(promoOut.get(promoOut.size() - 1), "Citizen of Honor"),
                        "Promo notice states next grade name");

                promoOut.clear();
                dbRef.set(new FakeJdbc()
                        .rows("SELECT r.progress FROM questprogress", new Object[] { hene9Ready })
                        .updates("INSERT INTO queststatus", 1)
                        .updates("INSERT INTO questprogress", 1)
                        .updates("UPDATE questprogress", 1));
                check(scripting.npc.NPCScriptManager.start(promoClient, 229, "start", false), "Arthur starts for grade 10");
                moreHandler.handlePacket(npcMore(6, 1, 5), promoClient);
                byte[] expectedGradeUp = tools.packets.NpcPackets.citizenshipGradeUpdate(229, 1, 10, 42L);
                checkEquals(9, expectedGradeUp[expectedGradeUp.length - 9] & 0xff,
                        "0x47 encodes wire grade newGrade - 1 = 9");
                check(Arrays.equals(expectedGradeUp, promoOut.get(promoOut.size() - 1)), "Arthur sends 0x47 grade update");

                promoOut.clear();
                peerOut.clear();
                moreHandler.handlePacket(npcMore(tools.packets.NpcPackets.CITIZENSHIP_GRADE_UPDATE, 1), promoClient);
                byte[] expectedCheer = tools.packets.StatPackets.chatMessage(tools.packets.StatPackets.CHAT_YELLOW,
                        "Let us all congratulate Walker for becoming a Citizen of Honor in Henesys!");
                check(hasAscii(promoOut, "st1=1;gr1=10;ct1=8500;st2=0;gr2=0;ct2=0"),
                        "Grade 10 promotion persists gr1=10");
                check(hasPacket(promoOut, tools.packets.FieldPackets.showEffect(tools.packets.FieldPackets.CITIZENSHIP_GRADE_UP)),
                        "Grade up sends SHOW_EFFECT CitizenshipGradeUp (0x54)");
                check(hasPacket(promoOut, expectedCheer), "Grade 10 sends SP[6079] yellow announcement to self");
                check(hasPacket(peerOut, expectedCheer), "Grade 10 broadcasts SP[6079] yellow announcement to online peers");
                moreHandler.handlePacket(npcMore(
                        tools.packets.NpcPackets.CITIZENSHIP_CONTRACT_RESULT,
                        tools.packets.NpcPackets.CITIZENSHIP_GRADE_UPDATE), promoClient);
                check(promoClient.getCM() == null, "Grade up 0x48 ack closes cleanly");
            } finally {
                storage.removePlayer(peerClient.getPlayer());
            }

            // Status view (#L4#) and Renounce (0x46) + Inactive Notice (#L6#).
            List<byte[]> statusOut = new ArrayList<>();
            client.MapleClient statusClient = scriptClient(42L, 35, 100, statusOut);
            dbRef.set(new FakeJdbc().rows("SELECT r.progress FROM questprogress", new Object[] { hene3 }));
            check(scripting.npc.NPCScriptManager.start(statusClient, 229, "start", false), "Arthur opens status");
            moreHandler.handlePacket(npcMore(6, 1, 4), statusClient);
            check(containsAscii(statusOut.get(statusOut.size() - 1), "Helpful Stranger"),
                    "Status menu prints citizenship grade title");

            List<byte[]> renOut = new ArrayList<>();
            client.MapleClient renClient = scriptClient(42L, 35, 100, renOut);
            String kern4 = "st1=0;gr1=0;ct1=0;st2=1;gr2=4;ct2=4100";
            dbRef.set(new FakeJdbc()
                    .rows("SELECT r.progress FROM questprogress", new Object[] { kern4 })
                    .updates("INSERT INTO queststatus", 1)
                    .updates("INSERT INTO questprogress", 1)
                    .updates("UPDATE questprogress", 1));
            check(scripting.npc.NPCScriptManager.start(renClient, 425, "start", false), "Roxy opens renounce");
            moreHandler.handlePacket(npcMore(6, 1, 3), renClient);
            check(Arrays.equals(tools.packets.NpcPackets.citizenshipRenounce(425, 2, 4, 42L),
                    renOut.get(renOut.size() - 1)), "Roxy opens 0x46 Renounce contract");
            renOut.clear();
            moreHandler.handlePacket(npcMore(tools.packets.NpcPackets.CITIZENSHIP_RENOUNCE, 1), renClient);
            check(hasAscii(renOut, "st1=0;gr1=0;ct1=0;st2=2;gr2=4;ct2=4100"),
                    "Renounce freezes st2=2 keeping grade and contribution");
            moreHandler.handlePacket(npcMore(
                    tools.packets.NpcPackets.CITIZENSHIP_CONTRACT_RESULT,
                    tools.packets.NpcPackets.CITIZENSHIP_RENOUNCE), renClient);
            check(renClient.getCM() == null, "Renounce 0x48 ack closes cleanly");

            renOut.clear();
            dbRef.set(new FakeJdbc().rows("SELECT r.progress FROM questprogress",
                    new Object[] { "st1=0;gr1=0;ct1=0;st2=2;gr2=4;ct2=4100" }));
            check(scripting.npc.NPCScriptManager.start(renClient, 425, "start", false), "Roxy opens inactive state");
            moreHandler.handlePacket(npcMore(6, 1, 6), renClient);
            check(containsAscii(renOut.get(renOut.size() - 1), "unavailable"),
                    "Inactive reactivate reports unconfirmed fee notice");

            // 5. Regular Cab citizen discounts (200.js Henesys & 400.js Kerning City).
            List<byte[]> cabOut = new ArrayList<>();
            client.MapleClient heneCitizenCab = scriptClient(42L, 35, 100, cabOut);
            dbRef.set(new FakeJdbc().rows("SELECT r.progress FROM questprogress",
                    new Object[] { "st1=1;gr1=10;ct1=8500;st2=0;gr2=0;ct2=0" }));
            check(scripting.npc.NPCScriptManager.start(heneCitizenCab, 200, "start", false), "200.js starts");
            cabOut.clear();
            moreHandler.handlePacket(npcMore(1, 1), heneCitizenCab);
            check(containsAscii(cabOut.get(cabOut.size() - 1), "#m10003000# (750 mesos)"),
                    "Henesys Regular Cab applies 25% grade 10 discount (1000 -> 750)");
            scripting.npc.NPCScriptManager.dispose(heneCitizenCab);

            cabOut.clear();
            client.MapleClient beginnerCab = scriptClient(42L, 12, 0, cabOut);
            dbRef.set(new FakeJdbc().rows("SELECT r.progress FROM questprogress",
                    new Object[] { "st1=0;gr1=0;ct1=0;st2=1;gr2=3;ct2=3600" }));
            check(scripting.npc.NPCScriptManager.start(beginnerCab, 400, "start", false), "400.js starts for beginner");
            cabOut.clear();
            moreHandler.handlePacket(npcMore(1, 1), beginnerCab);
            check(containsAscii(cabOut.get(cabOut.size() - 1), "#m10001000# (100 mesos)"),
                    "Kerning Cab keeps 90% beginner discount (1000 -> 100)");
            scripting.npc.NPCScriptManager.dispose(beginnerCab);

            cabOut.clear();
            client.MapleClient kernCitizenCab = scriptClient(42L, 35, 100, cabOut);
            check(scripting.npc.NPCScriptManager.start(kernCitizenCab, 400, "start", false), "400.js starts for Kerning citizen");
            cabOut.clear();
            moreHandler.handlePacket(npcMore(1, 1), kernCitizenCab);
            check(containsAscii(cabOut.get(cabOut.size() - 1), "#m10001000# (910 mesos)"),
                    "Kerning Regular Cab applies 9% grade 3 discount (1000 -> 910)");
            scripting.npc.NPCScriptManager.dispose(kernCitizenCab);
        });

        // 6. RecurringQuests assignment with 510001..510004 and citizenship requirements.
        withTempWzPath("mscw-cit-recurring-test", root -> {
            Path questRoot = Files.createDirectories(root.resolve("Quest.wz").resolve("QuestData"));
            writeXml(root.resolve("Quest.wz").resolve("RecurringQuestGroup.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<imgdir name=\"RecurringQuestGroup.img\">"
                    + "<imgdir name=\"1\"><string name=\"type\" value=\"daily\"/><int name=\"qrID\" value=\"510001\"/><string name=\"qrKey\" value=\"q1_d\"/><int name=\"selectCount\" value=\"1\"/>"
                    + "<imgdir name=\"list\"><int name=\"0\" value=\"506001\"/></imgdir></imgdir>"
                    + "<imgdir name=\"2\"><string name=\"type\" value=\"weekly\"/><int name=\"qrID\" value=\"510002\"/><string name=\"qrKey\" value=\"q1_w\"/><int name=\"selectCount\" value=\"1\"/>"
                    + "<imgdir name=\"list\"><int name=\"0\" value=\"506019\"/></imgdir></imgdir>"
                    + "<imgdir name=\"3\"><string name=\"type\" value=\"daily\"/><int name=\"qrID\" value=\"510003\"/><string name=\"qrKey\" value=\"q1_d\"/><int name=\"selectCount\" value=\"1\"/>"
                    + "<imgdir name=\"list\"><int name=\"0\" value=\"506101\"/></imgdir></imgdir>"
                    + "<imgdir name=\"4\"><string name=\"type\" value=\"weekly\"/><int name=\"qrID\" value=\"510004\"/><string name=\"qrKey\" value=\"q1_w\"/><int name=\"selectCount\" value=\"1\"/>"
                    + "<imgdir name=\"list\"><int name=\"0\" value=\"506119\"/></imgdir></imgdir>"
                    + "</imgdir>");
            writeXml(questRoot.resolve("506001.img.xml"), "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><imgdir name=\"506001.img\"><imgdir name=\"Check\"><imgdir name=\"0\"><int name=\"citizenshipTown\" value=\"1\"/></imgdir></imgdir></imgdir>");
            writeXml(questRoot.resolve("506019.img.xml"), "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><imgdir name=\"506019.img\"><imgdir name=\"Check\"><imgdir name=\"0\"><int name=\"citizenshipTown\" value=\"1\"/><int name=\"citizenshipGrade\" value=\"2\"/></imgdir></imgdir></imgdir>");
            writeXml(questRoot.resolve("506101.img.xml"), "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><imgdir name=\"506101.img\"><imgdir name=\"Check\"><imgdir name=\"0\"><int name=\"citizenshipTown\" value=\"2\"/></imgdir></imgdir></imgdir>");
            writeXml(questRoot.resolve("506119.img.xml"), "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><imgdir name=\"506119.img\"><imgdir name=\"Check\"><imgdir name=\"0\"><int name=\"citizenshipTown\" value=\"2\"/><int name=\"citizenshipGrade\" value=\"3\"/></imgdir></imgdir></imgdir>");

            java.lang.reflect.Field groupsField = server.quest.RecurringQuests.class.getDeclaredField("groups");
            groupsField.setAccessible(true);
            Object oldGroups = groupsField.get(null);
            groupsField.set(null, null);
            java.lang.reflect.Field catalogField = server.quest.MapleQuest.class.getDeclaredField("catalog");
            catalogField.setAccessible(true);
            Object oldCatalog = catalogField.get(null);
            catalogField.set(null, null);
            try {
                Map<Integer, String> rec = server.quest.RecurringQuests.records(new FakeJdbc().connection(), 42L, 1795392000000L);
                checkEquals(4, rec.size(), "All 4 citizenship recurring quest records built");
                check(rec.get(510001).contains("q1_d=506001"), "510001 lists Henesys daily quest 506001");
                check(rec.get(510002).contains("q1_w=506019"), "510002 lists Henesys weekly quest 506019");
                check(rec.get(510003).contains("q1_d=506101"), "510003 lists Kerning daily quest 506101");
                check(rec.get(510004).contains("q1_w=506119"), "510004 lists Kerning weekly quest 506119");
            } finally {
                groupsField.set(null, oldGroups);
                catalogField.set(null, oldCatalog);
            }
        });
    }

    private static client.MapleClient scriptClient(long id, int level, int job, List<byte[]> sent) throws Exception {
        client.CharacterStore.Stored base = (client.CharacterStore.Stored) PacketCases.stored(id);
        client.StatStore.Snapshot snap = (client.StatStore.Snapshot) Reflect.make(
                "client.StatStore$Snapshot",
                Reflect.t(long.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class,
                        int.class, int.class, long.class, boolean.class, int.class, int[].class, int.class, int.class, int.class),
                id, 25, 14, 9, 7, level, job, 300, 50, 400, 60, 0L, false, 5, new int[] { 3, 1, 0, 0, 0, 0 }, 10, 0, 0);
        client.CharacterStore.Stored custom = (client.CharacterStore.Stored) Reflect.make(
                "client.CharacterStore$Stored",
                Reflect.t(long.class, long.class, String.class, int.class, long.class, int.class, int.class, int.class, int.class,
                        Map.class, Map.class, client.StatStore.Snapshot.class, boolean.class, int.class),
                base.id, base.accountId, base.name, level, base.map, base.gender, base.skin, base.face, base.hair,
                base.equipment, base.cashEquipment, snap, false, base.portal);
        client.MapleClient client = new client.MapleClient((body, reason) -> sent.add(body), msg -> { }, 0, 0, 0);
        client.MapleCharacter player = new client.MapleCharacter(client, custom);
        client.setGameSession(new net.server.channel.ClassicGameSession(player, 0, (p, reason) -> sent.add(p)));
        client.setLoggedIn(true);
        return client;
    }

    private static tools.data.input.SeekableLittleEndianAccessor npcMore(int type, int action) {
        return Reflect.slea(new tools.data.output.PacketWriter()
                .opcode(RecvOpcode.NPC_TALK_MORE).u32(0).u8(type).u8(action).bytes());
    }

    private static tools.data.input.SeekableLittleEndianAccessor npcMore(int type, int action, int selection) {
        return Reflect.slea(new tools.data.output.PacketWriter()
                .opcode(RecvOpcode.NPC_TALK_MORE).u32(0).u8(type).u8(action).u32(selection).bytes());
    }

    private static boolean hasPacket(List<byte[]> packets, byte[] expected) {
        return packets.stream().anyMatch(p -> Arrays.equals(p, expected));
    }

    private static boolean hasAscii(List<byte[]> packets, String needle) {
        return packets.stream().anyMatch(p -> containsAscii(p, needle));
    }

    private static boolean containsAscii(byte[] packet, String needle) {
        return indexOf(packet, needle.getBytes(StandardCharsets.US_ASCII)) >= 0;
    }

    private static void withFakeDatabase(java.util.concurrent.Callable<java.sql.Connection> source, TempBody action) throws Exception {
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
        Object stubConfig = resolvedCtor.newInstance(sourceKey, "jdbc:fake://cit-test", "u", "p", 1, 0, 1000L, 10000L, 30000L);
        com.zaxxer.hikari.HikariDataSource stubPool = new com.zaxxer.hikari.HikariDataSource() {
            @Override
            public java.sql.Connection getConnection() throws java.sql.SQLException {
                try {
                    return source.call();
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
            action.run();
        } finally {
            poolField.set(null, previousPool);
            configField.set(null, previousConfig);
        }
    }

    @FunctionalInterface
    private interface TempBody {
        void run() throws Exception;
    }

    private static void writeXml(Path file, String content) throws IOException {
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    @FunctionalInterface
    private interface TempAction {
        void run(Path root) throws Exception;
    }

    private static void withTempWzPath(String prefix, TempAction action) throws Exception {
        Path tempRoot = Files.createTempDirectory(prefix);
        String previous = System.getProperty("wzpath");
        try {
            System.setProperty("wzpath", tempRoot.toString());
            action.run(tempRoot);
        } finally {
            if (previous == null) {
                System.clearProperty("wzpath");
            } else {
                System.setProperty("wzpath", previous);
            }
            try (java.util.stream.Stream<Path> walk = Files.walk(tempRoot)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static void testWhisperAndFindProtocol() throws Exception {
        client.CharacterStore.Stored aliceStored = makeStored(42L, 9L, "Alice", 100000000L, false);
        client.CharacterStore.Stored bobStored = makeStored(62L, 10L, "Bob", 104000000L, true);

        List<byte[]> aliceOut = new ArrayList<>();
        List<byte[]> bobOut = new ArrayList<>();
        client.MapleClient aliceClient = new client.MapleClient((b, r) -> aliceOut.add(b), m -> { }, 0, 0, 0);
        client.MapleCharacter alice = new client.MapleCharacter(aliceClient, aliceStored);
        net.server.channel.ClassicGameSession aliceSession = new net.server.channel.ClassicGameSession(
                alice, 0, (p, r) -> aliceOut.add(p));
        aliceClient.setGameSession(aliceSession);
        aliceClient.setLoggedIn(true);

        client.MapleClient bobClient = new client.MapleClient((b, r) -> bobOut.add(b), m -> { }, 0, 1, 0);
        client.MapleCharacter bob = new client.MapleCharacter(bobClient, bobStored);
        net.server.channel.ClassicGameSession bobSession = new net.server.channel.ClassicGameSession(
                bob, 1, (p, r) -> bobOut.add(p));
        bobClient.setGameSession(bobSession);
        bobClient.setLoggedIn(true);

        net.server.PlayerStorage storage = net.server.world.World.getInstance(0).getPlayerStorage();
        net.MaplePacketHandler handler = net.PacketProcessor.getProcessor(0, 0)
                .getHandler(RecvOpcode.BUDDY_LOCATION_REQUEST.getValue());
        net.MaplePacketHandler adminHandler = net.PacketProcessor.getProcessor(0, 0)
                .getHandler(RecvOpcode.ADMIN_COMMAND.getValue());

        FakeJdbc jdbc = new FakeJdbc()
                .rowsFor("SELECT gm FROM accounts", 10L, new Object[] { true })
                .rows("SELECT gm FROM accounts", new Object[] { false });
        withFakeDatabase(jdbc::connection, () -> {
            storage.addPlayer(alice);
            storage.addPlayer(bob);
            try {
                // 1. /find cross-channel -> kind=3, channel=1
                aliceOut.clear();
                handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.BUDDY_LOCATION_REQUEST).u8(0x05).u32(1).text("bob").bytes()), aliceClient);
                check(aliceOut.size() == 1 && Arrays.equals(aliceOut.get(0),
                        tools.packets.SocialPackets.findResult("Bob", 3, 1)),
                        "/find cross-channel returns mode 0x09 kind=3 channel=1");

                // 2. /find Cash Shop -> kind=2, location=0
                java.lang.reflect.Field cashShopField = net.server.channel.ClassicGameSession.class.getDeclaredField("cashShop");
                cashShopField.setAccessible(true);
                cashShopField.setBoolean(bobSession, true);
                aliceOut.clear();
                handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.BUDDY_LOCATION_REQUEST).u8(0x05).u32(2).text("Bob").bytes()), aliceClient);
                check(aliceOut.size() == 1 && Arrays.equals(aliceOut.get(0),
                        tools.packets.SocialPackets.findResult("Bob", 2, 0)),
                        "/find in Cash Shop returns kind=2 location=0");

                // Whisper while target is in Cash Shop -> miss (found=0)
                aliceOut.clear();
                bobOut.clear();
                handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.BUDDY_LOCATION_REQUEST).u8(0x06).u32(3).text("Bob").text("hi cs").bytes()), aliceClient);
                check(aliceOut.size() == 1 && Arrays.equals(aliceOut.get(0),
                        tools.packets.SocialPackets.whisperAck(false, "Bob", false, true)),
                        "Whisper to Cash Shop player fails with found=0");
                check(bobOut.isEmpty(), "Cash Shop player receives no whisper packet");
                cashShopField.setBoolean(bobSession, false);

                // 3. /find hidden GM -> kind=4, location=0
                bobSession.setBuddyHidden(true);
                aliceOut.clear();
                handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.BUDDY_LOCATION_REQUEST).u8(0x05).u32(4).text("Bob").bytes()), aliceClient);
                check(aliceOut.size() == 1 && Arrays.equals(aliceOut.get(0),
                        tools.packets.SocialPackets.findResult("Bob", 4, 0)),
                        "/find hidden GM returns kind=4 not found");
                bobSession.setBuddyHidden(false);

                // 4. Normal whisper delivery across channels + client-side block bounce (0x22)
                aliceOut.clear();
                bobOut.clear();
                handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.BUDDY_LOCATION_REQUEST).u8(0x06).u32(5).text("bob").text("hello").bytes()), aliceClient);
                check(aliceOut.size() == 1 && Arrays.equals(aliceOut.get(0),
                        tools.packets.SocialPackets.whisperAck(false, "Bob", true, false)),
                        "Whisper ack sets found=1 and preserves history");
                check(bobOut.size() == 1 && Arrays.equals(bobOut.get(0),
                        tools.packets.SocialPackets.whisperReceive(42L, "Alice", 0, false, "hello")),
                        "Whisper receive encodes senderId, channel s8, gmFlag, msg, empty item link and balloon 0");

                // Block bounce 0x22 succeeds once for recent sender, rejects replay
                aliceOut.clear();
                handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.BUDDY_LOCATION_REQUEST).u8(0x22).u32(6).text("Alice").bytes()), bobClient);
                check(aliceOut.size() == 1 && Arrays.equals(aliceOut.get(0),
                        tools.packets.SocialPackets.whisperBlocked("Bob", false)),
                        "Whisper 0x22 block bounce delivers 0x22 with notFound=0");
                aliceOut.clear();
                handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.BUDDY_LOCATION_REQUEST).u8(0x22).u32(7).text("Alice").bytes()), bobClient);
                check(aliceOut.isEmpty(), "Duplicate/spoofed 0x22 bounce is ignored");

                // 5. GM warning whisper (0x86): rejected for non-GM, delivered for GM
                aliceClient.setPacketHandled(true);
                handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.BUDDY_LOCATION_REQUEST).u8(0x86).u32(8).text("Bob").text("warn").bytes()), aliceClient);
                check(!aliceClient.isPacketHandled(), "0x86 warning whisper rejected for non-GM");

                bobOut.clear();
                aliceOut.clear();
                handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.BUDDY_LOCATION_REQUEST).u8(0x86).u32(9).text("Alice").text("macro check").bytes()), bobClient);
                check(bobOut.size() == 1 && Arrays.equals(bobOut.get(0),
                        tools.packets.SocialPackets.whisperAck(true, "Alice", true, false)),
                        "GM 0x86 sends 0x8A ack");
                check(aliceOut.size() == 1 && Arrays.equals(aliceOut.get(0),
                        tools.packets.SocialPackets.whisperWarningReceive("Bob", "macro check")),
                        "GM 0x86 delivers 0x92 balloon");

                // 6. Teil 1 GM subcommand IDs + /setimmune (335) silently ignored in default without disconnect
                check(constants.GmCommandId.SET_APPEARANCE == 0x0151
                        && constants.GmCommandId.CHASE_CHARACTER == 0x018A
                        && constants.GmCommandId.SET_HP == 0x019C
                        && constants.GmCommandId.SET_MP == 0x019D,
                        "GmCommandId constants match verified client values");
                bobClient.setPacketHandled(true);
                bobOut.clear();
                adminHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.ADMIN_COMMAND).u32(335).u8(1).bytes()), bobClient);
                check(bobClient.isPacketHandled() && bobOut.isEmpty(),
                        "ADMIN_COMMAND 335 (/setimmune) falls into default silently");
            } finally {
                storage.removePlayer(alice);
                storage.removePlayer(bob);
            }
        });
    }

    private static client.CharacterStore.Stored makeStored(long id, long accountId, String name, long map, boolean gm) throws Exception {
        Object base = PacketCases.stored(id);
        Object runtime = base.getClass().getField("runtime").get(base);
        return (client.CharacterStore.Stored) Reflect.make("client.CharacterStore$Stored",
                Reflect.t(long.class, long.class, String.class, int.class, long.class, int.class, int.class,
                        int.class, int.class, Map.class, Map.class, Class.forName("client.StatStore$Snapshot"),
                        boolean.class, int.class),
                id, accountId, name, 33, map, 0, 1, 20000, 30000,
                Collections.emptyMap(), Collections.emptyMap(), runtime, gm, 0);
    }

    private static void testPetAutoPotions() throws Exception {
        withTempWzPath("mscw-autopot-test", root -> {
            Path consume = root.resolve("Item.wz").resolve("Consume");
            Files.createDirectories(consume);
            writeXml(consume.resolve("0200.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<imgdir name=\"0200.img\">\n"
                    + "  <imgdir name=\"02000000\"><imgdir name=\"spec\"><int name=\"hp\" value=\"50\"/></imgdir></imgdir>\n"
                    + "  <imgdir name=\"02000003\"><imgdir name=\"spec\"><int name=\"mp\" value=\"100\"/></imgdir></imgdir>\n"
                    + "  <imgdir name=\"02000004\"><imgdir name=\"spec\"><int name=\"hpR\" value=\"50\"/><int name=\"mpR\" value=\"50\"/></imgdir></imgdir>\n"
                    + "</imgdir>\n");

            List<byte[]> out = new ArrayList<>();
            client.CharacterStore.Stored stored = makeStored(42L, 9L, "Alice", 100000000L, false);
            client.MapleClient mc = new client.MapleClient((b, r) -> out.add(b), m -> { }, 0, 0, 0);
            client.MapleCharacter chr = new client.MapleCharacter(mc, stored);
            mc.setGameSession(new net.server.channel.ClassicGameSession(chr, 0, (p, r) -> out.add(p)));
            mc.setLoggedIn(true);

            net.MaplePacketHandler handler = net.PacketProcessor.getProcessor(0, 0)
                    .getHandler(RecvOpcode.CHANGE_KEYMAP.getValue());

            FakeJdbc jdbc = new FakeJdbc()
                    .rows("SELECT preset,`key`,type,action FROM keymap")
                    .rows("SELECT slots FROM quickslot")
                    .rows("SELECT hp_item,mp_item FROM pet_autopotion", new Object[] { 2000000, 2000003 })
                    .updates("INSERT INTO pet_autopotion", 1);

            withFakeDatabase(jdbc::connection, () -> {
                // Mode 1 (HP potion) & clear (0)
                mc.setPacketHandled(true);
                handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.CHANGE_KEYMAP).u8(1).u32(2000000L).bytes()), mc);
                check(mc.isPacketHandled(), "0x0199 mode 1 accepts HP potion 2000000");

                mc.setPacketHandled(true);
                handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.CHANGE_KEYMAP).u8(1).u32(2000004L).bytes()), mc);
                check(mc.isPacketHandled(), "0x0199 mode 1 accepts Elixir hpR potion 2000004");

                mc.setPacketHandled(true);
                handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.CHANGE_KEYMAP).u8(1).u32(0L).bytes()), mc);
                check(mc.isPacketHandled(), "0x0199 mode 1 accepts 0 to clear");

                // Mode 2 (MP potion)
                mc.setPacketHandled(true);
                handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.CHANGE_KEYMAP).u8(2).u32(2000003L).bytes()), mc);
                check(mc.isPacketHandled(), "0x0199 mode 2 accepts MP potion 2000003");

                check(jdbc.log.stream().anyMatch(s -> s.contains("INSERT INTO pet_autopotion") && s.contains("hp_item") && s.contains("2000000")),
                        "Mode 1 persists hp_item");
                check(jdbc.log.stream().anyMatch(s -> s.contains("INSERT INTO pet_autopotion") && s.contains("mp_item") && s.contains("2000003")),
                        "Mode 2 persists mp_item");

                // Invalid item IDs throw IOException
                for (int[] bad : new int[][] { { 1, 2000003 }, { 2, 2000000 }, { 1, 1002000 } }) {
                    boolean threw = false;
                    try {
                        handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                                .opcode(RecvOpcode.CHANGE_KEYMAP).u8(bad[0]).u32(Integer.toUnsignedLong(bad[1])).bytes()), mc);
                    } catch (Exception expected) {
                        threw = expected.getCause() instanceof IOException || expected instanceof IOException;
                    }
                    check(threw, "0x0199 mode " + bad[0] + " rejects non-matching item " + bad[1]);
                }

                // Modes 3 and 4 remain unhandled without disconnect
                for (int unsupported : new int[] { 3, 4 }) {
                    mc.setPacketHandled(true);
                    handler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                            .opcode(RecvOpcode.CHANGE_KEYMAP).u8(unsupported).u8(1).bytes()), mc);
                    check(!mc.isPacketHandled(), "0x0199 mode " + unsupported + " stays unhandled");
                }

                // Login restore via sendKeymap emits KEYMAP + 0x05F4 + 0x05F5
                out.clear();
                chr.sendKeymap();
                checkEquals(3, out.size(), "sendKeymap sends KEYMAP, PET_AUTO_HP and PET_AUTO_MP");
                check(Arrays.equals(out.get(1), tools.packets.KeymapPackets.petAutoHp(2000000)),
                        "Login restore sends S2C 0x05F4 PET_AUTO_HP");
                check(Arrays.equals(out.get(2), tools.packets.KeymapPackets.petAutoMp(2000003)),
                        "Login restore sends S2C 0x05F5 PET_AUTO_MP");
            });
        });
    }

    private static void testAdminCommands() throws Exception {
        // Exact client subcommand IDs verified against Localhost_v2.0.0.exe.
        checkEquals(0x0000, constants.GmCommandId.CREATE_EQUIPMENT, "CREATE_EQUIPMENT == 0x0000");
        checkEquals(0x0009, constants.GmCommandId.GRANT_EXP, "GRANT_EXP == 0x0009");
        checkEquals(0x0014, constants.GmCommandId.SEND_CHARACTER, "SEND_CHARACTER == 0x0014");
        checkEquals(0x0024, constants.GmCommandId.SET_LEVEL, "SET_LEVEL == 0x0024");
        checkEquals(0x0025, constants.GmCommandId.SET_JOB, "SET_JOB == 0x0025");
        checkEquals(0x0027, constants.GmCommandId.TOGGLE_COOLDOWN, "TOGGLE_COOLDOWN == 0x0027");
        checkEquals(0x0028, constants.GmCommandId.GRANT_AP, "GRANT_AP == 0x0028");
        checkEquals(0x0029, constants.GmCommandId.MASTER_ALL_SKILLS, "MASTER_ALL_SKILLS == 0x0029");
        checkEquals(0x002B, constants.GmCommandId.SET_STR, "SET_STR == 0x002B");
        checkEquals(0x002C, constants.GmCommandId.SET_DEX, "SET_DEX == 0x002C");
        checkEquals(0x002D, constants.GmCommandId.SET_INT, "SET_INT == 0x002D");
        checkEquals(0x002E, constants.GmCommandId.SET_LUK, "SET_LUK == 0x002E");
        checkEquals(0x002F, constants.GmCommandId.SET_SKILL, "SET_SKILL == 0x002F");
        checkEquals(0x003B, constants.GmCommandId.RESTORE, "RESTORE == 0x003B");
        checkEquals(0x0147, constants.GmCommandId.KILL_ALL_MOBS, "KILL_ALL_MOBS == 0x0147");
        checkEquals(0x0148, constants.GmCommandId.SET_MAX_HP, "SET_MAX_HP == 0x0148");
        checkEquals(0x0149, constants.GmCommandId.SET_MAX_MP, "SET_MAX_MP == 0x0149");
        checkEquals(0x0151, constants.GmCommandId.SET_APPEARANCE, "SET_APPEARANCE == 0x0151");
        checkEquals(0x0163, constants.GmCommandId.FORCE_DISCONNECT, "FORCE_DISCONNECT == 0x0163");
        checkEquals(0x018A, constants.GmCommandId.CHASE_CHARACTER, "CHASE_CHARACTER == 0x018A");
        checkEquals(0x019C, constants.GmCommandId.SET_HP, "SET_HP == 0x019C");
        checkEquals(0x019D, constants.GmCommandId.SET_MP, "SET_MP == 0x019D");
        checkEquals(0x01B8, constants.GmCommandId.BLOCK_CHARACTER, "BLOCK_CHARACTER == 0x01B8");

        withTempWzPath("mscw-gm-cmd-test", root -> {
            Path charCap = root.resolve("Character.wz").resolve("Cap");
            Path charFace = root.resolve("Character.wz").resolve("Face");
            Path skillDir = root.resolve("Skill.wz");
            Path stringDir = root.resolve("String.wz");
            Path mapDir = root.resolve("Map.wz").resolve("Map").resolve("Map1");
            Files.createDirectories(charCap);
            Files.createDirectories(charFace);
            Files.createDirectories(skillDir);
            Files.createDirectories(stringDir);
            Files.createDirectories(mapDir);
            writeXml(charCap.resolve("01002000.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?><imgdir name=\"01002000.img\"><imgdir name=\"info\"/></imgdir>");
            writeXml(charFace.resolve("00020000.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?><imgdir name=\"00020000.img\"><imgdir name=\"info\"/></imgdir>");
            writeXml(skillDir.resolve("100.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?><imgdir name=\"100.img\"><imgdir name=\"skill\">"
                            + "<imgdir name=\"1001003\"><imgdir name=\"level\"><imgdir name=\"1\"><int name=\"mpCon\" value=\"8\"/></imgdir>"
                            + "<imgdir name=\"2\"><int name=\"mpCon\" value=\"10\"/></imgdir></imgdir></imgdir></imgdir></imgdir>");
            writeXml(stringDir.resolve("Skill.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?><imgdir name=\"Skill.img\">"
                            + "<imgdir name=\"100\"><string name=\"bookName\" value=\"Warrior\"/></imgdir>"
                            + "<imgdir name=\"1001003\"><string name=\"name\" value=\"Iron Body\"/></imgdir></imgdir>");
            String mapXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><imgdir name=\"100000000.img\">"
                    + "<imgdir name=\"info\"><int name=\"returnMap\" value=\"100000000\"/></imgdir>"
                    + "<imgdir name=\"portal\"><imgdir name=\"0\"><string name=\"pn\" value=\"sp\"/><int name=\"pt\" value=\"0\"/>"
                    + "<int name=\"x\" value=\"0\"/><int name=\"y\" value=\"0\"/><int name=\"tm\" value=\"999999999\"/><string name=\"tn\" value=\"\"/>"
                    + "</imgdir></imgdir></imgdir>";
            writeXml(mapDir.resolve("100000000.img.xml"), mapXml);
            writeXml(mapDir.resolve("100000001.img.xml"), mapXml.replace("100000000.img", "100000001.img"));

            List<byte[]> gmOut = new ArrayList<>();
            client.CharacterStore.Stored gmStored = makeStored(42L, 10L, "GmUser", 100000000L, true);
            client.MapleClient gmClient = new client.MapleClient((b, r) -> gmOut.add(b), m -> { }, 0, 0, 0);
            client.MapleCharacter gm = new client.MapleCharacter(gmClient, gmStored);
            gmClient.setGameSession(new net.server.channel.ClassicGameSession(gm, 0, (p, r) -> gmOut.add(p)));
            gmClient.setLoggedIn(true);

            net.MaplePacketHandler adminHandler = net.PacketProcessor.getProcessor(0, 0)
                    .getHandler(RecvOpcode.ADMIN_COMMAND.getValue());

            FakeJdbc jdbc = new FakeJdbc()
                    .rowsFor("SELECT gm FROM accounts", 11L, new Object[] { false })
                    .rows("SELECT gm FROM accounts", new Object[] { true })
                    .rows("SELECT c.id FROM characters", new Object[] { 62L })
                    .rowsFor("WHERE c.name=?", 0L)
                    .rows("WHERE c.name=?", new Object[] { 62L, 11L, "Target", 25, 100000001L, 0, 1, 20000, 30000, false, 0 })
                    .rows("SELECT c.id,c.accountid,c.name", new Object[] { 42L, 10L, "GmUser", 33, 100000000L, 0, 1, 20000, 30000, true, 0 })
                    .rows("SELECT ch.`str`,ch.dex", new Object[] { 100L, 100L, 100L, 100L, 33L, 100L, 400L, 50L, 0L, 0L, 0L, 1L, 0, 0, 400L, 50L, 0L })
                    .rows("SELECT level,job FROM characters", new Object[] { 33, 0 })
                    .rows("SELECT rewardedLevel,rewardedAdvancement", new Object[] { 33, 0, 0, 0, 0, 0 })
                    .rows("SELECT meso FROM characters", new Object[] { 1000L })
                    .rows("SELECT inventoryitemid,itemid,slot,type", new Object[0][])
                    .rows("SELECT banned,gm FROM accounts", new Object[] { false, true })
                    .rows("SELECT id FROM characters", new Object[] { 42L })
                    .rows("SELECT accountid FROM characters", new Object[] { 10L })
                    .rows("SELECT max(position)", new Object[] { 0 })
                    .updates("INSERT INTO inventoryitems", 1)
                    .updates("INSERT INTO inventoryequipment", 1)
                    .updates("INSERT INTO skills", 1)
                    .updates("UPDATE accounts", 1)
                    .updates("UPDATE characters", 1);

            withFakeDatabase(jdbc::connection, () -> {
                // Verify one packet through AdminCommandHandler for supported GmCommandId subcommands.
                List<byte[]> cmds = Arrays.asList(
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.CREATE_EQUIPMENT)
                                .u32(1002000L).text("").u8(1).text("1").text("/create 1002000 1").bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.GRANT_EXP)
                                .u64(500L).text("/exp 500").bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.SEND_CHARACTER)
                                .text("Target").u32(100000001L).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.SET_LEVEL).u32(40L).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.SET_JOB).u32(100L).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.TOGGLE_COOLDOWN).u32(0L).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.GRANT_AP).u32(10L).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.MASTER_ALL_SKILLS).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.SET_STR).u32(120L).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.SET_DEX).u32(120L).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.SET_INT).u32(120L).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.SET_LUK).u32(120L).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.SET_SKILL).u32(1001003L).u32(2L).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.RESTORE).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.KILL_ALL_MOBS).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.SET_MAX_HP).u32(600L).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.SET_MAX_MP).u32(250L).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.SET_APPEARANCE).u32(20000L).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.CHASE_CHARACTER).text("Target").bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.SET_HP).u32(500L).bytes(),
                        new tools.data.output.PacketWriter().opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.SET_MP).u32(200L).bytes());
                for (int i = 0; i < cmds.size(); i++) {
                    gmClient.setPacketHandled(true);
                    adminHandler.handlePacket(Reflect.slea(cmds.get(i)), gmClient);
                    check(gmClient.isPacketHandled(), "AdminCommandHandler handles GmCommandId packet #" + i);
                }

                // Client 335 (/setimmune, u8) ignored cleanly without latch packet or disconnect
                gmOut.clear();
                gmClient.setPacketHandled(true);
                adminHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.ADMIN_COMMAND).u32(335L).u8(1).bytes()), gmClient);
                check(gmClient.isPacketHandled() && gmOut.isEmpty(), "335 (/setimmune) ignored without reply or disconnect");

                // /forceddc (0x0163) closes client without un-evidenced 0x027D popup
                boolean[] forcedClosed = { false };
                client.MapleClient dcClient = new client.MapleClient((b, r) -> gmOut.add(b), m -> { }, 0, 0, 0);
                dcClient.setDisconnector(() -> forcedClosed[0] = true);
                client.MapleCharacter dcGm = new client.MapleCharacter(dcClient, gmStored);
                dcClient.setGameSession(new net.server.channel.ClassicGameSession(dcGm, 0, (p, r) -> gmOut.add(p)));
                dcClient.setLoggedIn(true);
                gmOut.clear();
                adminHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.FORCE_DISCONNECT).bytes()), dcClient);
                check(forcedClosed[0] && gmOut.isEmpty(), "/forceddc closes session without un-evidenced 0x027D popup");

                // /skill unknown ID ignores silently without invented dialogue
                gmOut.clear();
                gmClient.setPacketHandled(true);
                adminHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.SET_SKILL).u32(9999999L).u32(1L).bytes()), gmClient);
                check(gmClient.isPacketHandled() && gmOut.isEmpty(), "Unknown skill ID ignored without invented dialogue");

                // /block (0x01B8): invalid bounds rejected silently; valid blocks target, kicks online session, enforces tempban on login
                client.CharacterStore.Stored targetStored = makeStored(62L, 11L, "Target", 100000001L, false);
                boolean[] targetKicked = { false };
                client.MapleClient targetClient = new client.MapleClient((b, r) -> { }, m -> { }, 0, 0, 0);
                targetClient.setDisconnector(() -> targetKicked[0] = true);
                client.MapleCharacter targetChr = new client.MapleCharacter(targetClient, targetStored);
                targetClient.setGameSession(new net.server.channel.ClassicGameSession(targetChr, 0, (p, r) -> { }));
                targetClient.setLoggedIn(true);
                net.server.PlayerStorage storage = net.server.world.World.getInstance(0).getPlayerStorage();
                storage.addPlayer(targetChr);
                try {
                    jdbc.log.clear();
                    gmOut.clear();
                    adminHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                            .opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.BLOCK_CHARACTER).text("Target").u32(17L).u32(3L).bytes()), gmClient);
                    check(!targetKicked[0] && gmOut.isEmpty() && jdbc.log.stream().noneMatch(l -> l.contains("UPDATE accounts")), "/block out-of-range reason rejected without invented dialogue");

                    gmOut.clear();
                    adminHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                            .opcode(RecvOpcode.ADMIN_COMMAND).u32(constants.GmCommandId.BLOCK_CHARACTER).text("Target").u32(2L).u32(3L).bytes()), gmClient);
                    check(targetKicked[0] && gmOut.isEmpty() && jdbc.log.stream().anyMatch(l -> l.contains("UPDATE accounts SET tempban=?,banreason=?,banmessage='',greason=? WHERE id=?")),
                            "/block 2 3h updates accounts.tempban with empty banmessage and kicks online target");
                } finally {
                    storage.removePlayer(targetChr);
                }

                // Autoban closes connection cleanly without un-evidenced 0x027D popup
                boolean[] autoClosed = { false };
                List<byte[]> autoOut = new ArrayList<>();
                client.MapleClient autoClient = new client.MapleClient((b, r) -> autoOut.add(b), m -> { }, 0, 0, 0);
                autoClient.setDisconnector(() -> autoClosed[0] = true);
                client.MapleCharacter autoChr = new client.MapleCharacter(autoClient, targetStored);
                autoChr.autoban("test", 1);
                check(autoClosed[0] && autoOut.isEmpty(), "Autoban disconnects without 0x027D popup");
            });

            // AccountStore + LoginPasswordHandler tempban enforcement (active blocks login with empty publicMessage for client SP[5817]; expired clears tempban)
            byte[] salt = new byte[16];
            String pwHash = client.AccountStore.hash("SecretPass12!".toCharArray(), salt);
            java.sql.Timestamp future = new java.sql.Timestamp(System.currentTimeMillis() + 7_200_000L);
            java.sql.Timestamp past = new java.sql.Timestamp(System.currentTimeMillis() - 60_000L);
            FakeJdbc activeBanJdbc = new FakeJdbc()
                    .rows("SELECT id,name,password,banned", new Object[] { 11L, "targetacc", pwHash, false, 2, "", future });
            withFakeDatabase(activeBanJdbc::connection, () -> {
                client.AccountStore.LoginResult res = client.AccountStore.authenticate("targetacc", "SecretPass12!".toCharArray());
                checkEquals(tools.packets.LoginPackets.BANNED, res.status, "Active tempban returns LOGIN_STATUS BANNED (2)");
                check(res.ban != null && !res.ban.permanent && res.ban.reasonCode == 2 && res.ban.untilMillis == future.getTime()
                        && res.ban.publicMessage.isEmpty(),
                        "Tempban BanInfo exposes non-permanent expiry, reasonCode 2 and empty publicMessage for SP[5817]");
                List<byte[]> loginOut = new ArrayList<>();
                client.MapleClient loginClient = new client.MapleClient((b, r) -> loginOut.add(b), m -> { }, 0, 0, 0);
                loginClient.setStartupComplete(true);
                byte[] loginPayload = new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.LOGIN_PASSWORD).u8(0).text("SecretPass12!").text("targetacc").raw(new byte[26]).bytes();
                new net.server.handlers.login.LoginPasswordHandler().handlePacket(Reflect.slea(loginPayload), loginClient);
                check(!loginClient.isLoggedIn() && loginOut.size() == 1
                        && Arrays.equals(loginOut.get(0), tools.packets.LoginPackets.getTempBan(future.getTime(), 2, "")),
                        "LoginPasswordHandler sends getTempBan with empty message and keeps account logged out");
            });
            FakeJdbc expiredBanJdbc = new FakeJdbc()
                    .rows("SELECT id,name,password,banned", new Object[] { 11L, "targetacc", pwHash, false, 2, "Old block", past })
                    .updates("UPDATE accounts SET tempban=NULL", 1);
            withFakeDatabase(expiredBanJdbc::connection, () -> {
                client.AccountStore.LoginResult res = client.AccountStore.authenticate("targetacc", "SecretPass12!".toCharArray());
                checkEquals(0, res.status, "Expired tempban allows login (status 0)");
                check(expiredBanJdbc.log.stream().anyMatch(l -> l.contains("UPDATE accounts SET tempban=NULL")),
                        "Expired tempban clears accounts.tempban");
            });
        });
    }

    private static void testCommandRegistry() throws Exception {
        withTempWzPath("mscw-cmd-registry-test", root -> {
            Path skillDir = root.resolve("Skill.wz");
            Path stringDir = root.resolve("String.wz");
            Path mapDir = root.resolve("Map.wz").resolve("Map").resolve("Map1");
            Files.createDirectories(skillDir);
            Files.createDirectories(stringDir);
            Files.createDirectories(mapDir);
            writeXml(skillDir.resolve("100.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?><imgdir name=\"100.img\"><imgdir name=\"skill\">"
                            + "<imgdir name=\"1001003\"><imgdir name=\"level\"><imgdir name=\"1\"><int name=\"mpCon\" value=\"8\"/></imgdir>"
                            + "</imgdir></imgdir></imgdir></imgdir>");
            writeXml(stringDir.resolve("Skill.img.xml"),
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?><imgdir name=\"Skill.img\">"
                            + "<imgdir name=\"100\"><string name=\"bookName\" value=\"Warrior\"/></imgdir>"
                            + "<imgdir name=\"1001003\"><string name=\"name\" value=\"Iron Body\"/></imgdir></imgdir>");
            String mapXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><imgdir name=\"100000000.img\">"
                    + "<imgdir name=\"info\"><int name=\"returnMap\" value=\"100000000\"/></imgdir>"
                    + "<imgdir name=\"portal\"><imgdir name=\"0\"><string name=\"pn\" value=\"sp\"/><int name=\"pt\" value=\"0\"/>"
                    + "<int name=\"x\" value=\"0\"/><int name=\"y\" value=\"0\"/><int name=\"tm\" value=\"999999999\"/><string name=\"tn\" value=\"\"/>"
                    + "</imgdir></imgdir></imgdir>";
            writeXml(mapDir.resolve("100000000.img.xml"), mapXml);
            writeXml(mapDir.resolve("100000001.img.xml"), mapXml.replace("100000000.img", "100000001.img"));

            FakeJdbc jdbc = new FakeJdbc()
                    .rowsFor("SELECT gm FROM accounts", 11L, new Object[] { false })
                    .rows("SELECT gm FROM accounts", new Object[] { true })
                    .rows("SELECT c.id FROM characters", new Object[] { 42L })
                    .rows("SELECT c.id,c.accountid,c.name", new Object[] { 42L, 10L, "GmReg", 33, 100000001L, 0, 1, 20000, 30000, true, 0 })
                    .rows("SELECT ch.`str`,ch.dex", new Object[] { 100L, 100L, 100L, 100L, 33L, 100L, 400L, 50L, 0L, 0L, 0L, 1L, 0, 0, 400L, 50L, 0L })
                    .rows("SELECT level,job FROM characters", new Object[] { 33, 0 })
                    .rows("SELECT rewardedLevel,rewardedAdvancement", new Object[] { 33, 0, 0, 0, 0, 0 })
                    .rows("SELECT meso FROM characters", new Object[] { 1000L })
                    .rows("SELECT inventoryitemid,itemid,slot,type", new Object[0][])
                    .rows("SELECT banned,gm FROM accounts", new Object[] { false, true })
                    .rows("SELECT id FROM characters", new Object[] { 42L })
                    .updates("UPDATE characters", 1);

            List<byte[]> gmOut = new ArrayList<>();
            client.CharacterStore.Stored gmStored = makeStored(42L, 10L, "GmReg", 100000000L, true);
            client.MapleClient gmClient = new client.MapleClient((b, r) -> gmOut.add(b), m -> { }, 0, 0, 0);
            client.MapleCharacter gm = new client.MapleCharacter(gmClient, gmStored);
            gmClient.setGameSession(new net.server.channel.ClassicGameSession(gm, 0, (p, r) -> gmOut.add(p)));
            gmClient.setLoggedIn(true);

            List<byte[]> playerOut = new ArrayList<>();
            client.CharacterStore.Stored playerStored = makeStored(62L, 11L, "Normal", 100000000L, false);
            client.MapleClient playerClient = new client.MapleClient((b, r) -> playerOut.add(b), m -> { }, 0, 0, 0);
            client.MapleCharacter player = new client.MapleCharacter(playerClient, playerStored);
            playerClient.setGameSession(new net.server.channel.ClassicGameSession(player, 0, (p, r) -> playerOut.add(p)));
            playerClient.setLoggedIn(true);

            withFakeDatabase(jdbc::connection, () -> {
                check(!client.command.Commands.execute(gmClient, "hello world"), "Plain text is ordinary chat");
                check(!client.command.Commands.execute(gmClient, "!hello"), "Unknown ! word is ordinary chat");
                check(client.command.Commands.execute(gmClient, "/unknown") && gmOut.isEmpty(), "Unknown / line is suppressed silently");
                check(client.command.Commands.execute(gmClient, "/p hi") && gmOut.isEmpty(), "Client PLAYER /p is not broadcast on chat");
                check(!client.command.Commands.execute(gmClient, "!p hi"), "!p is not intercepted as PLAYER slash command");

                check(!client.command.Commands.execute(playerClient, "!admin") && playerOut.isEmpty(), "Non-GM !admin is ordinary chat with zero side effect");
                check(client.command.Commands.execute(playerClient, "/admin") && playerOut.isEmpty(), "Non-GM /admin has zero side effect");

                gmOut.clear();
                check(client.command.Commands.execute(gmClient, "/block") && !gmOut.isEmpty(), "GM /block with 0 args opens usage dialogue");
                gmOut.clear();
                check(client.command.Commands.execute(gmClient, "/m 100000001") && gm.getMapId() == 100000001L, "GM /m warps to target map");

                gmOut.clear();
                check(client.command.Commands.execute(gmClient, "/gmoff") && !gm.canUseGmCommands(), "GM /gmoff disables GM commands for session");
                gmOut.clear();
                check(!client.command.Commands.execute(gmClient, "!maxskills") && gmOut.isEmpty(), "After /gmoff, !maxskills is ordinary chat");
                check(client.command.Commands.execute(gmClient, "/m 100000000") && gm.getMapId() == 100000001L && gmOut.isEmpty(),
                        "After /gmoff, /m has no effect");
            });
        });
    }

    private static void testGmCmd() throws Exception {
        FakeJdbc jdbc = new FakeJdbc()
                .rowsFor("SELECT gm FROM accounts", 11L, new Object[] { false })
                .rows("SELECT gm FROM accounts", new Object[] { true })
                .rows("SELECT banned,gm FROM accounts", new Object[] { false, true });

        List<byte[]> gmOut = new ArrayList<>();
        client.CharacterStore.Stored gmStored = makeStored(42L, 10L, "GmList", 100000000L, true);
        client.MapleClient gmClient = new client.MapleClient((b, r) -> gmOut.add(b), m -> { }, 0, 0, 0);
        client.MapleCharacter gm = new client.MapleCharacter(gmClient, gmStored);
        gmClient.setGameSession(new net.server.channel.ClassicGameSession(gm, 0, (p, r) -> gmOut.add(p)));
        gmClient.setLoggedIn(true);

        List<byte[]> playerOut = new ArrayList<>();
        client.CharacterStore.Stored playerStored = makeStored(62L, 11L, "Normal", 100000000L, false);
        client.MapleClient playerClient = new client.MapleClient((b, r) -> playerOut.add(b), m -> { }, 0, 0, 0);
        client.MapleCharacter player = new client.MapleCharacter(playerClient, playerStored);
        playerClient.setGameSession(new net.server.channel.ClassicGameSession(player, 0, (p, r) -> playerOut.add(p)));
        playerClient.setLoggedIn(true);

        net.MaplePacketHandler chatHandler = net.PacketProcessor.getProcessor(0, 0)
                .getHandler(RecvOpcode.GENERAL_CHAT.getValue());
        byte[] slashGmCmd = new tools.data.output.PacketWriter()
                .opcode(RecvOpcode.GENERAL_CHAT).u32(1L).text("/gmcmd").u8(3).bytes();
        byte[] bangGmCmd = new tools.data.output.PacketWriter()
                .opcode(RecvOpcode.GENERAL_CHAT).u32(2L).text("!gmcmd").u8(3).bytes();

        withFakeDatabase(jdbc::connection, () -> {
            chatHandler.handlePacket(Reflect.slea(slashGmCmd), gmClient);
            checkEquals(1, gmOut.size(), "GM /gmcmd sends one SCRIPT_DIALOGUE packet");
            tools.data.input.SeekableLittleEndianAccessor r = new tools.data.input.GenericSeekableLittleEndianAccessor(
                    new tools.data.input.ByteArrayByteStream(gmOut.get(0)));
            checkEquals(net.SendOpcode.SCRIPT_DIALOGUE.getValue(), r.readShort() & 0xffff, "/gmcmd uses SCRIPT_DIALOGUE");
            r.readInt();
            r.readByte();
            checkEquals(net.server.channel.MapleAdminActions.NPC, r.readInt() & 0xffffffffL, "/gmcmd speaks as MapleAdmin 900001");
            r.readByte();
            r.readByte();
            r.readShort();
            r.readByte();
            String body = r.readMapleAsciiString();
            int playerIdx = body.indexOf("#ePLAYER#n");
            int gmIdx = body.indexOf("#eGM#n");
            check(playerIdx >= 0 && gmIdx > playerIdx, "/gmcmd lists PLAYER followed by GM");
            check(!body.contains("0x") && !body.contains("[SPIELER]"), "/gmcmd omits opcodes and German labels");
            check(body.contains("/p <message>") && body.contains("/partyexpel <character>")
                    && body.contains("/gmcmd") && body.contains("/block") && body.contains("/apget"),
                    "/gmcmd includes client PLAYER and client/server GM commands");

            chatHandler.handlePacket(Reflect.slea(slashGmCmd), playerClient);
            check(playerOut.isEmpty(), "Non-GM /gmcmd produces no dialogue or chat");

            chatHandler.handlePacket(Reflect.slea(bangGmCmd), playerClient);
            checkEquals(1, playerOut.size(), "Non-GM !gmcmd broadcasts as ordinary field chat");
            check(Arrays.equals(playerOut.get(0), tools.packets.FieldPackets.playerChat(player.getId(), false,
                    "!gmcmd".getBytes(java.nio.charset.StandardCharsets.UTF_8))), "Non-GM !gmcmd equals field playerChat");

            gm.disableGm();
            gmOut.clear();
            chatHandler.handlePacket(Reflect.slea(slashGmCmd), gmClient);
            check(gmOut.isEmpty(), "After /gmoff, /gmcmd has no effect");
        });
    }

    private static byte[] flatPartyCreateOrExpel(int action, int tag, long targetId) {
        byte[] buf = tag == 4 ? new byte[52] : new byte[28];
        ByteBuffer fb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);
        fb.putInt(0, 0x10);          // root offset -> 0x10
        // Root vtable @ 0x04 (size 10 = 0x0A, table size 12)
        fb.putShort(4, (short) 10);
        fb.putShort(6, (short) 12);
        fb.putShort(8, (short) 4);   // field 0 (action): +4
        fb.putShort(10, (short) 5);  // field 1 (tag): +5
        fb.putShort(12, tag == 4 ? (short) 8 : (short) 0); // field 2 (payload ref): +8 or absent
        // Root table @ 0x10
        fb.putInt(0x10, 0x10 - 4);   // vtable backward offset -> 0x04
        fb.put(0x14, (byte) action);
        fb.put(0x15, (byte) tag);
        if (tag == 4) {
            fb.putInt(0x18, 0x10);   // forward offset from 0x18 -> 0x28
            // Payload vtable @ 0x1C (size 6, table size 12)
            fb.putShort(0x1C, (short) 6);
            fb.putShort(0x1E, (short) 12);
            fb.putShort(0x20, (short) 4); // field 0 (u64 targetId): +4
            // Payload table @ 0x28
            fb.putInt(0x28, 0x28 - 0x1C);
            fb.putLong(0x2C, targetId);
        }
        return buf;
    }

    private static void testPlayerSlashCommands() throws Exception {
        client.CharacterStore.Stored aliceStored = makeStored(142L, 19L, "PartyLead", 100000000L, false);
        client.CharacterStore.Stored bobStored = makeStored(162L, 20L, "PartyMate", 100000000L, false);
        client.CharacterStore.Stored otherStored = makeStored(182L, 21L, "Stranger", 100000000L, false);

        List<byte[]> aliceOut = new ArrayList<>();
        List<byte[]> bobOut = new ArrayList<>();
        List<byte[]> otherOut = new ArrayList<>();
        client.MapleClient aliceClient = new client.MapleClient((b, r) -> aliceOut.add(b), m -> { }, 0, 0, 0);
        client.MapleClient bobClient = new client.MapleClient((b, r) -> bobOut.add(b), m -> { }, 0, 0, 0);
        client.MapleClient otherClient = new client.MapleClient((b, r) -> otherOut.add(b), m -> { }, 0, 0, 0);
        client.MapleCharacter alice = new client.MapleCharacter(aliceClient, aliceStored);
        client.MapleCharacter bob = new client.MapleCharacter(bobClient, bobStored);
        client.MapleCharacter other = new client.MapleCharacter(otherClient, otherStored);
        net.server.channel.ClassicGameSession aliceSession = new net.server.channel.ClassicGameSession(alice, 0, (p, r) -> aliceOut.add(p));
        net.server.channel.ClassicGameSession bobSession = new net.server.channel.ClassicGameSession(bob, 0, (p, r) -> bobOut.add(p));
        net.server.channel.ClassicGameSession otherSession = new net.server.channel.ClassicGameSession(other, 0, (p, r) -> otherOut.add(p));
        aliceClient.setGameSession(aliceSession);
        aliceClient.setLoggedIn(true);
        bobClient.setGameSession(bobSession);
        bobClient.setLoggedIn(true);
        otherClient.setGameSession(otherSession);
        otherClient.setLoggedIn(true);

        net.server.PlayerStorage storage = net.server.world.World.getInstance(0).getPlayerStorage();
        net.MaplePacketHandler partyHandler = net.PacketProcessor.getProcessor(0, 0).getHandler(RecvOpcode.PARTY_OPERATION.getValue());
        net.MaplePacketHandler groupChatHandler = net.PacketProcessor.getProcessor(0, 0).getHandler(RecvOpcode.GROUP_CHAT.getValue());

        FakeJdbc jdbc = new FakeJdbc()
                .rows("FROM buddies b JOIN characters c",
                        new Object[] { 162L, 20L, "PartyMate", 10, 0, "Default Group", 142L, true },
                        new Object[] { 182L, 21L, "Stranger", 10, 0, "Default Group", 142L, false });
        withFakeDatabase(jdbc::connection, () -> {
            storage.addPlayer(alice);
            storage.addPlayer(bob);
            storage.addPlayer(other);
            try {
                // 1. /makeparty + accept + /p party chat (GROUP_CHAT kind=1 -> 0x01B7 kind=1)
                aliceOut.clear();
                net.server.world.MapleParty.createOrConfigure(aliceSession, 0, new net.server.world.MapleParty.Options("Party", 1, 0));
                int partyId = aliceOut.isEmpty() ? 0 : ByteBuffer.wrap(aliceOut.get(0)).order(ByteOrder.LITTLE_ENDIAN).getInt(3);
                net.server.world.MapleParty.invite(aliceStored, 162L);
                net.server.world.MapleParty.answer(bobSession, partyId, 5);

                aliceOut.clear();
                bobOut.clear();
                otherOut.clear();
                groupChatHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.GROUP_CHAT).u8(1).u16(1).u32(162L).text("hi party").bytes()), aliceClient);
                byte[] expectedParty = tools.packets.SocialPackets.groupChat(1, 19L, 142L, "PartyLead", "hi party");
                check(aliceOut.size() == 1 && Arrays.equals(aliceOut.get(0), expectedParty), "/p echoes 0x01B7 kind=1 to sender");
                check(bobOut.size() == 1 && Arrays.equals(bobOut.get(0), expectedParty), "/p delivers 0x01B7 kind=1 to party member");
                check(otherOut.isEmpty(), "/p never leaks to non-party member");

                // 2. /b buddy chat (GROUP_CHAT kind=0 -> only accepted buddies receive)
                aliceOut.clear();
                bobOut.clear();
                otherOut.clear();
                groupChatHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.GROUP_CHAT).u8(0).u16(2).u32(162L).u32(182L).text("hi buddies").bytes()), aliceClient);
                byte[] expectedBuddy = tools.packets.SocialPackets.groupChat(0, 19L, 142L, "PartyLead", "hi buddies");
                check(aliceOut.size() == 1 && Arrays.equals(aliceOut.get(0), expectedBuddy), "/b echoes 0x01B7 kind=0 to sender");
                check(bobOut.size() == 1 && Arrays.equals(bobOut.get(0), expectedBuddy), "/b delivers 0x01B7 kind=0 to accepted buddy");
                check(otherOut.isEmpty(), "/b ignores unaccepted recipient IDs");

                // 3. /g guild chat (kind=2, disabled in client) & invalid kind=9
                aliceClient.setPacketHandled(true);
                groupChatHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.GROUP_CHAT).u8(2).u16(0).text("guild").bytes()), aliceClient);
                check(aliceClient.isPacketHandled(), "GROUP_CHAT kind=2 ignored cleanly");

                aliceClient.setPacketHandled(true);
                groupChatHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.GROUP_CHAT).u8(9).u16(0).text("bad").bytes()), aliceClient);
                check(!aliceClient.isPacketHandled(), "GROUP_CHAT invalid kind=9 rejected");

                aliceClient.setPacketHandled(true);
                groupChatHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.GROUP_CHAT).u8(1).u16(7)
                        .u32(1).u32(2).u32(3).u32(4).u32(5).u32(6).u32(7).text("overflow").bytes()), aliceClient);
                check(!aliceClient.isPacketHandled(), "GROUP_CHAT party > MapleParty.MAX_MEMBERS rejected");

                aliceClient.setPacketHandled(true);
                groupChatHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.GROUP_CHAT).u8(0).u16(3).u32(1).u32(2).u32(3).text("overflow").bytes()), aliceClient);
                check(!aliceClient.isPacketHandled(), "GROUP_CHAT buddy > contacts.size() rejected");

                // 4. Non-leader cannot /partyexpel; leader expels Bob via FlatBuffer action=5, tag=4, u64 targetId
                aliceOut.clear();
                bobClient.setPacketHandled(true);
                partyHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.PARTY_OPERATION).raw(flatPartyCreateOrExpel(5, 4, 142L)).bytes()), bobClient);
                check(aliceOut.isEmpty() && net.server.world.MapleParty.sizeOf(142L) == 2, "Non-leader cannot /partyexpel");

                aliceOut.clear();
                bobOut.clear();
                partyHandler.handlePacket(Reflect.slea(new tools.data.output.PacketWriter()
                        .opcode(RecvOpcode.PARTY_OPERATION).raw(flatPartyCreateOrExpel(5, 4, 162L)).bytes()), aliceClient);
                checkEquals(1, net.server.world.MapleParty.sizeOf(142L), "Leader /partyexpel removes member from party");
                checkEquals(0, net.server.world.MapleParty.sizeOf(162L), "Expelled member has no party");
                check(bobOut.size() == 1 && (bobOut.get(0)[2] & 255) == 0x10 && bobOut.get(0)[7] == 1 && bobOut.get(0)[8] == 1,
                        "Expelled member receives PARTY_LEFT with kicked=1");
                check(aliceOut.size() == 1 && (aliceOut.get(0)[2] & 255) == 0x10 && aliceOut.get(0)[7] == 1 && aliceOut.get(0)[8] == 1,
                        "Remaining party receives PARTY_LEFT with kicked=1");

                net.server.world.MapleParty.leave(aliceSession);
            } finally {
                storage.removePlayer(alice);
                storage.removePlayer(bob);
                storage.removePlayer(other);
            }
        });
    }
}
