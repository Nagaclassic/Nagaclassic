// Credits: NagasakiGG
package server;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import provider.MapleData;
import provider.MapleDataProviderFactory;
import provider.MapleDataTool;

/**
 * Cash Shop commodities (Etc.wz/Commodity.img) and packages (Etc.wz/CashPackage.img), as in MoopleDEV.
 * Loaded once; the Cash Shop logic decides what may be sold.
 */
public final class CashItemFactory {

    private static Map<Integer, CashItem> items;
    private static Map<Integer, List<Integer>> packages;

    /** One Commodity.img entry, keyed by its serial number (SN). */
    public static final class CashItem {

        public final int serial, itemId, quantity, price, days, limit, gender, minLevel;
        public final String start, end;
        public final boolean onSale, giftable;

        private CashItem(MapleData node) {
            serial = MapleDataTool.getValueInt(node, "SN", 0);
            itemId = MapleDataTool.getValueInt(node, "ItemId", 0);
            quantity = MapleDataTool.getValueInt(node, "Count", 1);
            price = MapleDataTool.getValueInt(node, "Price", -1);
            days = MapleDataTool.getValueInt(node, "Period", 0);
            limit = MapleDataTool.getValueInt(node, "LimitMax", 0);
            gender = MapleDataTool.getValueInt(node, "Gender", 2);
            minLevel = MapleDataTool.getValueInt(node, "ReqLEV", 0);
            start = MapleDataTool.getValueText(node, "termStart", "");
            end = MapleDataTool.getValueText(node, "termEnd", "");
            onSale = MapleDataTool.getValueInt(node, "OnSale", 0) == 1 && MapleDataTool.getValueInt(node, "WebShop", 0) == 0;
            giftable = MapleDataTool.getValueInt(node, "IsGift", 0) != 0;
        }
    }

    private CashItemFactory() {
    }

    /** The commodity with this serial number, or null. */
    public static synchronized CashItem getItem(int sn) throws IOException {
        load();
        return items.get(sn);
    }

    /** All commodities with a non-zero serial number. */
    public static synchronized Map<Integer, CashItem> getItems() throws IOException {
        load();
        return items;
    }

    /** Package item ID to the serial numbers it contains. */
    public static synchronized Map<Integer, List<Integer>> getPackages() throws IOException {
        load();
        return packages;
    }

    private static void load() throws IOException {
        if (items != null) {
            return;
        }
        Map<Integer, CashItem> loadedItems = new HashMap<>();
        for (MapleData node : MapleDataProviderFactory.getImage("Etc.wz", "Commodity.img").getChildren()) {
            CashItem item = new CashItem(node);
            if (item.serial != 0) {
                loadedItems.put(item.serial, item);
            }
        }
        Map<Integer, List<Integer>> loadedPackages = new HashMap<>();
        for (MapleData node : MapleDataProviderFactory.getImage("Etc.wz", "CashPackage.img").getChildren()) {
            MapleData serials = MapleDataTool.child(node, "SN");
            if (serials == null) {
                continue;
            }
            List<Integer> contents = new ArrayList<>();
            for (MapleData serial : serials.getChildren()) {
                contents.add(Integer.parseInt(MapleDataTool.valueText(serial)));
            }
            loadedPackages.put(Integer.parseInt(node.getName()), Collections.unmodifiableList(contents));
        }
        items = Collections.unmodifiableMap(loadedItems);
        packages = Collections.unmodifiableMap(loadedPackages);
    }
}
