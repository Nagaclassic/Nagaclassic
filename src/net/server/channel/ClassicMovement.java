// Credits: NagasakiGG
package net.server.channel;

import java.io.IOException;

/**
 * Shared Classic movement command predicates and record lengths (native decoder 5095A0).
 */
public final class ClassicMovement {

    private ClassicMovement() {
    }

    public static boolean isLongGround(int command) {
        return command == 0 || command == 8 || command == 13 || command == 15
                || command == 17 || (command >= 44 && command <= 49)
                || command == 55 || command == 64;
    }

    public static boolean isAbsolute(int command) {
        return isLongGround(command) || (command >= 3 && command <= 7)
                || command == 9 || command == 11 || command == 18 || command == 20
                || command == 32 || command == 34 || command == 43
                || command == 59 || command == 60;
    }

    /** Byte offset inside the movement record (after the command byte) for its foothold, or -1 if absent. */
    public static int footholdOffset(int command) {
        if (isLongGround(command) || command == 34 || command == 43) {
            return 8;
        }
        if ((command >= 3 && command <= 7) || command == 9 || command == 11 || command == 20) {
            return 4;
        }
        return -1;
    }

    /** Sizes include the command byte, established by native decoder 5095A0. */
    public static int recordSize(int command, String kind) throws IOException {
        if (isLongGround(command)) {
            return command == 13 || command == 15 ? 23 : 21;
        }
        switch (command) {
            case 1: case 2: case 16: case 19: case 27:
            case 37: case 38: case 39: case 40: case 41: case 42: case 57:
                return 9;
            case 3: case 4: case 5: case 6: case 7: case 9: case 11:
            case 32: case 34: case 43: case 50: case 52:
                return 15;
            case 10:
                return 2;
            case 12: case 14: case 20:
                return 11;
            case 18: case 21: case 59: case 60:
                return 13;
            default:
                if (command >= 0 && command <= 64) {
                    return 5;
                }
                throw new IOException("Unsupported " + kind + " movement command " + command);
        }
    }
}
