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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * State machine definition of a Reactor.wz template.
 */
public final class MapleReactorStats {

    public static final int TYPE_HIT = 0;
    public static final int TYPE_DROP = 100;

    public static final class StateEvent {

        public final int type;
        public final byte nextState;
        public final Point lt;
        public final Point rb;
        public final int itemId;
        public final int itemQuantity;
        public final int timeOut;

        public StateEvent(int type, byte nextState, Point lt, Point rb, int itemId, int itemQuantity, int timeOut) {
            this.type = type;
            this.nextState = nextState;
            this.lt = lt;
            this.rb = rb;
            this.itemId = itemId;
            this.itemQuantity = itemQuantity;
            this.timeOut = timeOut;
        }

        public boolean matchesDrop(Point reactorPos, int dropItemId, int dropQty, Point dropPos) {
            if (type != TYPE_DROP || dropItemId != itemId || dropQty < itemQuantity || lt == null || rb == null) {
                return false;
            }
            int minX = reactorPos.x + lt.x;
            int minY = reactorPos.y + lt.y;
            int maxX = reactorPos.x + rb.x;
            int maxY = reactorPos.y + rb.y;
            return dropPos.x >= minX && dropPos.x <= maxX && dropPos.y >= minY && dropPos.y <= maxY;
        }
    }

    private final int id;
    private final String action;
    private final Map<Byte, List<StateEvent>> states;

    public MapleReactorStats(int id, String action, Map<Byte, List<StateEvent>> states) {
        this.id = id;
        this.action = action == null ? "" : action;
        Map<Byte, List<StateEvent>> copy = new LinkedHashMap<>();
        for (Map.Entry<Byte, List<StateEvent>> entry : states.entrySet()) {
            copy.put(entry.getKey(), Collections.unmodifiableList(entry.getValue()));
        }
        this.states = Collections.unmodifiableMap(copy);
    }

    public int getId() {
        return id;
    }

    public String getAction() {
        return action;
    }

    public List<StateEvent> eventsFor(byte state) {
        return states.getOrDefault(state, Collections.emptyList());
    }

    public boolean hasEvents(byte state) {
        return !eventsFor(state).isEmpty();
    }
}
