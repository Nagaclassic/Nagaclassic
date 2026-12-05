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
package tools.data.input;

import java.io.IOException;
import net.MaplePacketException;
import tools.PacketIO;

/**
 * Seekable stream over a byte array. The array is wrapped, not copied.
 */
public class ByteArrayByteStream implements SeekableInputStreamBytestream {

    private int pos = 0;
    private long bytesRead = 0;
    private final byte[] arr;

    public ByteArrayByteStream(byte[] arr) {
        this.arr = arr;
    }

    @Override
    public long getPosition() {
        return pos;
    }

    @Override
    public void seek(long offset) throws IOException {
        pos = (int) offset;
    }

    @Override
    public long getBytesRead() {
        return bytesRead;
    }

    /** NagaClassic: a read past the end is a malformed request, like PacketReader's IOException. */
    @Override
    public int readByte() {
        if (pos >= arr.length) {
            throw new MaplePacketException(new IOException("Truncated packet field"));
        }
        bytesRead++;
        return ((int) arr[pos++]) & 0xFF;
    }

    /** NagaClassic: the wrapped frame, so handlers can reuse validated ByteBuffer readers and wipe it. */
    public byte[] getArray() {
        return arr;
    }

    @Override
    public String toString() {
        String now = "";
        if (arr.length - pos > 0) {
            byte[] rest = new byte[arr.length - pos];
            System.arraycopy(arr, pos, rest, 0, arr.length - pos);
            now = PacketIO.hex(rest);
        }
        return "All: " + PacketIO.hex(arr) + "\nNow: " + now;
    }

    @Override
    public long available() {
        return arr.length - pos;
    }
}
