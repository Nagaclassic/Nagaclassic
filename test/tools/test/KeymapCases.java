// Credits: NagasakiGG
package tools.test;

import client.MapleKeyBinding;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import tools.packets.KeymapPackets;

/** Function key layout; the 18.11 reader consumed these packets exactly (analysis/keymap/keyproof.py). */
final class KeymapCases {

    private KeymapCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("keymap.default", () -> KeymapPackets.getKeymap(Collections.emptyMap(), null));
        c.put("keymap.changed", () -> {
            Map<Integer, Map<Integer, MapleKeyBinding>> presets = new TreeMap<>();
            Map<Integer, MapleKeyBinding> first = new TreeMap<>();
            first.put(18, new MapleKeyBinding(1, 1001003));
            first.put(40, new MapleKeyBinding(2, 2000000));
            first.put(1, new MapleKeyBinding(0, 0));
            presets.put(0, first);
            presets.put(2, Collections.singletonMap(44, new MapleKeyBinding(5, 50)));
            return KeymapPackets.getKeymap(presets, null);
        });
        c.put("keymap.quickslots", () -> KeymapPackets.getKeymap(Collections.emptyMap(), new int[] {44, 82, 71, 73, 29, 83, 79, 81, 2, 3, 4, 5, 16,
                17, 18, 19, 6, 7, 8, 9, 20, 30, 31, 32, 10, 11, 33, 34, 37, 38, 49, 50}));
        c.put("keymap.petAutoHp", () -> KeymapPackets.petAutoHp(2000000));
        c.put("keymap.petAutoMp", () -> KeymapPackets.petAutoMp(2000003));
    }
}
