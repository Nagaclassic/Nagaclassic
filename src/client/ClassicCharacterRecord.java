package client;

import constants.ClassicJobs;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import tools.PacketIO;
import tools.data.output.PacketWriter;

/**
 * Original358B10/352380/33CF80 layout populated from persisted character state. Unknown optional fields are
 * absent; fixed look buffers remain mandatory.
 */
public final class ClassicCharacterRecord {

    static boolean extendedSp(int job) {
        return job == 0 || inJobMask(job, 100, 0x1c0701c01L, 32) || inJobMask(job, 200, 0x1c0701c01L, 32) || inJobMask(job, 300, 0x701c01, 22) || inJobMask(job, 400, 0x701c01, 22) || (job >= 430 && job < 440) || inJobMask(job, 500, 0x701c01, 22);
    }

    private static boolean inJobMask(int job, int base, long mask, int last) {
        int shift = job - base;
        return shift >= 0 && shift <= last && ((mask >>> shift) & 1) != 0;
    }

    public static int statsLength(byte[] record) {
        return extendedSp(PacketIO.u16(record, 43)) ? 108 + 5 * (record[71] & 255) : 109;
    }

    public static void writeSkillPoints(PacketWriter writer, GameRuntimeStore.Snapshot state) {
        if (!extendedSp(state.job)) {
            writer.u16(0);
            return;
        }
        // Extended SP (32AE20): u8 count, then u8 job level (1st = 1, 2nd = 2, 3rd = 3; 2E3F70) and u32 SP.
        // Every book up to the current advancement is sent, also with 0, so the client's list
        // (CharacterStat +D7) holds an explicit value for each skill tab (getter 870A00 -> 32A090).
        int lastBook = ClassicJobs.advancement(state.job);
        writer.u8(lastBook + 1);
        for (int book = 0; book <= lastBook; book++) {
            writer.u8(book).u32(Math.max(0, state.skillPoints(book)));
        }
    }

    private static byte[] runtime(byte[] original, GameRuntimeStore.Snapshot state, long map, int portal) {
        ByteBuffer b = ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(39, state.level).putShort(43, (short) state.job);
        b.putShort(45, (short) state.strength).putShort(47, (short) state.dexterity)
         .putShort(49, (short) state.intelligence).putShort(51, (short) state.luck);
        b.putInt(53, state.hp).putInt(57, state.maxHp).putInt(61, state.mp).putInt(65, state.maxMp);
        b.putShort(69, (short) state.abilityPoints);
        b.putLong(72, state.experience).putInt(80, state.fame).putInt(84, (int) map).put(88, (byte) portal);
        PacketWriter writer = new PacketWriter();
        writeSkillPoints(writer, state);
        byte[] sp = writer.bytes();
        byte[] record = Arrays.copyOf(original, original.length + sp.length - 1);
        System.arraycopy(original, 72, record, 71 + sp.length, original.length - 72);
        System.arraycopy(sp, 0, record, 71, sp.length);
        return record;
    }

    public static byte[] encode(long id, long account, String name, int gender, int skin, int face, int hair, Map<Integer, Integer> equipment, Map<Integer, Integer> cashEquipment, GameRuntimeStore.Snapshot state, long map, int portal) {
        if (state == null || state.characterId != id) {
            throw new IllegalArgumentException("Persisted character state is required");
        }
        if (id < 1 || id > 0xffffffffL || account < 1 || account > 0xffffffffL) {
            throw new IllegalArgumentException("Character/account outside native ID range");
        }
        if (!name.matches("[A-Za-z0-9]{3,12}") || gender < 0 || gender > 1 || skin < 0 || skin > 255) {
            throw new IllegalArgumentException("Invalid local character identity");
        }
        byte[] look = avatarLook(gender, skin, face, hair, state.job, equipment, cashEquipment);
        ByteBuffer b = ByteBuffer.allocate(132 + look.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0, (int) id);
        b.putInt(4, (int) account);
        b.putInt(8, 0);
        b.position(12);
        b.put(name.getBytes(StandardCharsets.US_ASCII));
        b.put(25, (byte) gender);
        b.put(26, (byte) skin);
        b.putInt(27, 0);
        b.putInt(31, face);
        b.putInt(35, hair);
        long validTime = 132537600000000000L;
        b.putLong(92, validTime);
        b.putInt(100, (int) (validTime >>> 32));
        b.putInt(104, (int) validTime);
        b.position(132);
        b.put(look);
        return runtime(b.array(), state, map, portal);
    }

    /**
     * The 18.11 client (AvatarLook decoder 34E5E0) reads five more u8 flags after the u32 at Look+24A, one per
     * entry of its table 32B3260 {0,1,2,3,5} (stored at Look+24E..252); 33CF80 of 06.11 does not. They are zero
     * here like the following fixed fields, so the 18.11 record is the 06.11 record with five zero bytes added.
     */
    static int lookExtension() {
        return constants.ServerConstants.getClientBuild() >= 20261118 ? 5 : 0;
    }

    public static byte[] avatarLook(CharacterStore.Stored character) {
        return avatarLook(character.gender, character.skin, character.face, character.hair,
                character.runtime.job, character.equipment, character.cashEquipment);
    }

    private static byte[] avatarLook(int gender, int skin, int face, int hair, int job,
            Map<Integer, Integer> equipment, Map<Integer, Integer> cashEquipment) {
        validateEquipment(equipment);
        validateEquipment(cashEquipment);
        Map<Integer, Integer> visible = new TreeMap<>(equipment);
        Map<Integer, Integer> masked = new TreeMap<>();
        for (Map.Entry<Integer, Integer> item : cashEquipment.entrySet()) {
            // Native339720 keeps the ordinary weapon in slot11; its cash cover
            // has a separate DWORD after the two terminated appearance lists.
            if (item.getKey() == 11) {
                continue;
            }
            Integer normal = visible.put(item.getKey(), item.getValue());
            if (normal != null) {
                masked.put(item.getKey(), normal);
            }
        }
        // The same AvatarLook record is decoded in selection and on remote field entry.
        ByteBuffer b = ByteBuffer.allocate(323 + lookExtension() + 5 * (visible.size() + masked.size())).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) gender).put((byte) skin).putInt(0).putInt(face).putInt(job).put((byte) 0).putInt(hair);
        writeEquipment(b, visible);
        writeEquipment(b, masked);
        // Native33CF80 stores these two DWORDs at Look+2D (cash weapon)
        // and Look+31 (ordinary weapon), matching self-avatar339720.
        b.putInt(cashEquipment.containsKey(11) ? cashEquipment.get(11) : 0);
        b.putInt(equipment.containsKey(11) ? equipment.get(11) : 0);
        // The remaining fixed appearance fields have zero defaults.
        return b.array();
    }

    private static void validateEquipment(Map<Integer, Integer> equipment) {
        if (equipment == null || equipment.size() > 31) {
            throw new IllegalArgumentException("Too many appearance slots");
        }
        for (Map.Entry<Integer, Integer> item : equipment.entrySet()) {
            if (item.getKey() == null || item.getKey() < 1 || item.getKey() > 31 || item.getValue() == null || item.getValue() < 1) {
                throw new IllegalArgumentException("Invalid appearance item");
            }
        }
    }

    private static void writeEquipment(ByteBuffer output, Map<Integer, Integer> equipment) {
        for (Map.Entry<Integer, Integer> item : equipment.entrySet()) {
            output.put(item.getKey().byteValue()).putInt(item.getValue());
        }
        output.put((byte) 255);
    }

}
