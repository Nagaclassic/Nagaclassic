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
package net.server;

import client.MapleCharacter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Online characters by ID. Lock-free; registration is atomic so one character can only be online once.
 */
public class PlayerStorage {

    private final Map<Long, MapleCharacter> storage = new ConcurrentHashMap<>();

    public void addPlayer(MapleCharacter chr) {
        storage.put(chr.getId(), chr);
    }

    /**
     * NagaClassic: registers the character unless it is already online.
     *
     * @return the character already online, or null when chr was added
     */
    public MapleCharacter addPlayerIfAbsent(MapleCharacter chr) {
        return storage.putIfAbsent(chr.getId(), chr);
    }

    /** Removes exactly this character object (not a newer login of the same character). */
    public boolean removePlayer(MapleCharacter chr) {
        return storage.remove(chr.getId(), chr);
    }

    public MapleCharacter removePlayer(long chr) {
        return storage.remove(chr);
    }

    public MapleCharacter getCharacterByName(String name) {
        for (MapleCharacter chr : storage.values()) {
            if (chr.getName().equalsIgnoreCase(name)) {
                return chr;
            }
        }
        return null;
    }

    public MapleCharacter getCharacterById(long id) {
        return storage.get(id);
    }

    public Collection<MapleCharacter> getAllCharacters() {
        return new ArrayList<>(storage.values());
    }

    public int size() {
        return storage.size();
    }
}
