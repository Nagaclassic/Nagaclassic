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
package server.maps;

import java.awt.Point;

/**
 * A portal of a map. NagaClassic: an immutable view of the portal data read from Map.wz; MoopleDEV
 * uses an interface with a mutable portal state, which Classic does not need yet.
 */
public final class MaplePortal {

    private final ClassicMaps.Portal data;

    public MaplePortal(ClassicMaps.Portal data) {
        this.data = data;
    }

    /** The portal's index in the map (the spawn point number). */
    public int getId() {
        return data.index;
    }

    public int getType() {
        return data.type;
    }

    public Point getPosition() {
        return new Point(data.x, data.y);
    }

    public String getName() {
        return data.name;
    }

    /** Name of the destination portal in the target map. */
    public String getTarget() {
        return data.targetName;
    }

    public long getTargetMapId() {
        return data.targetMap;
    }

    public String getScriptName() {
        return data.script;
    }

    /** The underlying Map.wz record. */
    public ClassicMaps.Portal getData() {
        return data;
    }
}
