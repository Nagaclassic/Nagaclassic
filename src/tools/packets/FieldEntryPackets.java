package tools.packets;

import client.CashShopStore;
import client.CharacterStore;
import client.ClassicCharacterRecord;
import client.GameRuntimeStore;
import client.inventory.ClassicEquipment;
import client.inventory.ItemStore;
import client.inventory.MapleInventoryType;
import java.io.IOException;
import java.nio.*;
import java.security.SecureRandom;
import java.util.*;
import net.SendOpcode;
import server.maps.ClassicMaps;
import server.quest.ClassicRoger;
import tools.data.output.PacketWriter;

/**
 * Native 1A9 with stored character stats, equipment and skills.
 */
public final class FieldEntryPackets {

    private FieldEntryPackets() {
    }

    public static byte[] encode(CharacterStore.Stored character, int channel) throws Exception {
        ClassicMaps.load(character.map).portal(character.portal);
        SecureRandom rng = new SecureRandom();
        return body(character.record(), fullData(character), channel, System.currentTimeMillis(), rng.nextInt(), rng.nextInt(), rng.nextInt());
    }

    public static byte[] fullData(CharacterStore.Stored character) throws Exception {
        byte[] record = character.record();
        ClassicRoger.State roger = ClassicRoger.state(character.id);
        List<ItemStore.Stack> stacks;
        Map<Integer, String> questRecords;
        Map<Integer, Integer> flags;
        try (java.sql.Connection connection = tools.DatabaseConnection.getConnection()) {
            stacks = ItemStore.stacks(connection, character.id, false);
            questRecords = server.quest.RecurringQuests.records(connection, character.id, System.currentTimeMillis());
            flags = client.inventory.InventoryStore.flags(connection, character.id);
        }
        return fullData(record, character.equipment, GameRuntimeStore.listEquipment(character.id), CashShopStore.CASH_BAG_CAPACITY, GameRuntimeStore.listSkills(character.id), CashShopStore.bag(character), roger == ClassicRoger.State.HAS_APPLE, stacks, GameRuntimeStore.meso(character.id), questRecords, flags);
    }

    static byte[] fullData(byte[] record, Map<Integer, Integer> equipment, List<GameRuntimeStore.Item> bag, int capacity, Map<Integer, Integer> skills, List<CashShopStore.BagItem> cashBag, boolean rogerApple, List<ItemStore.Stack> stacks, long meso) throws IOException {
        return fullData(record, equipment, bag, capacity, skills, cashBag, rogerApple, stacks, meso, Collections.<Integer, String>emptyMap());
    }

    static byte[] fullData(byte[] record, Map<Integer, Integer> equipment, List<GameRuntimeStore.Item> bag, int capacity, Map<Integer, Integer> skills, List<CashShopStore.BagItem> cashBag, boolean rogerApple, List<ItemStore.Stack> stacks, long meso,
            Map<Integer, String> questRecords) throws IOException {
        return fullData(record, equipment, bag, capacity, skills, cashBag, rogerApple, stacks, meso, questRecords, Collections.<Integer, Integer>emptyMap());
    }

