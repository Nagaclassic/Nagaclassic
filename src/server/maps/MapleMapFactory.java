// Credits: NagasakiGG
package server.maps;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Creates and caches the maps of one channel. Map.wz data comes from ClassicMaps, which caches it
 * across channels.
 */
public class MapleMapFactory {

    private final int channel;
    private final Map<Long, MapleMap> maps = new ConcurrentHashMap<>();

    public MapleMapFactory(int channel) {
        this.channel = channel;
    }

    public MapleMap getMap(long mapid) throws IOException {
        MapleMap map = maps.get(mapid);
        if (map != null) {
            return map;
        }
        MapleMap created = new MapleMap(mapid, channel, ClassicMaps.load(mapid));
        map = maps.putIfAbsent(mapid, created);
        return map == null ? created : map;
    }

    public boolean isMapLoaded(long mapId) {
        return maps.containsKey(mapId);
    }

    public int getChannel() {
        return channel;
    }
}
