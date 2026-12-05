// Credits: NagasakiGG
package tools.packets;

import client.MapleKeyBinding;
import java.util.Collections;
import java.util.Map;
import net.SendOpcode;
import tools.data.output.PacketWriter;

/**
 * Function key packets (MoopleDEV MaplePacketCreator.getKeymap); layout in analysis/keymap/README.md.
 */
public final class KeymapPackets {

    private KeymapPackets() {
    }

    /**
     * Reader 18.11 1A014A0 (06.11 1A91430): per preset u8 (nonzero keeps the client default), else every key as
     * u8 type and u32 action; then u8 (nonzero: 32 quick slots follow, zero: client default quick slots).
     */
    public static byte[] getKeymap(Map<Integer, Map<Integer, MapleKeyBinding>> presets, int[] quickslots) {
        PacketWriter mplew = new PacketWriter().opcode(SendOpcode.KEYMAP);
        for (int preset = 0; preset < MapleKeyBinding.PRESET_COUNT; preset++) {
            Map<Integer, MapleKeyBinding> changed = presets.getOrDefault(preset, Collections.emptyMap());
            if (changed.isEmpty()) {
                mplew.writeByte(1);
                continue;
            }
            mplew.writeByte(0);
            for (int key = 0; key < MapleKeyBinding.KEY_COUNT; key++) {
                MapleKeyBinding binding = changed.getOrDefault(key, MapleKeyBinding.getDefault(key));
                mplew.writeByte(binding.getType());
                mplew.writeInt(binding.getAction());
            }
        }
        mplew.writeBool(quickslots != null);
        if (quickslots != null) {
            for (int key : quickslots) {
                mplew.writeInt(key);
            }
        }
        return mplew.bytes();
    }
}
