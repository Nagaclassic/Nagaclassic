// Credits: NagasakiGG
package client.status;

/**
 * Monster statuses (MoopleDEV MonsterStatus) the server applies, with the bits of the client's MobStat mask. The
 * decoder 4CEE40 stores each bit in one field and 4BDC00 prints the same fields with their names; the movement set
 * 4D4310 (8, 18, 20, 21, 46, 47, 100) confirms the numbering (analysis/mob-stat).
 */
public enum MonsterStatus {
    /** Added to the monster's speed (4D3E50): a slow is negative. */
    SPEED(18, true),
    STUN(20, false),
    /** The monster leaves the character alone whose ID the extra value names (1CBAAC0). */
    DISORDER(83, true);

    /** Bit b is dword b >> 5, machine bit 31 - (b & 31). */
    public final int bit;
    /** Whether the bit adds one u32 after all entries. */
    public final boolean extra;

    MonsterStatus(int bit, boolean extra) {
        this.bit = bit;
        this.extra = extra;
    }

    /** Statuses that change the movement: their packets end with one more u8. */
    public boolean isMovement() {
        return this == SPEED || this == STUN;
    }
}
