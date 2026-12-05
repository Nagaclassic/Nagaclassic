package net.server.handlers.login;

import server.MapleItemInformationProvider;
import java.io.IOException;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.RecvOpcode;
import tools.PacketIO;

/**
 * Recovered Classic character-creation packet fields; no legacy game codec.
 */
public final class ClassicCharacters {

    public static final class Creation {

        public final String name;
        public final int gender, skin, face, hair, strength, dexterity, intelligence, luck;
        public final Map<Integer, Integer> equipment;

        Creation(String name, int gender, int skin, int face, int hair, int[] stats, Map<Integer, Integer> equipment) {
            this.name = name;
            this.gender = gender;
            this.skin = skin;
            this.face = face;
            this.hair = hair;
            strength = stats[0];
            dexterity = stats[1];
            intelligence = stats[2];
            luck = stats[3];
            this.equipment = Collections.unmodifiableMap(equipment);
        }
    }

    public static Creation parseCreation(byte[] packet) throws IOException {
        // Real8A request: name, two context/check words, class/subclass, four
        // DWORD stats, gender/skin/concrete hair, six keyed choice pairs,
        // five zero words, repeated WORD stats and a final zero WORD.
        if (packet.length < 4 || PacketIO.u16(packet, 0) != RecvOpcode.CREATE_CHAR.getValue()) {
            throw new IOException("Expected character creation request");
        }
        ByteBuffer b = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        b.position(2);
        try {
            int n = b.getShort() & 65535;
            if (n < 3 || n > 12 || b.remaining() < n + 124) {
                throw new IOException("Truncated character creation request");
            }
            byte[] text = new byte[n];
            b.get(text);
            String name = new String(text, StandardCharsets.US_ASCII);
            if (!name.matches("[A-Za-z0-9]{3,12}")) {
                throw new IOException("Unsupported character name");
            }
            long context = b.getInt() & 0xffffffffL;
            // Opaque check word, never used as account identity.
            b.getInt();
            int job = b.getInt(), subclass = b.getShort() & 65535;
            if (context != 0 || job != 0 || subclass != 0) {
                throw new IOException("Only local beginner creation is configured");
            }
            int[] stats = new int[4];
            int sum = 0;
            for (int i = 0; i < 4; i++) {
                stats[i] = b.getInt();
                if (stats[i] < 4 || stats[i] > 12) {
                    throw new IOException("Invalid creation stat");
                }
                sum += stats[i];
            }
            if (sum != 25) {
                throw new IOException("Invalid creation stat total");
            }
            int gender = b.getInt(), skin = b.getInt(), hair = b.getInt(), count = b.getInt();
            if (gender < 0 || gender > 1 || skin < 0 || skin > 4 || count != 6) {
                throw new IOException("Unsupported local appearance selection");
            }
            Map<Integer, Integer> choices = new HashMap<Integer, Integer>();
            for (int i = 0; i < count; i++) {
                int key = b.getInt(), value = b.getInt();
                if (key < 1 || key > 6 || value < 1 || choices.put(key, value) != null) {
                    throw new IOException("Invalid appearance choice map");
                }
            }
            for (int i = 0; i < 5; i++) {
                if (b.getInt() != 0) {
                    throw new IOException("Unsupported optional creation fields");
                }
            }
            for (int i = 0; i < 4; i++) {
                if ((b.getShort() & 65535) != stats[i]) {
                    throw new IOException("Creation stat copies disagree");
                }
            }
            if (b.getShort() != 0 || b.hasRemaining()) {
                throw new IOException("Unsupported creation tail");
            }
            int face = choices.get(1), baseHair = choices.get(2);
            asset("Face", face);
            asset("Hair", baseHair);
            asset("Hair", hair);
            asset("Coat", choices.get(3));
            asset("Pants", choices.get(4));
            asset("Shoes", choices.get(5));
            asset("Weapon", choices.get(6));
            Map<Integer, Integer> equipment = new TreeMap<Integer, Integer>();
            equipment.put(5, choices.get(3));
            equipment.put(6, choices.get(4));
            equipment.put(7, choices.get(5));
            equipment.put(11, choices.get(6));
            return new Creation(name, gender, skin, face, hair, stats, equipment);
        } catch (BufferUnderflowException e) {
            throw new IOException("Truncated creation fields", e);
        }
    }

    private static void asset(String group, int id) throws IOException {
        if (id < 1 || !MapleItemInformationProvider.getInstance().hasCharacterAsset(group, id)) {
            throw new IOException("Unconfigured appearance asset");
        }
    }

    public static long parseDeletion(byte[] packet) throws IOException {
        if (packet == null || packet.length != 6 || PacketIO.u16(packet, 0) != RecvOpcode.DELETE_CHAR.getValue()) {
            throw new IOException("Invalid character deletion request");
        }
        long id = Integer.toUnsignedLong(ByteBuffer.wrap(packet, 2, 4).order(ByteOrder.LITTLE_ENDIAN).getInt());
        if (id == 0) throw new IOException("Invalid character ID");
        return id;
    }

    public static void parseCreationOpen(byte[] packet) throws IOException {
        // Native1BCA88C: A8 followed by string16 literal ".".
        if (packet == null || packet.length != 5 || PacketIO.u16(packet, 0) != RecvOpcode.OPEN_CHARACTER_CREATION.getValue() || packet[2] != 1 || packet[3] != 0 || packet[4] != 0x2e) {
            throw new IOException("Unexpected character creation-open request");
        }
    }

    public static String parseNameCheck(byte[] packet) throws IOException {
        if (packet.length < 4 || PacketIO.u16(packet, 0) != RecvOpcode.CHECK_CHAR_NAME.getValue()) {
            throw new IOException("Expected character name check");
        }
        int n = PacketIO.u16(packet, 2);
        if (n < 3 || n > 12 || packet.length != 4 + n) {
            throw new IOException("Invalid character name request size");
        }
        String name = new String(packet, 4, n, StandardCharsets.US_ASCII);
        if (!name.matches("[A-Za-z0-9]{3,12}")) {
            throw new IOException("Unsupported character name");
        }
        return name;
    }

}
