// Credits: NagasakiGG
package tools.packets;

import client.TemporaryStat;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import net.SendOpcode;
import tools.data.output.PacketWriter;

/**
 * Own temporary stats (MoopleDEV giveBuff / cancelBuff). Layouts: analysis/temp-stat/README.md
 * (18.11 handlers 2D65560 and 2D66110, decoder AA66D0).
 */
public final class BuffPackets {

    private BuffPackets() {
    }

    /** One active entry of an indie stat: source, value, time already passed and whole duration. */
    public static final class Indie {
        final TemporaryStat stat;
        final int reason, value, elapsedMs, termMs;

        public Indie(TemporaryStat stat, int reason, int value, int elapsedMs, int termMs) {
            this.stat = stat;
            this.reason = reason;
            this.value = value;
            this.elapsedMs = elapsedMs;
            this.termMs = termMs;
        }
    }

    /**
     * The indie part of both set packets and of the local reset: 906CA0 walks the indie bits of the mask in ascending
     * order, and 3C27F0 clears the client's list of that stat before it reads the new one. So each packet carries ALL
     * entries of the stat that are active afterwards; a reset of the last one carries count 0. The count is never optional.
     */
    private static void writeIndie(PacketWriter w, Set<TemporaryStat> set, Collection<Indie> active) {
        for (int bit = 0; bit < 82; bit++) {
            for (TemporaryStat stat : set) {
                if (!stat.indie || stat.bit != bit) continue;
                w.u32(active.stream().filter(entry -> entry.stat == stat).count());
                for (Indie entry : active) {
                    // Reason, value, key, elapsed (the client stores now - elapsed), term, u32, two empty u32-counted lists.
                    if (entry.stat == stat) {
                        w.u32(entry.reason).u32(entry.value).u32(0).u32(entry.elapsedMs).u32(entry.termMs).u32(0).u32(0).u32(0);
                    }
                }
            }
        }
    }

    /**
     * TEMPORARY_STAT_SET for one reason (skill ID, or -item ID) and one duration.
     * - Standard stats: value, reason, duration in the decoder's fixed order.
     * - A duration of 0 stands for a state without an end (a toggle): the client stores the end time of a standard
     *   stat but never compares it (field +18 of a stat, e.g. 62C, is only reset); only the icon timer shows it.
     * - Indie stats: writeIndie with every active entry, this buff's included.
     *
     * @param darkSightSpeed what Dark Sight takes from the speed (its WZ speed); only used with that stat
     */
    public static byte[] giveBuff(Map<TemporaryStat, Integer> stats, int reason, int durationMs, Collection<Indie> active, int darkSightSpeed) {
        if (stats.isEmpty() || durationMs < 0) {
            throw new IllegalArgumentException("Empty buff or negative duration");
        }
        Set<TemporaryStat> set = EnumSet.copyOf(stats.keySet());
        int[] mask = TemporaryStat.mask(set);
        boolean wide = TemporaryStat.meets(mask, TemporaryStat.WIDE_VALUE_BITS);
        PacketWriter w = new PacketWriter().opcode(SendOpcode.TEMPORARY_STAT_SET);
        writeMask(w, mask);
        for (int bit : TemporaryStat.STANDARD_ORDER) {
            for (TemporaryStat stat : set) {
                if (!stat.indie && stat.bit == bit) {
                    int value = stats.get(stat);
                    if (wide) {
                        w.u32(value);
                    } else {
                        if (value < Short.MIN_VALUE || value > Short.MAX_VALUE) throw new IllegalArgumentException("Buff value exceeds u16");
                        w.u16(value);
                    }
                    w.u32(reason).u32(durationMs);
                }
            }
        }
        // Decoder AD438A..AD44C6: u16-counted (u32, u8) list, u8, u8, u32.
        w.u16(0).u8(0).u8(0).u32(0);
        if (set.contains(TemporaryStat.DARK_SIGHT)) {
            // AD4C5A -> field 6A4 (no use found), AD4C76 -> field 6B0: for the reason 4001001 the client subtracts it
            // from the speed (90A361).
            w.u32(0).u32(darkSightSpeed);
        }
        writeIndie(w, set, active);
        // Handler tail 2D656B1..: u16, six u8, a u8 for movement-affecting stats, u32, u8.
        w.u16(0).u8(0).u8(0).u8(0).u8(0).u8(0).u8(0);
        if (TemporaryStat.meets(mask, TemporaryStat.MOVEMENT_BITS)) {
            w.u8(0);
        }
        return w.u32(0).u8(0).bytes();
    }

