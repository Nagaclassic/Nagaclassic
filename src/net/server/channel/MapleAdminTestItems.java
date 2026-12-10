// Credits: NagasakiGG
package net.server.channel;

import constants.ItemConstants;
import client.CharacterStore;
import client.EquipmentStore;
import client.MesoStore;
import client.SkillStore;
import client.inventory.ClassicEquipment;
import client.inventory.ItemStore;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import server.CraftingFactory;
import server.MapleInventoryManipulator;
import tools.DatabaseConnection;
import tools.packets.StatPackets;

/**
 * Test item sets of the Maple Administrator (NPC 900001, The Manager's Room 900000000) for the open client
 * tests, like MoopleEurope's "Get test items" menu. GM only (MapleAdminActions).
 */
public final class MapleAdminTestItems {

    /** One set: a menu name and {itemId, count} entries (count 1 for equipment). */
    static final class Set {

        final String name;
        final List<int[]> items;

        Set(String name, int[]... items) {
            this.name = name;
            List<int[]> list = new ArrayList<>();
            Collections.addAll(list, items);
            this.items = Collections.unmodifiableList(list);
        }
    }

    static final List<Set> SETS;

    static {
        List<Set> sets = new ArrayList<>();
        sets.add(new Set("Crafting materials and catalysts (tests C1-C6)", new int[] { 4010000, 50 }, new int[] { 4010001, 20 }, new int[] { 4020000, 20 },
                new int[] { 4000049, 30 }, new int[] { 4000063, 30 }, new int[] { 4003009, 10 }, new int[] { 4020100, 10 }, new int[] { 4130000, 5 },
                new int[] { 4130001, 5 }, new int[] { 4130002, 5 }, new int[] { 4130003, 5 }));
        sets.add(new Set("Potions, buff potions and profession kits (tests P1-P4)", new int[] { 2000000, 50 }, new int[] { 2000001, 50 },
                new int[] { 2000002, 50 }, new int[] { 2000003, 50 }, new int[] { 2002000, 10 }, new int[] { 2002001, 10 }, new int[] { 2002002, 10 },
                new int[] { 2002003, 10 }, new int[] { 2002004, 10 }, new int[] { 2023000, 5 }, new int[] { 2002005, 3 }, new int[] { 2002006, 3 },
                new int[] { 2002007, 3 }, new int[] { 2002008, 3 }, new int[] { 2002009, 3 }, new int[] { 2002010, 3 }));
        sets.add(new Set("Equipment of every category (tests E1-E4)", new int[] { 1002000, 1 }, new int[] { 1032000, 1 }, new int[] { 1040001, 1 },
                new int[] { 1050000, 1 }, new int[] { 1060001, 1 }, new int[] { 1072000, 1 }, new int[] { 1082000, 1 }, new int[] { 1092000, 1 },
                new int[] { 1102000, 1 }, new int[] { 1302000, 1 }));
        SETS = Collections.unmodifiableList(sets);
    }

    private MapleAdminTestItems() {
    }

    /** The #L menu of the sets. */
    static String menu() {
        StringBuilder text = new StringBuilder("Which test items?\r\n#b");
        for (int i = 0; i < SETS.size(); i++) {
            text.append("#L").append(i).append('#').append(SETS.get(i).name).append("#l\r\n");
        }
        return text.append("#k").toString();
    }

    /**
     * Gives one set; returns the chat line for the NPC. Stackables are added in one transaction (nothing is
     * given if the bag is full); equipment goes into free equipment slots one by one.
     */
    static String give(ClassicGameSession session, int index) throws Exception {
        Set set = SETS.get(index);
        CharacterStore.Stored character = session.currentCharacter();
        List<ItemStore.Change> changes = new ArrayList<>();
        try {
            DatabaseConnection.runTransaction(connection -> {
                for (int[] item : set.items) {
                    if (!ItemConstants.isEquip(item[0])) {
                        changes.addAll(ItemStore.add(connection, character.accountId, character.id, item[0], item[1], MapleInventoryManipulator.RULES));
                    }
                }
            });
        } catch (ItemStore.FullInventoryException full) {
            return "Your inventory is full; nothing was given.";
        }
        MapleInventoryManipulator.announceChanges(session.getPlayer().getClient(), changes);
        for (int[] item : set.items) {
            if (ItemConstants.isEquip(item[0])) {
                EquipmentStore.Item given = EquipmentStore.giveEquipment(character.accountId, character.id, item[0], ClassicEquipment.slotFor(item[0]));
                // INVENTORY_CHANGED operation 0 per piece, as for crafted or picked-up equipment.
                session.getSend().packet(tools.packets.InventoryPackets.equipmentAdded(given.bagSlot, item[0]), "local_admin_equipment");
            }
        }
        return "Given: " + set.name + ".";
    }

    /** Sets every profession to the crafting level (1..9, 0 = not learned) with no EXP. */
    static void craftingLevel(ClassicGameSession session, int level) throws Exception {
        CharacterStore.Stored character = session.currentCharacter();
        Map<Integer, Integer> values = new LinkedHashMap<>();
        DatabaseConnection.runTransaction(connection -> {
            for (int profession = 0; profession < 6; profession++) {
                int skill = CraftingFactory.professionSkill(profession);
                int value = level == 0 ? 0 : CraftingFactory.pack(level, 0);
                SkillStore.setSkillValue(connection, character.id, skill, value);
                values.put(skill, value);
            }
        });
        session.getSend().packet(StatPackets.skillUpdates(values), "local_admin_crafting_level");
    }

    /** Adds meso (MoopleDEV gainMeso with the overflow check). */
    static long meso(ClassicGameSession session, long amount) throws Exception {
        CharacterStore.Stored character = session.currentCharacter();
        Long meso = DatabaseConnection.inOptionalTransaction(connection -> {
            long updated = MesoStore.gainMeso(connection, character.id, amount);
            return updated < 0 ? null : updated;
        });
        if (meso == null) {
            return -1;
        }
        session.getSend().packet(StatPackets.meso(meso, false), "local_admin_meso");
        session.getSend().packet(StatPackets.mesoReward(amount), "local_admin_meso_notice");
        return meso;
    }
}
