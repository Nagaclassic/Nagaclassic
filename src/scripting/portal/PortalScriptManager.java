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
package scripting.portal;

import java.util.logging.Level;
import java.util.logging.Logger;
import net.server.channel.ClassicGameSession;
import scripting.AbstractScriptManager;
import scripting.PlayerScriptApi;
import server.maps.ClassicMaps;

/**
 * Executes WZ-named portal scripts after the session validates the current map and portal.
 */
public final class PortalScriptManager {

    private static final Logger LOG = Logger.getLogger(PortalScriptManager.class.getName());

    private PortalScriptManager() {
    }

    /**
     * A configured script owns the portal, including rejection or failure.
     */
    private static final java.util.Map<String, Long> SAVED = new java.util.concurrent.ConcurrentHashMap<>();

    private static String key(ClassicGameSession session, Object[] args) throws Exception {
        return session.getPlayer().getId() + ":" + AbstractScriptManager.text(args, 0);
    }

    public static boolean handle(ClassicGameSession session, ClassicMaps.Portal portal) {
        if (portal.script.isEmpty()) {
            return false;
        }
        try {
            AbstractScriptManager.Api api = PlayerScriptApi.create(session, () -> {
                                                    }).method("getPortalId", args -> portal.index)
                                                    .method("getPortalName", args -> portal.name)
                                                    .method("getTargetMapId", args -> portal.targetMap)
                                                    .method("getTargetPortalName", args -> portal.targetName)
                                                    // MoopleDEV saveLocation/getSavedLocation, kept until the channel restarts.
                                                    .method("saveLocation", args -> {
                                                        SAVED.put(key(session, args), session.getPlayer().getMapId());
                                                        return null;
                                                    })
                                                    .method("getSavedLocation", args -> {
                                                        Long map = SAVED.remove(key(session, args));
                                                        return map == null ? -1 : map;
                                                    })
                                                    // A started quest whose only remaining step is reaching this portal.
                                                    .method("completeQuest", args -> server.quest.MapleQuest.commit(session.getPlayer(),
                                                            AbstractScriptManager.number(args, 0, 1, 0xffffffffL), 0, true))
                                                    .method("warpToTarget", args -> {
                                                        if (portal.targetMap == server.maps.ClassicMaps.NO_MAP) {
                                                            throw new IllegalArgumentException("Portal has no map target");
                                                        }
                                                        ClassicMaps.Portal target = ClassicMaps.load(portal.targetMap)
                                                                                               .named(portal.targetName);
                                                        session.getPlayer().changeMap(portal.targetMap, target.index);
                                                        return null;
                                                    });
            AbstractScriptManager script = AbstractScriptManager.open(AbstractScriptManager.Kind.PORTAL, portal.script, "pi", api);
            if (script == null) {
                LOG.warning("Portal script unavailable: " + portal.script);
                session.getSend().packet(tools.packets.InventoryPackets.acknowledgeAction(), "local_portal_missing");
                return true;
            }
            Object result = script.call("enter", api);
            if (Boolean.FALSE.equals(result)) {
                session.getSend().packet(tools.packets.InventoryPackets.acknowledgeAction(), "local_portal_blocked");
            }
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Portal script failed: " + portal.script, failure);
        }
        return true;
    }
}
