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
package scripting.reactor;

import client.MapleClient;
import java.awt.Point;
import scripting.AbstractScriptManager;
import scripting.PlayerScriptApi;
import server.maps.MapleMap;
import server.maps.MapleReactor;

/**
 * Script binding ({@code rm}) exposed to {@code scripts/reactor/<id>.js}.
 */
public final class ReactorActionManager {

    private final MapleClient client;
    private final MapleMap map;
    private final MapleReactor reactor;

    ReactorActionManager(MapleClient client, MapleMap map, MapleReactor reactor) {
        this.client = client;
        this.map = map;
        this.reactor = reactor;
    }

    AbstractScriptManager.Api api() {
        AbstractScriptManager.Api api = PlayerScriptApi.create(client, () -> { });
        api.method("getReactorId", args -> reactor.getId());
        api.method("getReactorName", args -> reactor.getName());
        api.method("getState", args -> (int) reactor.getState());
        api.method("getX", args -> reactor.getPosition().x);
        api.method("getY", args -> reactor.getPosition().y);
        api.method("dropItems", args -> dropItems(args));
        api.method("spawnMonster", args -> {
            int mobId = (int) AbstractScriptManager.number(args, 0, 1, Integer.MAX_VALUE);
            int qty = args.length > 1 ? (int) AbstractScriptManager.number(args, 1, 1, 20) : 1;
            int x = args.length > 2 ? (int) AbstractScriptManager.number(args, 2, -10000, 10000) : reactor.getPosition().x;
            int y = args.length > 3 ? (int) AbstractScriptManager.number(args, 3, -10000, 10000) : reactor.getPosition().y;
            for (int i = 0; i < qty; i++) {
                map.spawnTempMonster(mobId, x, y);
            }
            return null;
        });
        api.method("getReactorState", args -> {
            int targetId = (int) AbstractScriptManager.number(args, 0, 1, Integer.MAX_VALUE);
            return map.getReactorState(targetId);
        });
        api.method("setReactorState", args -> {
            int targetId = (int) AbstractScriptManager.number(args, 0, 1, Integer.MAX_VALUE);
            byte state = (byte) AbstractScriptManager.number(args, 1, 0, 127);
            return map.setReactorState(targetId, state);
        });
        api.method("mapMessage", args -> {
            int type = args.length > 1 ? (int) AbstractScriptManager.number(args, 0, 1, 40) : tools.packets.StatPackets.CHAT_SYSTEM;
            String msg = AbstractScriptManager.text(args, args.length > 1 ? 1 : 0);
            map.broadcastMessage(type, msg);
            return null;
        });
        return api;
    }

    private Object dropItems(Object[] args) {
        int itemId = (int) AbstractScriptManager.number(args, 0, 1, Integer.MAX_VALUE);
        int quantity = args.length > 1 ? (int) AbstractScriptManager.number(args, 1, 1, Short.MAX_VALUE) : 1;
        Point pos = reactor.getPosition();
        int x = args.length > 2 ? (int) AbstractScriptManager.number(args, 2, -10000, 10000) : pos.x;
        int y = args.length > 3 ? (int) AbstractScriptManager.number(args, 3, -10000, 10000) : pos.y;
        map.spawnReactorDrop(client.getPlayer().getId(), itemId, quantity, new Point(x, y));
        return null;
    }
}
