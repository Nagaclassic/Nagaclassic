// Credits: NagasakiGG
package tools.test;

import static tools.test.Reflect.t;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Equipment of every category: body parts (client 2A12E0) and the GW_ItemSlotEquip body with the full stat
 * mask (352D50, bit meanings from 426337/4088EB), from the fixture Character.wz items.
 */
final class EquipmentCases {

    private static final String EQUIPMENT = "client.inventory.ClassicEquipment";

    private EquipmentCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("equipment.bodyParts", EquipmentCases::bodyParts);
        // Gloves: DEX, MHP, PDD; ring: STR, MAD, CRT; earrings: MMP, MDD, EVA, CRD; shield: PAD, PDD; cape: Speed, Jump, PDD.
        for (int[] item : new int[][] { { 8, 1082000 }, { 13, 1112000 }, { 4, 1032000 }, { 10, 1092000 }, { 9, 1102000 } }) {
            c.put("equipment.encode." + item[1], () -> WzCases.withFixtures(() -> Reflect.bytes(EQUIPMENT, "encode", t(int.class, int.class), item[0], item[1])));
        }
        // Bound after equipping (attribute 8, extended mask bit 2).
        c.put("equipment.encode.bound", () -> WzCases.withFixtures(() -> Reflect.bytes(EQUIPMENT, "encode", t(int.class, int.class, int.class), 8, 1082000, 8)));
        c.put("equipment.updated.bound", () -> WzCases.withFixtures(() -> Reflect.bytes("tools.packets.InventoryPackets", "equipmentUpdated", t(int.class, int.class, int.class), 8, 1082000, 8)));
        c.put("equipment.added.glove", () -> WzCases.withFixtures(() -> Reflect.bytes("tools.packets.InventoryPackets", "equipmentAdded", t(int.class, int.class), 2, 1082000)));
    }

    private static byte[] bodyParts() throws Exception {
        StringBuilder out = new StringBuilder();
        for (int item : new int[] { 1002000, 1012000, 1022000, 1032000, 1040000, 1050000, 1060000, 1070000, 1082000, 1092000, 1102000, 1112000, 1122000,
                1132000, 1142000, 1302000, 1702000, 1342000, 1802000 }) {
            out.append(item).append('=');
            try {
                out.append(java.util.Arrays.toString((int[]) Reflect.call(EQUIPMENT, "bodyParts", t(int.class), item)));
            } catch (Exception unsupported) {
                out.append("unsupported");
            }
            out.append(" fits13=").append(Reflect.call(EQUIPMENT, "fits", t(int.class, int.class), item, 13)).append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }
}