    /**
     * TEMPORARY_STAT_RESET (2D66110): u8, u8, u8, mask, for indie stats the entries that stay (2D6633A -> 906CA0), then a u8
     * for movement-affecting stats.
     */
    public static byte[] cancelBuff(Set<TemporaryStat> stats, Collection<Indie> remaining) {
        if (stats.isEmpty()) {
            throw new IllegalArgumentException("Nothing to reset");
        }
        int[] mask = TemporaryStat.mask(stats);
        PacketWriter w = new PacketWriter().opcode(SendOpcode.TEMPORARY_STAT_RESET).u8(0).u8(0).u8(0);
        writeMask(w, mask);
        writeIndie(w, stats, remaining);
        if (TemporaryStat.meets(mask, TemporaryStat.MOVEMENT_BITS)) {
            w.u8(0);
        }
        return w.bytes();
    }

    /**
     * GIVE_FOREIGN_BUFF (remote user 0x2B7 in 18.11 → 29E26C0, 06.11 0x2BA): u32 character, then the remote decoder
     * AD59F0, then u16 and u8.
     * - The remote decoder reads mask, u8, u8, a u8 value only for Speed, four u32, a u32-counted u32 list,
     *   the indie entries (as local, 3C27F0) and a u8.
     * - The other stats of this server have no remote value; their bits only mark the stat as set.
     */
    public static byte[] giveForeignBuff(long characterId, Map<TemporaryStat, Integer> stats, Collection<Indie> active) {
        if (stats.isEmpty()) {
            throw new IllegalArgumentException("Empty buff");
        }
        Set<TemporaryStat> set = EnumSet.copyOf(stats.keySet());
        PacketWriter w = new PacketWriter().opcode(SendOpcode.GIVE_FOREIGN_BUFF).u32(characterId);
        writeMask(w, TemporaryStat.mask(set));
        w.u8(0).u8(0);
        if (set.contains(TemporaryStat.SPEED)) {
            int speed = stats.get(TemporaryStat.SPEED);
            if (speed < 0 || speed > 255) throw new IllegalArgumentException("Remote speed exceeds u8");
            w.u8(speed);
        }
        w.u32(0).u32(0).u32(0).u32(0).u32(0);
        writeIndie(w, set, active);
        return w.u8(0).u16(0).u8(0).bytes();
    }

    /**
     * CANCEL_FOREIGN_BUFF (0x2B8 in 18.11 → 29E28D0, 06.11 0x2BB): u32 character, mask. Unlike the local reset it reads indie
     * lists only for the bits 53, 55, 57, 60, 63, 64 and 75 (B33B40), and this server uses none of them.
     */
    public static byte[] cancelForeignBuff(long characterId, Set<TemporaryStat> stats) {
        if (stats.isEmpty()) {
            throw new IllegalArgumentException("Nothing to reset");
        }
        PacketWriter w = new PacketWriter().opcode(SendOpcode.CANCEL_FOREIGN_BUFF).u32(characterId);
        writeMask(w, TemporaryStat.mask(stats));
        return w.bytes();
    }

    /** COOLDOWN (MoopleDEV skillCooldown): u32 count, then u32 skill ID and u32 seconds; 0 seconds ends it. */
    public static byte[] skillCooldown(int skillId, int seconds) {
        return new PacketWriter().opcode(SendOpcode.COOLDOWN).u32(1).u32(skillId).u32(seconds).bytes();
    }

    private static void writeMask(PacketWriter w, int[] mask) {
        for (int dword : mask) {
            w.u32(dword & 0xffffffffL);
        }
    }
}
