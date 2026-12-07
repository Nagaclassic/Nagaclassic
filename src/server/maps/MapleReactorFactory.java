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
package server.maps;

import java.awt.Point;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import provider.MapleData;
import provider.MapleDataProviderFactory;
import provider.MapleDataTool;

/**
 * Loads Reactor.wz templates (including info/link inheritance for state machines).
 */
public final class MapleReactorFactory {

    private static final Map<Integer, MapleReactorStats> CACHE = new ConcurrentHashMap<>();

    private MapleReactorFactory() {
    }

    public static MapleReactorStats getStats(int reactorId) throws IOException {
        MapleReactorStats cached = CACHE.get(reactorId);
        if (cached != null) {
            return cached;
        }
        MapleData ownRoot = loadImage(reactorId);
        String action = MapleDataTool.getValueText(ownRoot, "action", "");
        MapleData stateSource = ownRoot;
        MapleData info = MapleDataTool.child(ownRoot, "info");
        int link = info == null ? 0 : MapleDataTool.getValueInt(info, "link", 0);
        if (link > 0 && link != reactorId) {
            stateSource = loadImage(link);
            if (action.isEmpty()) {
                action = MapleDataTool.getValueText(stateSource, "action", "");
            }
        }
        Map<Byte, List<MapleReactorStats.StateEvent>> states = new LinkedHashMap<>();
        for (MapleData child : stateSource.getChildren()) {
            byte stateId;
            try {
                stateId = Byte.parseByte(child.getName());
            } catch (NumberFormatException ignored) {
                continue;
            }
            MapleData evNode = MapleDataTool.child(child, "event");
            if (evNode == null) {
                continue;
            }
            List<MapleReactorStats.StateEvent> list = new ArrayList<>();
            for (MapleData ev : evNode.getChildren()) {
                int type = MapleDataTool.getValueInt(ev, "type", -1);
                if (type < 0) {
                    continue;
                }
                byte nextState = (byte) MapleDataTool.getValueInt(ev, "state", stateId + 1);
                Point lt = MapleDataTool.getPoint("lt", ev, null);
                Point rb = MapleDataTool.getPoint("rb", ev, null);
                int itemId = MapleDataTool.getValueInt(ev, "0", 0);
                int itemQty = MapleDataTool.getValueInt(ev, "1", 0);
                int timeOut = MapleDataTool.getValueInt(ev, "timeOut", -1);
                list.add(new MapleReactorStats.StateEvent(type, nextState, lt, rb, itemId, itemQty, timeOut));
            }
            if (!list.isEmpty()) {
                states.put(stateId, list);
            }
        }
        MapleReactorStats stats = new MapleReactorStats(reactorId, action, states);
        MapleReactorStats raced = CACHE.putIfAbsent(reactorId, stats);
        return raced != null ? raced : stats;
    }

    private static MapleData loadImage(int reactorId) throws IOException {
        return MapleDataProviderFactory.getImage("Reactor.wz", String.format(Locale.ROOT, "%07d.img", reactorId));
    }
}
