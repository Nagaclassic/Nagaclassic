// Credits: NagasakiGG
package client;

import java.util.Set;

/**
 * Temporary stats (MoopleDEV MapleBuffStat) of the Classic clients 06.11 and 18.11, with the bits the
 * client itself assigns to its CTS names. Only the stats the server applies are listed.
 * - Standard stats: the name switch AE88C0 gives the getter field, and the setter of the local decoder
 *   AA66D0 for that field gives the bit (analysis/temp-stat/name-getter-offset-bit.txt).
 * - Indie stats: the explicit indices of the name map 31E6C0 (analysis/temp-stat/indie-name-index.txt).
 */
public enum TemporaryStat {
    INDIE_PAD(1, true), INDIE_MAD(2, true), INDIE_PDD(3, true), INDIE_MDD(4, true), INDIE_ACC(5, true),
    INDIE_EVA(6, true), INDIE_PDD_R(12, true), INDIE_MHP_R(19, true), INDIE_MMP_R(21, true),
    INDIE_JUMP(22, true), INDIE_SPEED(23, true),
    PAD(84), MAD(85), PDD(86), MDD(87), ACC(88), EVA(89), SPEED(92), JUMP(93), BOOSTER(96),
    MAGIC_GUARD(97), DARK_SIGHT(99), INVINCIBLE(103), SOUL_ARROW(104), SHADOW_PARTNER(113), BLESS(115), REGEN(131);

    /** Bit in the 124-byte mask: dword bit >> 5, machine bit 31 - (bit & 31) (test 31E590). */
    public final int bit;
    /** Indie stats travel as per-reason entry lists after the standard values (906CA0 -> 3C27F0). */
    public final boolean indie;

    TemporaryStat(int bit) {
        this(bit, false);
    }

    TemporaryStat(int bit, boolean indie) {
        this.bit = bit;
        this.indie = indie;
    }

    /** Mask bytes: 31 little-endian dwords. */
    public static final int MASK_DWORDS = 31;

    /**
     * Standard stats in the order of the local decoder AA66D0 (rows without a special shape in
     * analysis/temp-stat/local-decoder-order.txt; the 06.11 decoder A98890 uses the same order).
     */
    public static final int[] STANDARD_ORDER = {
            201, 202, 203, 204, 83, 84, 85, 86, 87, 88, 89, 90, 91, 92, 93, 94, 95, 97, 98, 99, 96, 100, 101, 103,
            102, 104, 105, 106, 107, 108, 109, 110, 111, 112, 113, 114, 115, 177, 178, 179, 180, 181, 301, 182, 116,
            209, 117, 118, 119, 122, 123, 124, 125, 126, 127, 207, 128, 129, 195, 200, 198, 197, 130, 147, 131, 132,
            133, 134, 135, 136, 253, 254, 255, 256, 257, 137, 138, 139, 140, 141, 142, 143, 144, 148, 149, 145, 146,
            150, 151, 152, 153, 154, 155, 156, 157, 158, 264, 159, 160, 161, 162, 163, 165, 166, 167, 302, 319, 320,
            168, 208, 194, 170, 172, 173, 174, 175, 176, 171, 185, 187, 188, 189, 190, 191, 205, 192, 193, 199, 206,
            210, 211, 212, 213, 215, 216, 221, 217, 218, 222, 220, 223, 224, 225, 226, 228, 229, 230, 231, 232, 233,
            234, 252, 235, 236, 260, 266, 237, 238, 239, 240, 241, 242, 243, 244, 245, 247, 246, 261, 248, 249, 262,
            250, 251, 263, 265, 214, 267, 268, 269, 164, 271, 272, 273, 274, 275, 276, 277, 278, 279, 280, 281, 282,
            283, 284, 285, 286, 287, 308, 309, 310, 288, 289, 290, 291, 292, 293, 294, 295, 296, 297, 219, 298, 299,
            300, 303, 304, 305, 306, 307, 311, 318, 312, 313, 314, 315, 316, 317, 321, 322, 323, 324, 325, 326, 327,
            328, 329, 330, 331, 332, 333, 334, 335, 336, 337, 338, 339, 340, 341, 342, 343, 345, 346, 347, 348, 349,
            350, 351, 352, 360, 361, 362, 363, 364, 365, 366, 367, 368, 369, 370, 371, 353, 354, 372, 373, 375, 376,
            377, 378, 379, 355, 380, 381, 382, 383, 384, 385, 386, 387, 388, 389, 356, 390, 183, 391, 392, 393, 394,
            395, 396, 184, 397, 398, 399, 400, 401, 402, 403, 406, 407, 258, 357, 358, 259, 359, 408, 409, 410, 411,
            412, 413, 416, 417, 418, 419, 420, 421, 422, 423, 424, 425, 426, 427, 428, 429, 430, 431, 432, 433, 434,
            435, 436, 437, 438, 439, 440, 441, 442, 443, 444, 445, 446, 447, 448, 449, 450, 451, 452, 453, 454, 455,
            456, 457, 458, 459, 460, 461, 462, 463, 464, 465, 466, 467, 468, 469, 470, 471, 474, 472, 473, 475, 476,
            477, 478, 479, 480, 481, 482, 483, 484, 485, 486, 487, 488, 489, 490, 491
    };

    /** A packet whose mask meets this set has u32 standard values instead of u16 (predicate AA0B70, global 3B09840). */
    public static final int[] WIDE_VALUE_BITS = { 101, 494, 498 };

    /**
     * Movement-affecting stats (904600, global 3B08420). A set or reset whose mask meets this set carries one
     * more u8 in its tail.
     */
    public static final int[] MOVEMENT_BITS = { 22, 23, 52, 53, 63, 92, 93, 116, 127, 129, 130, 132, 136, 147, 167, 168,
            176, 206, 208, 236, 244, 253, 254, 260, 266, 273, 274, 302, 319, 320, 341, 419, 445, 492, 493, 494, 498 };

    public static int[] mask(Set<TemporaryStat> stats) {
        int[] mask = new int[MASK_DWORDS];
        for (TemporaryStat stat : stats) {
            mask[stat.bit >> 5] |= 1 << (31 - (stat.bit & 31));
        }
        return mask;
    }

    public static boolean meets(int[] mask, int[] bits) {
        for (int bit : bits) {
            if ((mask[bit >> 5] & (1 << (31 - (bit & 31)))) != 0) return true;
        }
        return false;
    }
}
