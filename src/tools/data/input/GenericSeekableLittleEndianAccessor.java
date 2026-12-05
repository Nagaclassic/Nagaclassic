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

/**
 * Provides an abstract accessor to a generic Little Endian byte stream. This accessor is seekable.
 *
 * @author Frz
 */
public class GenericSeekableLittleEndianAccessor extends GenericLittleEndianAccessor implements SeekableLittleEndianAccessor {

    private final SeekableInputStreamBytestream bs;

    public GenericSeekableLittleEndianAccessor(SeekableInputStreamBytestream bs) {
        super(bs);
        this.bs = bs;
    }

    @Override
    public void seek(long offset) {
        try {
            bs.seek(offset);
        } catch (IOException e) {
            System.out.println("Seek failed " + e);
        }
    }

    @Override
    public long getPosition() {
        try {
            return bs.getPosition();
        } catch (IOException e) {
            System.out.println("getPosition failed" + e);
            return -1;
        }
    }

    @Override
    public void skip(int num) {
        if (num < 0 || num > available()) {
            throw new MaplePacketException(new IOException("Truncated packet field"));
        }
        seek(getPosition() + num);
    }

    /** NagaClassic: the underlying stream, see ByteArrayByteStream.getArray(). */
    public SeekableInputStreamBytestream getByteStream() {
        return bs;
    }
}
