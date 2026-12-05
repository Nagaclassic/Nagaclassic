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
package net.server.channel.handlers;

import client.MapleCharacter;
import client.MapleClient;
import client.MapleKeyBinding;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * NagaClassic: writer 18.11 1A0DF70 (06.11 1A9DF00) sends mode 0 with one preset's changed keys:
 * u8 preset, u32, u32, u8 count, then per key u8 key index, u8 type, u32 action (analysis/keymap/README.md).
 * Modes 1 and 2 (pet potions), 3 (preset selection) and 4 are not handled yet.
 */
public final class KeymapChangeHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                int mode = slea.readByte() & 0xff;
                if (mode != 0) {
                    return false;
                }
                int preset = slea.readByte() & 0xff;
                slea.readInt();
                slea.readInt();
                int count = slea.readByte() & 0xff;
                if (preset >= MapleKeyBinding.PRESET_COUNT || count > MapleKeyBinding.KEY_COUNT) {
                    throw new IOException("Invalid keymap preset or count");
                }
                requireAvailable(slea, count * 6);
                MapleCharacter chr = c.getPlayer();
                Map<Integer, MapleKeyBinding> changes = new LinkedHashMap<>();
                for (int i = 0; i < count; i++) {
                    int key = slea.readByte() & 0xff;
                    int type = slea.readByte() & 0xff;
                    int action = slea.readInt();
                    if (key >= MapleKeyBinding.KEY_COUNT) {
                        throw new IOException("Invalid key index");
                    }
                    if (type == MapleKeyBinding.TYPE_SKILL && !chr.isGM() && chr.getSkillLevel(action) < 1) {
                        continue;
                    }
                    changes.put(key, new MapleKeyBinding(type, action));
                }
                if (!changes.isEmpty()) {
                    chr.changeKeybindings(preset, changes);
                }
            }
            return true;
        });
    }
}
