// Credits: NagasakiGG
package server;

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
 * Item and monster names from String.wz for the GM commands /item &lt;text&gt; and /mob &lt;text&gt;, like
 * MoopleEurope's item and mob search (MapleItemInformationProvider.getAllItems, MapleLifeFactory mob names).
 * - Items: Eqp.img (nested by world and category), Consume.img, Ins.img, Etc.img (nested), Cash.img, Pet.img.
 * - Monsters: Mob.img.
 * Every node whose name is a number and which has a "name" string counts; the images are read once.
 */
public final class WzStringSearch {

    private static final String[] ITEM_IMAGES = { "Eqp.img", "Consume.img", "Ins.img", "Etc.img", "Cash.img", "Pet.img" };

    private static volatile Map<Integer, String> items, mobs;

    private WzStringSearch() {
    }

    /** Item names by item ID, ascending. */
    public static Map<Integer, String> items() throws IOException {
        Map<Integer, String> current = items;
        if (current == null) {
            synchronized (WzStringSearch.class) {
                if (items == null) {
                    items = load(ITEM_IMAGES);
                }
                current = items;
            }
        }
        return current;
    }

    /** Monster names by template ID, ascending. */
    public static Map<Integer, String> mobs() throws IOException {
        Map<Integer, String> current = mobs;
        if (current == null) {
            synchronized (WzStringSearch.class) {
                if (mobs == null) {
                    mobs = load("Mob.img");
                }
                current = mobs;
            }
        }
        return current;
    }

    /** Entries whose name contains text (case-insensitive), as "id - name", by ID; an ID typed as text matches too. */
    public static List<String> search(Map<Integer, String> names, String text) {
        String needle = text.trim().toLowerCase(Locale.ROOT);
        List<String> found = new ArrayList<>();
        if (needle.isEmpty()) {
            return found;
        }
        for (Map.Entry<Integer, String> entry : names.entrySet()) {
            if (entry.getValue().toLowerCase(Locale.ROOT).contains(needle)) {
                found.add(entry.getKey() + " - " + entry.getValue());
            }
        }
        return found;
    }

    private static Map<Integer, String> load(String... images) throws IOException {
        Map<Integer, String> loaded = new TreeMap<>();
        for (String image : images) {
            if (MapleDataProviderFactory.hasImage("String.wz", image)) {
                collect(MapleDataProviderFactory.getImage("String.wz", image), loaded);
            }
        }
        return Collections.unmodifiableMap(loaded);
    }

    private static void collect(MapleData node, Map<Integer, String> names) {
        for (MapleData child : node.getChildren()) {
            String name = child.getName();
            if (!name.isEmpty() && name.chars().allMatch(Character::isDigit) && name.length() <= 9 && MapleDataTool.child(child, "name") != null) {
                String text = MapleDataTool.getValueText(child, "name", "").trim();
                if (!text.isEmpty()) {
                    names.putIfAbsent(Integer.parseInt(name), text);
                }
            } else if (!child.getChildren().isEmpty()) {
                collect(child, names);
            }
        }
    }
}
