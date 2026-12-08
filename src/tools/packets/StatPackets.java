// Credits: NagasakiGG
package tools.packets;

import client.ClassicCharacterRecord;
import client.GameRuntimeStore;
import java.util.Map;
import net.SendOpcode;
import tools.data.output.PacketWriter;

/**
 * Character stat, skill and experience updates.
 */
public final class StatPackets {

    private StatPackets() {
    }

    public static byte[] currentHp(int hp) {
        return new PacketWriter().opcode(SendOpcode.STAT_CHANGED).u8(1).u8(0).u8(0).u32(0x400).u32(hp).u8(0).u8(0)
                                 .bytes();
    }

    public static byte[] abilityStats(GameRuntimeStore.Snapshot state, int mask) {
        return abilityStats(state, mask, state.hp);
    }

    public static byte[] abilityStats(GameRuntimeStore.Snapshot state, int mask, int currentHp) {
        // The first flag calls 2D85BC0(0), releasing the AP sender's request lock.
        PacketWriter w = new PacketWriter().opcode(SendOpcode.STAT_CHANGED).u8(1).u8(0).u8(0).u32(mask | 0x4000);
        if ((mask & 0x40) != 0) {
            w.u16(state.strength);
        }
        if ((mask & 0x80) != 0) {
            w.u16(state.dexterity);
        }
        if ((mask & 0x100) != 0) {
            w.u16(state.intelligence);
        }
        if ((mask & 0x200) != 0) {
            w.u16(state.luck);
        }
        if ((mask & 0xc00) != 0) {
            w.u32(currentHp).u32(state.maxHp);
        }
        if ((mask & 0x3000) != 0) {
            w.u32(state.mp).u32(state.maxMp);
        }
        return w.u16(state.abilityPoints).u8(0).u8(0).bytes();
    }

    public static byte[] skillPoints(GameRuntimeStore.Snapshot state) {
        PacketWriter w = new PacketWriter().opcode(SendOpcode.STAT_CHANGED).u8(0).u8(0).u8(0).u32(0x8000);
        ClassicCharacterRecord.writeSkillPoints(w, state);
        return w.u8(0).u8(0).bytes();
    }

    public static byte[] skillUpdate(GameRuntimeStore.SkillAllocation learned) {
        PacketWriter w = new PacketWriter().opcode(SendOpcode.SKILL_CHANGED).u8(1).u8(0).u8(0)
                                           .u16(learned == null ? 0 : 1);
        if (learned != null) {
            writeSkill(w, learned.skillId, learned.level, learned.masterLevel);
        }
        return w.u8(0).bytes();
    }

    public static byte[] skillUpdates(Map<Integer, Integer> ranks) {
        if (ranks.size() > 65535) {
            throw new IllegalArgumentException("Too many skill records");
        }
        PacketWriter w = new PacketWriter().opcode(SendOpcode.SKILL_CHANGED).u8(1).u8(0).u8(0).u16(ranks.size());
        ranks.forEach((id, rank) -> writeSkill(w, id, rank, 0));
        return w.u8(0).bytes();
    }

    private static void writeSkill(PacketWriter w, int id, int rank, int masterLevel) {
        w.u32(id).u32(rank).u32(masterLevel).u64(GameRuntimeStore.PERMANENT_SKILL_TIME);
    }

    public static byte[] experienceGained(long experience) {
        // Game message 3: standard feed style, 64-bit EXP, no chat or bonus fields.
        return new PacketWriter().opcode(SendOpcode.GAME_MESSAGE)
                .u8(3).u8(1).u64(experience).u8(0).u64(0).bytes();
    }

    /**
     * GAME_MESSAGE 0 (2E19500, drop pickup message), mode 0 at 2E198B3: u32 itemId, u32 count, u8 0. The
     * leading u8 0 shows the message at once (nonzero only accumulates meso, 2E1988B).
     */
    /** Chat log types of {@link #chatMessage}: colours from the chat colour switch 16480E0 (type - 1). */
    public static final int CHAT_YELLOW = 7, CHAT_SYSTEM = 11;

    /**
     * MoopleDEV serverNotice/dropMessage: one line in the player's own chat log, no speech bubble.
     * GAME_MESSAGE subtype 12 (2E04CF4): u32 chat type (above 0x29 the client uses 11), string; the line goes
     * through 167E620 -> 1639C80 -> 1634450 to the colour switch 16480E0: type 7 is 0xFFFFFF00 (yellow),
     * type 11 0xFFFFAFAF (light red).
     */
    public static byte[] chatMessage(int type, String text) {
        if (type < 1 || type > 0x29 || type == 0x22) {
            throw new IllegalArgumentException("Unsupported chat log type");
        }
        return new PacketWriter().opcode(SendOpcode.GAME_MESSAGE).u8(12).u32(type).text(text).bytes();
    }

    public static byte[] itemGained(int itemId, int count) {
        return new PacketWriter().opcode(SendOpcode.GAME_MESSAGE).u8(0).u8(0).u8(0).u32(itemId).u32(count).u8(0).bytes();
    }

    /** GAME_MESSAGE 0 mode 1 at 2E1957A (MoopleDEV getShowMesoGain for a pickup): u8 0, u32 meso, u16 0, u32 0. */
    public static byte[] mesoGained(long meso) {
        return new PacketWriter().opcode(SendOpcode.GAME_MESSAGE).u8(0).u8(0).u8(1).u8(0).u32(meso).u16(0).u32(0).bytes();
    }

