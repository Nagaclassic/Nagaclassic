// Credits: NagasakiGG
package tools.packets;

import client.CharacterStore;
import client.ClassicCharacterRecord;
import client.GuildStore;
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

    /**
     * Another player's guild changed: 0x02B5 (0x142842410) reads the character, then the same guild fields as the
     * enter packet and redraws the name tag.
     */
    public static byte[] guildNameTag(long characterId, GuildStore.NameTag guild, long nowMillis) {
        PacketWriter out = new PacketWriter().opcode(SendOpcode.PLAYER_GUILD_NAME_TAG).u32(characterId);
        return writeGuild(out, guild, nowMillis).bytes();
    }

    /**
     * Guild id, name and emblem (background, colour, mark, colour), then whether the Guild Tag shows them under the
     * character (0x14283B440 +4616; the name tag draws guild name and emblem only while it is set). MSCW 3.0.0 reads
     * this byte, 18.11 (0x1429DB0A0) does not; without it every later field shifts and the client crashes.
     */
    private static PacketWriter writeGuild(PacketWriter out, GuildStore.NameTag guild, long nowMillis) {
        out.u32(guild.guildId).text(guild.name);
        out.u16(guild.logoBG).u8(guild.logoBGColor).u16(guild.logo).u8(guild.logoColor);
        return out.u8(guild.shown(nowMillis) ? 1 : 0);
    }

    private static final byte[] NO_TEMPORARY_STATS = new byte[147];

    private static final byte[] NO_FIELD_ATTACHMENTS = new byte[75];

    public static byte[] enter(CharacterStore.Stored character, GuildStore.NameTag guild, int x, int y, int foothold,
                               int stance) {
        PacketWriter out = new PacketWriter().opcode(SendOpcode.PLAYER_ENTER_FIELD).u32(character.accountId);
        // A leading zero escapes character IDs divisible by 31 in the native pool reader.
        if (character.id % 31 == 0) out.u32(0);
        out.u32(character.id).u32(0);

        // The remote initializer always reads the empty social metadata and status fields.
        out.u32(character.level).text(character.name).text("");
        writeGuild(out, guild, System.currentTimeMillis());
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
