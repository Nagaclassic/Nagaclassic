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
package tools.packets;

import net.SendOpcode;
import server.maps.MapleReactor;
import tools.data.output.PacketWriter;

/**
 * Reactor enter/state-change/leave packets verified against Localhost_v2.0.0.exe
 * (0x0485 REACTOR_ENTER_FIELD, 0x0479 REACTOR_CHANGE_STATE, 0x0486 REACTOR_LEAVE_FIELD).
 */
public final class ReactorPackets {

    private ReactorPackets() {
    }

    public static byte[] spawn(MapleReactor reactor) {
        return new PacketWriter()
                .opcode(SendOpcode.REACTOR_ENTER_FIELD)
                .u8(0)
                .u32(reactor.getObjectId())
                .u32(reactor.getId())
                .u8(reactor.getState())
                .u16(reactor.getPosition().x & 0xffff)
                .u16(reactor.getPosition().y & 0xffff)
                .u8(reactor.isFacesLeft() ? 1 : 0)
                .text(reactor.getName())
                .bytes();
    }

    public static byte[] hit(MapleReactor reactor, int frameDelay, int eventIdx) {
        return new PacketWriter()
                .opcode(SendOpcode.REACTOR_CHANGE_STATE)
                .u32(reactor.getObjectId())
                .u8(reactor.getState())
                .u16(reactor.getPosition().x & 0xffff)
                .u16(reactor.getPosition().y & 0xffff)
                .u16(frameDelay)
                .u8(eventIdx)
                .u32(0)
                .u32(0)
                .bytes();
    }

    public static byte[] destroy(MapleReactor reactor) {
        return new PacketWriter()
                .opcode(SendOpcode.REACTOR_LEAVE_FIELD)
                .u32(reactor.getObjectId())
                .bytes();
    }
}