    /** GAME_MESSAGE 6 (2E1F8B0, money increase, MoopleDEV inChat meso gain): u64 meso, u32 0 (no reason text). */
    public static byte[] mesoReward(long meso) {
        return new PacketWriter().opcode(SendOpcode.GAME_MESSAGE).u8(6).u64(meso).u32(0).bytes();
    }

    /** STAT_CHANGED with only the fame: mask 0x20000 is a u32 between EXP and meso (18.11 32ABB0, 06.11 319B20). */
    public static byte[] fame(int fame) {
        return new PacketWriter().opcode(SendOpcode.STAT_CHANGED).u8(0).u8(0).u8(0).u32(0x20000).u32(fame).u8(0).u8(0).bytes();
    }

    /** GAME_MESSAGE 5 (MoopleDEV getShowFameGain): i32 amount, "You have gained fame" / "You have lost fame". */
    public static byte[] fameGained(int gain) {
        return new PacketWriter().opcode(SendOpcode.GAME_MESSAGE).u8(5).u32(gain).bytes();
    }

    /** GAME_MESSAGE 35 (client 0x142D5436A -> 0x142DA65E0): u8 townId, u32 contribution; "You have gained %s Contribution (+%d)". */
    public static byte[] citizenshipContributionGain(int townId, int contribution) {
        return new PacketWriter().opcode(SendOpcode.GAME_MESSAGE).u8(35).u8(townId).u32(contribution).bytes();
    }

    public static byte[] experienceProgress(GameRuntimeStore.Snapshot state, boolean leveled) {
        if (!leveled) {
            return runtimeStats(state, GameRuntimeStore.Column.EXPERIENCE);
        }
        PacketWriter w = new PacketWriter().opcode(SendOpcode.STAT_CHANGED).u8(0).u8(0).u8(0);
        w.u32(0x1fc10);
        writeLevel(w, state);
        return w.u64(state.experience).u8(0).u8(0).bytes();
    }

    private static void writeLevel(PacketWriter w, GameRuntimeStore.Snapshot state) {
        // Base maxima: the client adds the passive percentages itself; hp/mp are the real current values.
        w.u32(state.level).u32(state.hp).u32(state.maxHp)
                .u32(state.mp).u32(state.maxMp).u16(state.abilityPoints);
        ClassicCharacterRecord.writeSkillPoints(w, state);
    }

    /**
     * STAT_CHANGED with only the meso: mask bit 0x12 (0x40000) reads a u64 at 319F0F into CharacterStat
     * +BF (the same storage as CharacterData mask byte 1, 319860). The first flag releases the client's
     * request latch (used after a pickup).
     */
    public static byte[] meso(long meso, boolean exclusive) {
        return new PacketWriter().opcode(SendOpcode.STAT_CHANGED).u8(exclusive ? 1 : 0).u8(0).u8(0)
                .u32(0x40000).u64(meso).u8(0).u8(0).bytes();
    }

    /** HP and MP after a consumable: masks 0x400 and 0x1000 (u32 each at 319C67 and 319CD3). */
    public static byte[] recovery(GameRuntimeStore.Snapshot state) {
        return recovery(state, false);
    }

    /** As recovery; exclusive releases the client's request latch (first flag, 2D63942 -> 2CD9970(0)). */
    public static byte[] recovery(GameRuntimeStore.Snapshot state, boolean exclusive) {
        return new PacketWriter().opcode(SendOpcode.STAT_CHANGED).u8(exclusive ? 1 : 0).u8(0).u8(0).u32(0x1400)
                .u32(state.hp).u32(state.mp).u8(0).u8(0).bytes();
    }

    public static byte[] runtimeStats(GameRuntimeStore.Snapshot state, GameRuntimeStore.Column column) {
        // 2E14950 reads three flags, then 319B20 reads the masked CharacterStat fields.
        PacketWriter w = new PacketWriter().opcode(SendOpcode.STAT_CHANGED).u8(0).u8(0).u8(0);
        switch (column) {
            case LEVEL:
                w.u32(0xfc10);
                writeLevel(w, state);
                break;
            case JOB:
                w.u32(0xc020).u16(state.job).u16(0).u16(state.abilityPoints);
                ClassicCharacterRecord.writeSkillPoints(w, state);
                break;
            case STR:
                w.u32(0x40).u16(state.strength);
                break;
            case DEX:
                w.u32(0x80).u16(state.dexterity);
                break;
            case INT:
                w.u32(0x100).u16(state.intelligence);
                break;
            case LUK:
                w.u32(0x200).u16(state.luck);
                break;
            case HP:
                w.u32(0xc00).u32(state.hp).u32(state.maxHp);
                break;
            case MP:
                w.u32(0x3000).u32(state.mp).u32(state.maxMp);
                break;
            case EXPERIENCE:
                w.u32(0x10000).u64(state.experience);
                break;
            case AP:
                w.u32(0x4000).u16(state.abilityPoints);
                break;
            default:
                throw new IllegalArgumentException("No CharacterStat wire field for " + column);
        }
        // No optional notification or damage numbers.
        return w.u8(0).u8(0).bytes();
    }
}
