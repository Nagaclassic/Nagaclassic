// Credits: NagasakiGG
package tools.packets;

import client.BeautyAlbumStore;
import java.util.List;
import java.util.Map;
import net.SendOpcode;
import tools.data.output.PacketWriter;

/**
 * Beauty Album results and snapshot.
 */
public final class BeautyAlbumPackets {

    private BeautyAlbumPackets() {
    }

    public static byte[] result(int action, int category, Map<Integer, Integer> looks) {
        PacketWriter packet = header(action, category, looks != null);
        if (looks != null) writeCategory(packet, looks);
        return packet.bytes();
    }

    public static byte[] snapshot(List<Map<Integer, Integer>> categories) {
        PacketWriter packet = header(0, 0, true).u32(categories.size());
        for (Map<Integer, Integer> looks : categories) writeCategory(packet, looks);
        return packet.bytes();
    }

    private static PacketWriter header(int action, int category, boolean success) {
        // The native response clears the Beauty Album's wait state even on failure.
        return new PacketWriter().opcode(SendOpcode.BEAUTY_ALBUM_RESULT).u8(action)
                .u8(success ? 0 : 1).u32(category).u8(success ? 1 : 0);
    }

    private static void writeCategory(PacketWriter packet, Map<Integer, Integer> looks) {
        packet.u8(BeautyAlbumStore.BASE_SLOTS).u8(0).u16(looks.size());
        for (Map.Entry<Integer, Integer> look : looks.entrySet()) {
            packet.u16(look.getKey()).u32(look.getValue()).u32(0);
        }
    }
}
