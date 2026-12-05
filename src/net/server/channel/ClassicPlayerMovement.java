// Credits: NagasakiGG
package net.server.channel;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import net.RecvOpcode;
import tools.data.input.PacketReader;

/** Local movement decoding and the corresponding remote-player movement packet. */
public final class ClassicPlayerMovement {
    private ClassicPlayerMovement() {}

    public static final class Movement {
        public final int x, y, foothold, stance;
        public final boolean hasPosition, hasFoothold, hasStance;
        private final byte[] data;

        private Movement(int x, int y, int foothold, int stance,
                         boolean hasFoothold, boolean hasStance, byte[] data) {
            this.x = x;
            this.y = y;
            this.foothold = foothold;
            this.stance = stance;
            this.hasPosition = true;
            this.hasFoothold = hasFoothold;
            this.hasStance = hasStance;
            this.data = data;
        }

        /** Shared movement block that observers read after the character ID. */
        public byte[] broadcastData() {
            return data;
        }
    }

    /**
     * Positions are the last absolute sample, or the supplied starting position when a
     * path contains only relative samples. No physics interpolation is performed here.
     * The caller retains its existing foothold/stance when their presence flag is false.
     */
    public static Movement parse(byte[] packet) throws IOException {
        ByteBuffer input = PacketReader.body(packet);
        if ((input.getShort(0) & 0xffff) != RecvOpcode.MOVE_PLAYER.getValue()) {
            throw new IOException("Not a Classic player movement");
        }
        // A7BBA4..A7BC22: byte context, two dwords, byte flag, then 1DE3860.
        skip(input, 10);
        int movementStart = input.position();
        skip(input, 4);
        PacketReader.require(input, 10);
        int x = input.getShort();
        int y = input.getShort();
        skip(input, 4);
        int count = input.getShort();
        if (count < 0 || count > input.remaining() / 2) {
            throw new IOException("Invalid player movement record count");
        }
        int foothold = 0;
        int stance = 0;
        boolean hasFoothold = false;
        boolean hasStance = false;
        for (int i = 0; i < count; i++) {
            int command = octet(input);
            int size = ClassicMovement.recordSize(command, "player");
            PacketReader.require(input, size - 1);
            int start = input.position();
            if (ClassicMovement.isAbsolute(command)) {
                x = input.getShort(start);
                y = input.getShort(start + 2);
            }
            int fhOffset = ClassicMovement.footholdOffset(command);
            if (fhOffset >= 0) {
                foothold = input.getShort(start + fhOffset);
                hasFoothold = true;
            }
            if (command != 10 && command != 50 && command != 52) {
                stance = input.get(start + size - 5) & 0xff;
                hasStance = true;
            }
            skip(input, size - 1);
        }
        byte[] movement = Arrays.copyOfRange(packet, movementStart, input.position());
        // 1DE3CCE..1DE3D93 packs two diagnostic nibbles per byte. Observers omit them.
        int diagnostics = octet(input);
        skip(input, (diagnostics + 1) / 2);
        PacketReader.requireRemaining(input, 0);
        return new Movement(x, y, foothold, stance, hasFoothold, hasStance, movement);
    }

    private static int octet(ByteBuffer input) throws IOException {
        PacketReader.require(input, 1);
        return input.get() & 0xff;
    }

    private static void skip(ByteBuffer input, int length) throws IOException {
        PacketReader.require(input, length);
        input.position(input.position() + length);
    }
}
