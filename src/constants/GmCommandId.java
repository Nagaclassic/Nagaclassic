// Credits: NagasakiGG
package constants;

/**
 * Classic x64 DWORD subcommands carried by RecvOpcode.ADMIN_COMMAND.getValue().
 */
public final class GmCommandId {

    public static final int CREATE_EQUIPMENT = 0x0000;
    public static final int GRANT_EXP = 0x0009;
    public static final int SEND_CHARACTER = 0x0014;
    public static final int SET_LEVEL = 0x0024;
    public static final int SET_JOB = 0x0025;
    public static final int TOGGLE_COOLDOWN = 0x0027;
    public static final int SET_STR = 0x002B;
    public static final int SET_DEX = 0x002C;
    public static final int SET_INT = 0x002D;
    public static final int SET_LUK = 0x002E;
    public static final int SET_APPEARANCE = 0x014F;
    public static final int CHASE_CHARACTER = 0x0188;
    public static final int SET_HP = 0x019A;
    public static final int SET_MP = 0x019B;

    private GmCommandId() {
    }
}
