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
