package net.codec;

import tools.PacketIO;

/**
 * Classic native IV update, RVA CED1E0, table RVA3BB8F90. Independently checked against 516 native
 * known-answer vectors.
 */
final class ClassicIv {

    private static final byte[] TABLE = PacketIO.unhex("ec3f77a445d071bfb79820fc4be9b3e15c22f70c441b81bd638dd4c3f21019e0fba16e66eaaed6ce06184eeb7895dbbab6427a2a830b54676de865e72f07f3aa277b85b026fd8ba9fabea8d7cbcc92daf993602dddd2a29b395f82214c69f83187ee8ead8c6abcb56b5913f10400f65a3579488f15cd9757123e37ff9d4f51f5a370bb1475c2b872c0ed7d68c92e0d624617114d6cc47e53c125c79a1c88582c89dc026440015d38a5e2af55d5ef1a7ca75ba66f869f73e60ade2b994a479cdf09769e300ee4b294a03b341d280f36e323b403d890c83cfe5e3224501f3a438a964174ac5233f0d92980b116d3ab91b9847f611ecfc5d1563dcaf405c6e50849");

    private ClassicIv() {
    }

    static byte[] next(byte[] old) {
        if (old == null || old.length != 4) {
            throw new IllegalArgumentException("Four-byte IV required");
        }
        int[] s = { 0xf2, 0x53, 0x50, 0xc6 };
        for (byte b : old) {
            int v = b & 255;
            s[0] = (s[0] + (TABLE[s[1]] & 255) - v) & 255;
            s[1] = (s[1] - (s[2] ^ (TABLE[v] & 255))) & 255;
            int last = s[3];
            s[3] = (last - s[0] + (TABLE[v] & 255)) & 255;
            s[2] = (((TABLE[last] & 255) + v) ^ s[2]) & 255;
            int word = Integer.rotateLeft(s[0] | (s[1] << 8) | (s[2] << 16) | (s[3] << 24), 3);
            for (int i = 0; i < 4; i++) {
                s[i] = (word >>> (8 * i)) & 255;
            }
        }
        return new byte[] { (byte) s[0], (byte) s[1], (byte) s[2], (byte) s[3] };
    }
}
