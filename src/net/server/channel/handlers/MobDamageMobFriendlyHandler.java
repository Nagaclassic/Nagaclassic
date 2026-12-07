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

import client.MapleClient;
import java.io.IOException;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import server.maps.MapleMap;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * Handles C2S MOB_DAMAGE_MOB_FRIENDLY (0x0301, client sender 0x1C5A480):
 * u32 attackerOid, u32 characterId, u32 targetOid.
 */
public final class MobDamageMobFriendlyHandler extends AbstractMaplePacketHandler {

    static final class Request {

        final long attackerOid, characterId, targetOid;

        Request(long attackerOid, long characterId, long targetOid) {
            this.attackerOid = attackerOid;
            this.characterId = characterId;
            this.targetOid = targetOid;
        }
    }

    static Request parse(SeekableLittleEndianAccessor slea) throws IOException {
        requireAvailable(slea, 12);
        long attackerOid = Integer.toUnsignedLong(slea.readInt());
        long characterId = Integer.toUnsignedLong(slea.readInt());
        long targetOid = Integer.toUnsignedLong(slea.readInt());
        return new Request(attackerOid, characterId, targetOid);
    }

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                Request req = parse(slea);
                MapleMap map = s.fieldLife().map();
                if (map == null || s.currentCharacter() == null) {
                    return true;
                }
                if (req.characterId == s.currentCharacter().id) {
                    map.damageFriendlyMob(s.currentCharacter().id, req.attackerOid, req.targetOid);
                }
                return true;
            }
        });
    }
}
