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
import java.util.logging.Level;
import java.util.logging.Logger;
import scripting.AbstractScriptManager;
import server.maps.MapleMap;
import server.maps.MapleReactor;

/**
 * Runs {@code scripts/reactor/<id>.js} when a reactor activates (MoopleDEV ReactorScriptManager).
 */
public final class ReactorScriptManager {

    private static final Logger LOG = Logger.getLogger(ReactorScriptManager.class.getName());

    private ReactorScriptManager() {
    }

    public static void act(MapleClient client, MapleMap map, MapleReactor reactor) {
        if (client == null || map == null || reactor == null) {
            return;
        }
        String key = Integer.toString(reactor.getId());
        if (!AbstractScriptManager.exists(AbstractScriptManager.Kind.REACTOR, key)) {
            return;
        }
        try {
            ReactorActionManager rm = new ReactorActionManager(client, map, reactor);
            AbstractScriptManager script = AbstractScriptManager.open(AbstractScriptManager.Kind.REACTOR, key, "rm", rm.api());
            if (script != null && script.has("act")) {
                script.call("act");
            }
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Reactor script failed: " + reactor.getId(), failure);
        }
    }
}
