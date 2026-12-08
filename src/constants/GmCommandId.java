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
    /** /setjob /job - Tier 2 @ 0x1418D5BD0. */
    public static final int SET_JOB = 0x0025;
    /** /nocooltime - Tier 2 @ 0x1418D5BD0. */
    public static final int TOGGLE_COOLDOWN = 0x0027;
    /** /apget - Tier 2 @ 0x1418D5BD0 L3878. */
    public static final int GRANT_AP = 0x0028;
    /** /masterallskill - Tier 2 @ 0x1418D5BD0 L3898. */
    public static final int MASTER_ALL_SKILLS = 0x0029;
    /** /str - Tier 2 @ 0x1418D5BD0. */
    public static final int SET_STR = 0x002B;
    /** /dex - Tier 2 @ 0x1418D5BD0. */
    public static final int SET_DEX = 0x002C;
    /** /int - Tier 2 @ 0x1418D5BD0. */
    public static final int SET_INT = 0x002D;
    /** /luk - Tier 2 @ 0x1418D5BD0. */
    public static final int SET_LUK = 0x002E;
    /** /skill - Tier 2 @ 0x1418D5BD0 L4305. */
    public static final int SET_SKILL = 0x002F;
    /** /restore - Tier 3 @ 0x1418DEA60 L3951. */
    public static final int RESTORE = 0x003B;
    /** /killMobAll - Dev command @ 0x14203662E / 0x142054570. */
    public static final int KILL_ALL_MOBS = 0x0147;
    /** /setmaxhp - Dev command @ 0x1420367C3 / 0x142054680. */
    public static final int SET_MAX_HP = 0x0148;
    /** /setmaxmp - Dev command @ 0x14203695B / 0x142054800. */
    public static final int SET_MAX_MP = 0x0149;
    /** /hair (0x142057720), /face (0x142057940), /skin (0x142057B60). */
    public static final int SET_APPEARANCE = 0x0151;
    /** /forceddc - Dev command @ 0x14203B624 / 0x142058D40. */
    public static final int FORCE_DISCONNECT = 0x0163;
    /** /chase - Dev command @ 0x142042EB4 / 0x142060AC0. */
    public static final int CHASE_CHARACTER = 0x018A;
    /** /hpset - Tier 2 @ 0x1418D5BD0. */
    public static final int SET_HP = 0x019C;
    /** /mpset - Tier 2 @ 0x1418D5BD0. */
    public static final int SET_MP = 0x019D;
    /** /block - Dev command @ 0x14204305E / 0x142060C90. */
    public static final int BLOCK_CHARACTER = 0x01B8;

    private GmCommandId() {
    }
}
