// Credits: NagasakiGG
package server.maps;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import provider.MapleData;
import provider.MapleDataProviderFactory;
import provider.MapleDataTool;

/**
 * Map names from String.wz/Map.img (region / map ID / streetName, mapName) for the GM command /m &lt;text&gt;,
 * like MoopleEurope's map search.
 */
public final class MapSearch {

    private static volatile Map<Long, String> names;

    private MapSearch() {
    }

    /** "Street: Name" by map ID, ascending; loaded once. */
    public static Map<Long, String> names() throws IOException {
        Map<Long, String> current = names;
        if (current != null) {
            return current;
        }
        synchronized (MapSearch.class) {
            if (names == null) {
                Map<Long, String> loaded = new TreeMap<>();
                for (MapleData region : MapleDataProviderFactory.getImage("String.wz", "Map.img").getChildren()) {
                    for (MapleData map : region.getChildren()) {
                        long id;
                        try {
                            id = Long.parseLong(map.getName());
                        } catch (NumberFormatException notAMap) {
                            continue;
                        }
                        String street = MapleDataTool.getValueText(map, "streetName", "").trim();
                        String name = MapleDataTool.getValueText(map, "mapName", "").trim();
                        loaded.put(id, street.isEmpty() ? name : street + ": " + name);
                    }
                }
                names = Collections.unmodifiableMap(loaded);
            }
            return names;
        }
    }

    /** IDs of the maps whose street or map name contains text (case-insensitive), ascending. */
    public static List<Long> searchIds(String text) throws IOException {
        String needle = text.trim().toLowerCase(Locale.ROOT);
        List<Long> found = new ArrayList<>();
        if (needle.isEmpty()) {
            return found;
        }
        for (Map.Entry<Long, String> map : names().entrySet()) {
            if (map.getValue().toLowerCase(Locale.ROOT).contains(needle)) {
                found.add(map.getKey());
            }
        }
        return found;
    }

    /** Maps whose street or map name contains text (case-insensitive), as "mapid - Street: Name", by map ID. */
    public static List<String> search(String text) throws IOException {
        List<String> found = new ArrayList<>();
        for (long id : searchIds(text)) {
            found.add(line(id));
        }
        return found;
    }

    /** "mapid - Street: Name" of a map from String.wz. */
    public static String line(long id) throws IOException {
        return id + " - " + names().get(id);
    }
}
