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

/**
 * Live reactor instance on a MapleMap.
 */
public final class MapleReactor {

    private final long objectId;
    private final int id;
    private final String name;
    private final Point position;
    private final boolean facesLeft;
    private final int delaySeconds;
    private final MapleReactorStats stats;
    private byte state;
    private boolean alive = true;

    public MapleReactor(long objectId, ClassicMaps.Reactor spawn, MapleReactorStats stats) {
        this.objectId = objectId;
        this.id = spawn.id;
        this.name = spawn.name;
        this.position = new Point(spawn.x, spawn.y);
        this.facesLeft = spawn.facesLeft;
        this.delaySeconds = spawn.reactorTime;
        this.stats = stats;
    }

    public long getObjectId() {
        return objectId;
    }

    public int getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public Point getPosition() {
        return new Point(position);
    }

    public boolean isFacesLeft() {
        return facesLeft;
    }

    public int getDelaySeconds() {
        return delaySeconds;
    }

    public MapleReactorStats getStats() {
        return stats;
    }

    public byte getState() {
        return state;
    }

    public void setState(byte state) {
        this.state = state;
    }

    public boolean isAlive() {
        return alive;
    }

    public void setAlive(boolean alive) {
        this.alive = alive;
    }
}