    /** flags: item flag bytes of ordinary equipment by position (worn negative, bag positive). */
    static byte[] fullData(byte[] record, Map<Integer, Integer> equipment, List<GameRuntimeStore.Item> bag, int capacity, Map<Integer, Integer> skills, List<CashShopStore.BagItem> cashBag, boolean rogerApple, List<ItemStore.Stack> stacks, long meso,
            Map<Integer, String> questRecords, Map<Integer, Integer> flags) throws IOException {
        if (record == null || record.length < 108) {
            throw new IllegalArgumentException("Base stats record is truncated");
        }
        int statsLength = ClassicCharacterRecord.statsLength(record);
        if (record.length < statsLength || capacity < 0 || capacity > 24 || bag.size() > capacity || cashBag.size() > 2 * capacity + CashShopStore.WORN_SLOTS || skills.size() > 65535) {
            throw new IllegalArgumentException("Invalid CharacterData bounds");
        }
        boolean items = !equipment.isEmpty() || !bag.isEmpty();
        boolean cashItems = cashBag.stream().anyMatch(entry -> entry.type == CashShopStore.CASH_ITEMS);
        boolean cashEquipment = cashBag.stream().anyMatch(entry -> entry.type == CashShopStore.CASH_EQUIPMENT);
        // USE, SETUP and ETC lists use masks 3, 4 and 5 (3518D0 -> mask objects 3BEF920/8B0/840).
        boolean use = rogerApple || stacks.stream().anyMatch(stack -> stack.type == MapleInventoryType.USE);
        boolean setup = stacks.stream().anyMatch(stack -> stack.type == MapleInventoryType.SETUP);
        boolean etc = stacks.stream().anyMatch(stack -> stack.type == MapleInventoryType.ETC);
        for (ItemStore.Stack stack : stacks) {
            if (stack.slot < 1 || stack.slot > capacity || (rogerApple && stack.type == MapleInventoryType.USE && stack.slot == ClassicRoger.SLOT)) {
                throw new IOException("Stackable item position outside capacity or on the tutorial apple");
            }
        }
        PacketWriter w = new PacketWriter();
        w.u8(1);
        for (int i = 1; i < 100; i++) {
            w.u8((i == 1 && meso > 0) || (i == 2 && items) || (i == 3 && use) || (i == 4 && setup) || (i == 5 && etc) || (i == 6 && cashItems) || (i == 7 && capacity > 0) || (i == 8 && !skills.isEmpty()) || (i == 16 && !questRecords.isEmpty()) || (i == 44 && cashEquipment) ? 1 : 0);
        }
        w.u8(0).u32(0).u8(0).u32(0).u8(0);
        w.raw(record, statsLength);
        w.u8(0).u8(0).u8(0).u8(0);
        // Mask byte 1: meso as u64 (319860 -> CharacterStat +BF), proven before the mask 3 group.
        if (meso > 0) {
            w.u64(meso);
        }
        // Mask 3 also selects the optional group read at 3546B6.
        if (use) {
            w.u32(0);
        }
        if (capacity > 0) {
            for (int i = 0; i < 6; i++) {
                w.u16(capacity);
            }
        }
        if (items) {
            w.u8(0);
            for (Map.Entry<Integer, Integer> entry : new TreeMap<Integer, Integer>(equipment).entrySet()) {
                byte[] item = ClassicEquipment.encode(entry.getKey(), entry.getValue(), flags.getOrDefault(-entry.getKey(), 0));
                w.u16(entry.getKey());
                w.raw(item);
            }
            w.u16(0);
            for (GameRuntimeStore.Item entry : bag) {
                if (entry.bagSlot < 1 || entry.bagSlot > capacity) {
                    throw new IOException("Equipment bag position outside capacity");
                }
                byte[] item = ClassicEquipment.encode(entry.equipSlot, entry.itemId, flags.getOrDefault(entry.bagSlot, 0));
                w.u16(entry.bagSlot);
                w.raw(item);
            }
            for (int i = 0; i < 4; i++) {
                w.u16(0);
            }
        }
        if (cashEquipment) {
            w.u8(0);
            for (CashShopStore.BagItem entry : cashBag) {
                if (entry.type != CashShopStore.CASH_EQUIPMENT || entry.slot <= CashShopStore.WORN_OFFSET) {
                    continue;
                }
                w.u16(entry.slot - CashShopStore.WORN_OFFSET);
                CashShopPackets.addCashItemInformation(w, entry.item);
            }
            w.u16(0);
            writeCashBag(w, cashBag, CashShopStore.CASH_EQUIPMENT, capacity);
            // Empty auxiliary equipment groups read by 35B330.
            w.u16(0).u16(0);
        }
        // 35B030 per stackable tab in the order USE, SETUP, ETC: u16 slot + typed item, ended by u16 0.
        if (use) {
            if (rogerApple) {
                w.u16(ClassicRoger.SLOT);
                InventoryPackets.rogerApple(w);
            }
            writeStacks(w, stacks, MapleInventoryType.USE);
        }
        if (setup) {
            writeStacks(w, stacks, MapleInventoryType.SETUP);
        }
        if (etc) {
            writeStacks(w, stacks, MapleInventoryType.ETC);
        }
        if (cashItems) {
            writeCashBag(w, cashBag, CashShopStore.CASH_ITEMS, capacity);
        }
        // 355EF3..3560DF: one empty special-slot count per set USE/SETUP/ETC mask.
        if (use) {
            w.u32(0);
        }
        if (setup) {
            w.u32(0);
        }
        if (etc) {
            w.u32(0);
        }
        if (!skills.isEmpty()) {
            // Native 3562D4 selects the full learned-skill list. The supported job books do not use
            // master levels.
            w.u8(1).u16(skills.size());
            for (Map.Entry<Integer, Integer> skill : new TreeMap<>(skills).entrySet()) {
                w.u32(skill.getKey()).u32(skill.getValue()).u64(GameRuntimeStore.PERMANENT_SKILL_TIME);
            }
        }
        if (!questRecords.isEmpty()) {
            // Mask 16 (35808E..3580C2): u16 count, {u32 quest record, string "key=value;..."} into the record
            // ex map that the recurring quest checks read (32E3E0); proven by emulating 354070.
            w.u16(questRecords.size());
            for (Map.Entry<Integer, String> entry : questRecords.entrySet()) {
                w.u32(entry.getKey()).text(entry.getValue());
            }
        }
        w.u8(0).u32(0);
        return w.bytes();
    }

