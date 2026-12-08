// Credits: NagasakiGG
package constants;

/**
 * Classic x64 DWORD subcommands carried by RecvOpcode.ADMIN_COMMAND.getValue().
 */
public final class GmCommandId {

    /** /create - Tier 3 @ 0x1418DDF40. */
    public static final int CREATE_EQUIPMENT = 0x0000;
    /** /exp - Tier 3 @ 0x1418DDF40. */
    public static final int GRANT_EXP = 0x0009;
    /** /send - Dev command @ 0x1420431FD / 0x142060ED0. */
    public static final int SEND_CHARACTER = 0x0014;
    /** /levelset - Tier 3 @ 0x1418DDF40. */
    public static final int SET_LEVEL = 0x0024;
    /** /job - Tier 2 @ 0x1418D5BD0. */
    public static final int SET_JOB = 0x0025;
    /** /nocooltime - Tier 2 @ 0x1418D5BD0. */
    public static final int TOGGLE_COOLDOWN = 0x0027;
    /** /str - Tier 2 @ 0x1418D5BD0. */
    public static final int SET_STR = 0x002B;
    /** /dex - Tier 2 @ 0x1418D5BD0. */
    public static final int SET_DEX = 0x002C;
    /** /int - Tier 2 @ 0x1418D5BD0. */
    public static final int SET_INT = 0x002D;
    /** /luk - Tier 2 @ 0x1418D5BD0. */
    public static final int SET_LUK = 0x002E;
    /** /hair (0x142057720), /face (0x142057940), /skin (0x142057B60). */
    public static final int SET_APPEARANCE = 0x0151;
    /** /chase - Dev command @ 0x142042EB4 / 0x142060AC0. */
    public static final int CHASE_CHARACTER = 0x018A;
    /** /hpset - Tier 2 @ 0x1418D5BD0. */
    public static final int SET_HP = 0x019C;
    /** /mpset - Tier 2 @ 0x1418D5BD0. */
    public static final int SET_MP = 0x019D;

    private GmCommandId() {
    }
}
