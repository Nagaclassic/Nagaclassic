/*
This file is part of the OdinMS Maple Story Server
Copyright (C) 2008 Patrick Huy <patrick.huy@frz.cc>
Matthias Butz <matze@odinms.de>
Jan Christian Meyer <vimes@odinms.de>

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as
published by the Free Software Foundation version 3 as published by
the Free Software Foundation. You may not use, modify or distribute
this program under any other version of the GNU Affero General Public
License.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU Affero General Public License for more details.

You should have received a copy of the GNU Affero General Public License
along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
package net;

import client.MapleClient;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import tools.data.input.ByteArrayByteStream;
import tools.data.input.GenericSeekableLittleEndianAccessor;
import tools.data.input.SeekableLittleEndianAccessor;

public abstract class AbstractMaplePacketHandler implements MaplePacketHandler {

    @Override
    public boolean validateState(MapleClient c) {
        return c.isLoggedIn();
    }

    /**
     * NagaClassic: a handler body that may throw checked exceptions and may report that it
     * intentionally did not handle the request (MapleServerHandler logs that like an unknown opcode).
     */
    @FunctionalInterface
    protected interface Body {

        boolean run() throws Exception;
    }

    /**
     * Runs a body inside the Moople handlePacket signature. Checked exceptions travel unchanged
     * to MapleServerHandler, which rethrows them, so the server loops keep their rejection rules.
     */
    protected static void run(MapleClient c, Body body) {
        boolean handled;
        try {
            handled = body.run();
        } catch (RuntimeException unchecked) {
            throw unchecked;
        } catch (Exception checked) {
            throw new MaplePacketException(checked);
        }
        if (!handled) {
            c.setPacketHandled(false);
        }
    }

    /** The Classic client's requests have a fixed size: exactly size bytes must be left. */
    protected static void requireAvailable(SeekableLittleEndianAccessor slea, int size) throws IOException {
        if (slea.available() != size) {
            throw new IOException("Unexpected packet size");
        }
    }

    /** A native boolean: one byte, 0 or 1. */
    protected static boolean readBoolean(SeekableLittleEndianAccessor slea) throws IOException {
        int value = slea.readByte() & 0xff;
        if (value > 1) {
            throw new IOException("Invalid native boolean");
        }
        return value != 0;
    }

    /** readMapleAsciiString with the field's limit in bytes. */
    protected static String readString(SeekableLittleEndianAccessor slea, int limit) throws IOException {
        return new String(readStringBytes(slea, limit), StandardCharsets.UTF_8);
    }

    /** The undecoded bytes of a string field (u16 length, bytes) of at most limit bytes. */
    protected static byte[] readStringBytes(SeekableLittleEndianAccessor slea, int limit) throws IOException {
        int length = slea.readShort() & 0xffff;
        if (length > limit) {
            throw new IOException("String exceeds packet field limit");
        }
        return slea.read(length);
    }

    /** The whole decrypted frame, opcode included, as received (not a copy). */
    protected static byte[] packet(SeekableLittleEndianAccessor slea) {
        if (slea instanceof GenericSeekableLittleEndianAccessor
                && ((GenericSeekableLittleEndianAccessor) slea).getByteStream() instanceof ByteArrayByteStream) {
            return ((ByteArrayByteStream) ((GenericSeekableLittleEndianAccessor) slea).getByteStream()).getArray();
        }
        long position = slea.getPosition();
        slea.seek(0);
        byte[] copy = slea.read((int) slea.available());
        slea.seek(position);
        return copy;
    }
}
