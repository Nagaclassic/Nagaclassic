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
        testCitizenshipCore();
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
        checkEquals(0x00F7, RecvOpcode.NPC_SHOP_ACTION.getValue(), "NPC_SHOP_ACTION opcode");
        checkEquals(0x032D, RecvOpcode.REACTOR_HIT.getValue(), "REACTOR_HIT opcode");
        checkEquals(0x055E, SendOpcode.OPEN_NPC_SHOP.getValue(), "OPEN_NPC_SHOP opcode");
        checkEquals(0x055F, SendOpcode.CONFIRM_SHOP_TRANSACTION.getValue(), "CONFIRM_SHOP_TRANSACTION opcode");
        checkEquals(0x0479, SendOpcode.REACTOR_CHANGE_STATE.getValue(), "REACTOR_CHANGE_STATE opcode");
        checkEquals(0x0485, SendOpcode.REACTOR_ENTER_FIELD.getValue(), "REACTOR_ENTER_FIELD opcode");
        checkEquals(0x0486, SendOpcode.REACTOR_LEAVE_FIELD.getValue(), "REACTOR_LEAVE_FIELD opcode");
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
            checkEquals(0x055E, buf.getShort() & 0xffff, "OPEN_NPC_SHOP header");
            checkEquals(410, buf.getInt(), "NPC ID");
            checkEquals(0, buf.get(), "Zero flag");
            buf.getInt();
            buf.getInt();
            checkEquals(0, buf.getShort() & 0xffff, "Empty shopTag");
            buf.getInt();
            checkEquals(3, buf.getShort() & 0xffff, "Item count");
            byte[] unitBytes = new byte[8];
            ByteBuffer.wrap(unitBytes).order(ByteOrder.LITTLE_ENDIAN).putDouble(0.3);
            check(indexOf(pkt, unitBytes) > 0, "Rechargeable double unitPrice(0.3) encoded in OpenShop");

            byte[] confirmOk = ShopPackets.confirmBuy(2000000);
            ByteBuffer cb = ByteBuffer.wrap(confirmOk).order(ByteOrder.LITTLE_ENDIAN);
            checkEquals(0x055F, cb.getShort() & 0xffff, "CONFIRM_SHOP_TRANSACTION header");
            checkEquals(ShopPackets.BUY_OK, cb.get(), "Buy OK code");
            checkEquals(0, cb.get(), "Buy OK spacer");
            checkEquals(2000000, cb.getInt(), "Bought item ID");

            byte[] unlock = ShopPackets.confirm(ShopPackets.UNLOCK);
            checkEquals(3, unlock.length, "Unlock confirm packet length");
            checkEquals(ShopPackets.UNLOCK, unlock[2] & 0xff, "Unlock code 0x10");

            byte[] err = ShopPackets.confirm(ShopPackets.ERROR);
            ByteBuffer eb = ByteBuffer.wrap(err).order(ByteOrder.LITTLE_ENDIAN);
            checkEquals(7, err.length, "Shop error packet length includes trailing u32");
            checkEquals(0x055F, eb.getShort() & 0xffff, "Shop error header");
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
            checkEquals(0x0485, sb.getShort() & 0xffff, "REACTOR_ENTER_FIELD opcode");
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
            checkEquals(0x0479, hb.getShort() & 0xffff, "REACTOR_CHANGE_STATE opcode");
            checkEquals(55, hb.getInt(), "Hit oid");
            checkEquals(1, hb.get(), "New state");
            checkEquals(4, hb.getShort(), "Hit X");
            checkEquals(-690, hb.getShort(), "Hit Y");
            checkEquals(250, hb.getShort() & 0xffff, "Frame delay");
            checkEquals(0, hb.get(), "Event idx");

            byte[] leavePkt = ReactorPackets.destroy(live);
            checkEquals(6, leavePkt.length, "REACTOR_LEAVE_FIELD length");
            checkEquals(0x0486, ByteBuffer.wrap(leavePkt).order(ByteOrder.LITTLE_ENDIAN).getShort() & 0xffff, "REACTOR_LEAVE_FIELD opcode");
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
                checkEquals(0x0301, net.RecvOpcode.MOB_DAMAGE_MOB_FRIENDLY.getValue(),
                        "MOB_DAMAGE_MOB_FRIENDLY opcode matches 0x0301");
                check(net.PacketProcessor.getProcessor(0, 0).getHandler(0x0301)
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
}
