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
import server.MapleItemInformationProvider;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * Handles C2S 0x0199: mode 0 (keymap changes @ 0x141A0DF70), mode 1 (pet auto HP potion @ 0x141A02A60)
 * and mode 2 (pet auto MP potion @ 0x141A02AF0). Modes 3 and 4 have no client login restore path.
 */
public final class KeymapChangeHandler extends AbstractMaplePacketHandler {

    private static final int MODE_KEYMAP = 0, MODE_PET_AUTO_HP = 1, MODE_PET_AUTO_MP = 2;

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                if (slea.available() == 0) {
                    throw new IOException("Missing keymap operation");
                }
                int mode = slea.readByte() & 0xff;
                if (mode == MODE_PET_AUTO_HP || mode == MODE_PET_AUTO_MP) {
                    boolean mp = mode == MODE_PET_AUTO_MP;
                    requireAvailable(slea, 4);
                    int itemId = slea.readInt();
                    if (itemId < 0 || (itemId != 0 && !MapleItemInformationProvider.getInstance().isAutoPotion(itemId, mp))) {
                        throw new IOException("Invalid pet auto potion item ID");
                    }
                    c.getPlayer().changeAutoPotion(mp, itemId);
                    return true;
                }
                if (mode != MODE_KEYMAP) {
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