    private static void writeStacks(PacketWriter writer, List<ItemStore.Stack> stacks, MapleInventoryType type) {
        for (ItemStore.Stack stack : stacks) {
            if (stack.type == type) {
                writer.u16(stack.slot);
                InventoryPackets.writeBundle(writer, stack.itemId, stack.quantity);
            }
        }
        writer.u16(0);
    }

    private static void writeCashBag(PacketWriter writer, List<CashShopStore.BagItem> bag, int type, int capacity) throws IOException {
        for (CashShopStore.BagItem entry : bag) {
            if (entry.type != type || entry.slot > CashShopStore.WORN_OFFSET) {
                continue;
            }
            if (entry.slot < 1 || entry.slot > capacity) {
                throw new IOException("Cash bag position outside capacity");
            }
            writer.u16(entry.slot);
            CashShopPackets.addCashItemInformation(writer, entry.item);
        }
        writer.u16(0);
    }

    private static byte[] body(byte[] record, byte[] full, int channel, long now, int seed1, int seed2, int seed3) throws IOException {
        if (channel < 0 || channel >= 5 || now < 0 || now > (Long.MAX_VALUE - constants.ClassicFormulas.FILETIME_EPOCH_OFFSET) / 10000) {
            throw new IllegalArgumentException("Invalid field channel or time");
        }
        ByteBuffer stats = ByteBuffer.wrap(record).order(ByteOrder.LITTLE_ENDIAN);
        if (record.length < 108) {
            throw new IllegalArgumentException("Truncated field base stats");
        }
        int shift = ClassicCharacterRecord.statsLength(record) - 108;
        if (record.length < 108 + shift) {
            throw new IllegalArgumentException("Truncated field base stats");
        }
        ClassicMaps.MapData map = ClassicMaps.load(stats.getInt(84 + shift) & 0xffffffffL);
        map.portal(record[88 + shift] & 255);
        PacketWriter w = new PacketWriter().opcode(SendOpcode.SET_FIELD).u64(constants.ClassicFormulas.toFileTime(now))
                                           .u32(channel).u8(0).u32(0).u8(0).u32(0).u32(0).u32(0).u8(1).u16(0).u32(seed1)
                                           .u32(seed2).u32(seed3);
        w.raw(full);
        // 2127D36..2128686: optional account/position absent, neutral flag, then common SET_FIELD tail.
        w.u8(0);
        FieldPackets.writeSetFieldTail(w, map);
        byte[] bytes = w.bytes();
        if (bytes.length != full.length + 84 + (map.syncEffects ? 1 : 0)) {
            throw new AssertionError("Field entry layout");
        }
        return bytes;
    }
}
