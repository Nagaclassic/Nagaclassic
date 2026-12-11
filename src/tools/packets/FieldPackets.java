// Credits: NagasakiGG
package tools.packets;

import client.CharacterStore;
import client.ClassicCharacterRecord;
import java.io.IOException;
import net.SendOpcode;
import net.server.channel.ClassicPlayerMovement;
import server.maps.ClassicMaps;
import tools.data.output.PacketWriter;

/**
 * Field transition, chat and remote player packets.
 */
public final class FieldPackets {

    /** Stance used for a remote character placed without movement data. */
    public static final int STANDING = 4;

    private FieldPackets() {
    }

    public static byte[] transition(CharacterStore.Stored c, int channel) throws IOException {
        return transition(c, channel, c.runtime.hp);
    }

    public static byte[] transition(CharacterStore.Stored c, int channel, int currentHp) throws IOException {
        ClassicMaps.MapData map = ClassicMaps.load(c.map);
        map.portal(c.portal);
        PacketWriter w = new PacketWriter().opcode(SendOpcode.SET_FIELD)
                                           .u64(constants.ClassicFormulas.toFileTime(System.currentTimeMillis())).u32(channel)
                                           .u8(0).u32(0).u8(0).u32(0).u32(0).u32(0).u8(0).u16(0).u8(0).u32(c.map)
                                           .u8(c.portal).u32(currentHp);
        writeSetFieldTail(w, map);
        byte[] b = w.bytes();
        if (b.length != 81 + (map.syncEffects ? 1 : 0)) {
            throw new AssertionError("Native transition length");
        }
        return b;
    }

    static void writeSetFieldTail(PacketWriter w, ClassicMaps.MapData map) {
        w.u8(0).u8(0).u8(0).u32(0).u8(0).u8(0);
        if (map.syncEffects) {
            w.u8(0);
        }
        // 28D0350, 94B590, 28D0E00, optional block, 2858DF0, optional texts, 2131440.
        w.u32(0).u8(0).u32(0).u32(0).u8(0).u32(0).text("").text("").u8(0).u32(0);
    }

    public static byte[] playerChat(long characterId, boolean gameMaster, byte[] message) {
        if (characterId < 1 || characterId > 0xffffffffL || message.length < 1 || message.length > 256) {
            throw new IllegalArgumentException("Invalid field chat");
        }
        // Native log mode 10 supplies the white GM backdrop.
        PacketWriter w = new PacketWriter().opcode(SendOpcode.FIELD_CHAT).u32(characterId).u8(gameMaster ? 1 : 0).u32(0)
                                           .text("");
        w.u16(message.length);
        w.raw(message);
        writeEmptyItemLink(w);
        // 281F51D selects the chat log, and 281F850 independently selects the bubble.
        return w.u8(3).u8(0).u8(0).bytes();
    }

    /** 952BB0 / 958F70 consume the full empty link structure even for plain text. */
    public static void writeEmptyItemLink(PacketWriter w) {
        w.text("").text("").u32(0).u32(0).u8(0).u32(0).u32(0).text("").u32(0).text("").u32(0);
    }

    private static final byte[] NO_TEMPORARY_STATS = new byte[147];

    private static final byte[] NO_FIELD_ATTACHMENTS = new byte[75];

    public static byte[] enter(CharacterStore.Stored character, int x, int y, int foothold, int stance) {
        PacketWriter out = new PacketWriter().opcode(SendOpcode.PLAYER_ENTER_FIELD).u32(character.accountId);
        // A leading zero escapes character IDs divisible by 31 in the native pool reader.
        if (character.id % 31 == 0) out.u32(0);
        out.u32(character.id).u32(0);

        // The remote initializer always reads the empty social metadata and status fields.
        out.u32(character.level).text(character.name).text("").u32(0).text("");
        // Guild emblem: background, background colour, mark, mark colour.
        out.u16(0).u8(0).u16(0).u8(0);
        // MSCW 3.0.0 reads one more byte right after the emblem (0x14283B440, stored at +4616); 18.11 (0x1429DB0A0)
        // does not. Without it every later field shifts by one byte and the client crashes when it sees another player.
        out.u8(0);
        // 06.11 2A892C4/2A892D2 read two DWORDs here; the 18.11 initializer 29DB0A0 reads none.
        if (constants.ServerConstants.getClientBuild() < 20261118) out.u32(0).u32(0);
        out.u8(0).u32(0).u32(0).u8(0).u32(0).u8(0);
        out.raw(NO_TEMPORARY_STATS).u16(character.runtime.job).u16(0).u32(0);
        out.raw(ClassicCharacterRecord.avatarLook(character));

        // Empty item effects, overhead text, and other optional field metadata.
        out.u32(0).u32(0).u8(0).u32(0).u32(0).u32(0).u8(0).u32(0).text("").text("");
        out.u32(0).u16(0).u32(0).u32(0).u16(x).u16(y).u8(stance).u16(foothold);
        return out.raw(NO_FIELD_ATTACHMENTS).bytes();
    }

    public static byte[] leave(long characterId) {
        return new PacketWriter().opcode(SendOpcode.PLAYER_LEAVE_FIELD).u32(characterId).bytes();
    }

    /** 2A76560 reads characterId; 2A8D720 reads only the shared movement block. */
    public static byte[] playerMovement(long characterId, ClassicPlayerMovement.Movement movement) {
        if (characterId <= 0 || characterId > 0xffffffffL || movement == null) {
            throw new IllegalArgumentException("Invalid player movement destination");
        }
        return new PacketWriter().opcode(SendOpcode.PLAYER_MOVE)
                .u32(characterId).raw(movement.broadcastData()).bytes();
    }

    /** CField::OnShowEffect (18.11 0x14276ED60): 0x53 CitizenshipGet (0x14277884A), 0x54 CitizenshipGradeUp (0x142778931). */
    public static final int CITIZENSHIP_GET = 0x53;
    public static final int CITIZENSHIP_GRADE_UP = 0x54;

    /** CField::OnShowEffect 0x02D7 with 0 extra bytes for verified 0-arg citizenship effects. */
    public static byte[] showEffect(int effect) {
        if (effect != CITIZENSHIP_GET && effect != CITIZENSHIP_GRADE_UP) {
            throw new IllegalArgumentException("Unsupported field effect: " + effect);
        }
        return new PacketWriter().opcode(SendOpcode.SHOW_EFFECT).u8(effect).bytes();
    }
}
