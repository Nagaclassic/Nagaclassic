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
// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleCharacter;
import client.MapleClient;
import net.AbstractMaplePacketHandler;
import server.maps.MapleMap;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * Handles C2S REACTOR_HIT (0x032D): u32 oid, u32 action, u16 delay, u32 0.
 */
public final class ReactorHitHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            synchronized (c.getSessionLock()) {
                MapleCharacter chr = c.getPlayer();
                MapleMap map = chr == null ? null : chr.getMap();
                if (chr == null || slea.available() < 14) {
                    return false;
                }
                if (map == null) {
                    return true;
                }
                long oid = slea.readInt() & 0xffffffffL;
                int action = slea.readInt();
                int delay = slea.readShort() & 0xffff;
                map.hitReactor(chr, oid, action, delay);
                return true;
            }
        });
    }
}
