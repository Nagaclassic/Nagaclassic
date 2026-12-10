// Credits: NagasakiGG
package server;

import constants.ItemConstants;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import provider.MapleData;
import provider.MapleDataProviderFactory;
import provider.MapleDataTool;

/**
 * Item data from Item.wz, Character.wz and String.wz, as in MoopleDEV (singleton, cached names).
 * NagaClassic reads only what its features use: pet names and pet info, consumable HP effects,
 * equipment info and whether an appearance asset exists.
 */
public final class MapleItemInformationProvider {

    private static final MapleItemInformationProvider instance = new MapleItemInformationProvider();
    private Map<Integer, String> petNames;

    private MapleItemInformationProvider() {
    }

    public static MapleItemInformationProvider getInstance() {
        return instance;
    }

    /** Pet name from String.wz/Pet.img; the whole table is validated on first use. */
    public synchronized String getPetName(int itemId) throws IOException {
        if (petNames == null) {
            Map<Integer, String> names = new HashMap<>();
            MapleData root = MapleDataProviderFactory.getImage("String.wz", "Pet.img");
            for (MapleData node : root.getChildren()) {
                final int id;
                try {
                    id = Integer.parseInt(node.getName());
                } catch (NumberFormatException malformed) {
                    throw new IOException("Invalid pet ID in String.wz/Pet.img.xml", malformed);
                }
                String name = MapleDataTool.getValueText(node, "name", null);
                if (name == null || name.trim().isEmpty()) {
                    throw new IOException("Pet WZ name is missing: " + id);
                }
                if (names.put(id, name) != null) throw new IOException("Duplicate pet WZ name entry: " + id);
            }
            petNames = names;
        }
        String name = petNames.get(itemId);
        if (name == null) throw new IOException("Pet WZ name is missing: " + itemId);
        return name;
    }

    /** The info node of Item.wz/Pet/&lt;id&gt;.img. */
    public MapleData getPetInfo(int itemId) throws IOException {
        MapleData pet = MapleDataProviderFactory.getImage("Item.wz", "Pet/" + itemId + ".img");
        MapleData info = MapleDataTool.child(pet, "info");
        if (info == null) throw new IOException("Pet WZ info is missing: " + itemId);
        return info;
    }

    /** spec/hp of a consumable in Item.wz/Consume/&lt;group&gt;.img; 0 when the item or value is absent. */
    public int getItemEffectHp(int itemId) throws IOException {
        String group = String.format(Locale.ROOT, "%04d.img", ItemConstants.category(itemId));
        MapleData root = MapleDataProviderFactory.getImage("Item.wz", "Consume/" + group);
        MapleData item = MapleDataTool.child(root, String.format(Locale.ROOT, "%08d", itemId));
        MapleData spec = item == null ? null : MapleDataTool.child(item, "spec");
        return spec == null ? 0 : MapleDataTool.getValueInt(spec, "hp", 0);
    }

    /** Valid Consume potion for Pet Auto HP (0x1417E9E20) or Pet Auto MP (0x1417EA120). */
    public boolean isAutoPotion(int itemId, boolean mp) throws IOException {
        if (!ItemConstants.isUse(itemId)) {
            return false;
        }
        MapleData item = getItemData(itemId);
        MapleData spec = item == null ? null : MapleDataTool.child(item, "spec");
        if (spec == null) {
            return false;
        }
        int flat = MapleDataTool.getValueInt(spec, mp ? "mp" : "hp", 0);
        int rate = MapleDataTool.getValueInt(spec, mp ? "mpR" : "hpR", 0);
        return flat >= 0 && rate >= 0 && (flat > 0 || rate > 0);
    }

    /**
     * The node of a USE, SETUP or ETC item (Item.wz/Consume|Install|Etc/&lt;group&gt;.img/&lt;id&gt;), or null when
     * the item does not exist.
     */
    public MapleData getItemData(int itemId) throws IOException {
        String directory;
        switch (ItemConstants.inventoryTypeId(itemId)) {
            case 2:
                directory = "Consume";
                break;
            case 3:
                directory = "Install";
                break;
            case 4:
                directory = "Etc";
                break;
            default:
                return null;
        }
        String image = directory + "/" + String.format(Locale.ROOT, "%04d.img", ItemConstants.category(itemId));
        if (!MapleDataProviderFactory.hasImage("Item.wz", image)) {
            return null;
        }
        return MapleDataTool.child(MapleDataProviderFactory.getImage("Item.wz", image), String.format(Locale.ROOT, "%08d", itemId));
    }

    /** MoopleDEV getSlotMax: info/slotMax, 100 when absent; 0 for an unknown item. */
    public int getSlotMax(int itemId) throws IOException {
        MapleData item = getItemData(itemId);
        if (item == null) {
            return 0;
        }
        MapleData info = MapleDataTool.child(item, "info");
        return info == null ? 100 : MapleDataTool.getValueInt(info, "slotMax", 100);
    }

    /** MoopleDEV getWatkForProjectile: info/incPAD of a throwing star or arrow, 0 when absent. */
    public int getWatkForProjectile(int itemId) throws IOException {
        MapleData item = getItemData(itemId);
        MapleData info = item == null ? null : MapleDataTool.child(item, "info");
        return info == null ? 0 : MapleDataTool.getValueInt(info, "incPAD", 0);
    }

    /** info/quest of a stackable item: only visible and collectable while its quest is active. */
    public boolean isQuestItem(int itemId) throws IOException {
        MapleData item = getItemData(itemId);
        MapleData info = item == null ? null : MapleDataTool.child(item, "info");
        return info != null && MapleDataTool.getValueInt(info, "quest", 0) != 0;
    }

    /** Whether the item ID belongs to rechargeable projectiles (throwing stars or bullets). */
    public boolean isRechargeable(int itemId) {
        int cat = ItemConstants.category(itemId);
        return cat == 207 || cat == 233;
    }

    /** WZ sell price (info/price) for equipment or stackable items; 0 when missing. */
    public int getPrice(int itemId) throws IOException {
        if (ItemConstants.isEquip(itemId)) {
            Map<String, String> info = getEquipInfoValues(client.inventory.ClassicEquipment.group(itemId), itemId);
            String raw = info == null ? null : info.get("price");
            if (raw == null || raw.trim().isEmpty()) {
                return 0;
            }
            return Integer.parseInt(raw.trim());
        }
        MapleData item = getItemData(itemId);
        MapleData info = item == null ? null : MapleDataTool.child(item, "info");
        return info == null ? 0 : MapleDataTool.getValueInt(info, "price", 0);
    }

    /** WZ recharge unit price (info/unitPrice) for throwing stars and bullets; 0.0 when missing. */
    public double getUnitPrice(int itemId) throws IOException {
        MapleData item = getItemData(itemId);
        MapleData info = item == null ? null : MapleDataTool.child(item, "info");
        if (info == null) {
            return 0.0;
        }
        String raw = MapleDataTool.getValueText(info, "unitPrice", "0");
        return Double.parseDouble(raw);
    }

    /** Script metadata (spec/script + spec/npc) for scripted consumables such as reward boxes. */
    public static final class ItemScript {
        public final int npc;
        public final String script;

        ItemScript(int npc, String script) {
            this.npc = npc;
            this.script = script;
        }
    }

    /** Returns spec/script & spec/npc for a USE item if scripted, else null. */
    public ItemScript getItemScript(int itemId) throws IOException {
        MapleData item = ItemConstants.isUse(itemId) ? getItemData(itemId) : null;
        MapleData spec = item == null ? null : MapleDataTool.child(item, "spec");
        if (spec == null) {
            return null;
        }
        String script = MapleDataTool.getValueText(spec, "script", "");
        if (script == null || script.trim().isEmpty()) {
            return null;
        }
        int npc = MapleDataTool.getValueInt(spec, "npc", 900000);
        return new ItemScript(npc, script.trim());
    }

    /**
     * MoopleDEV isDropRestricted: info/tradeBlock or info/quest. Such an item disappears when its owner
     * drops it instead of landing on the field.
     */
    public boolean isDropRestricted(int itemId) throws IOException {
        MapleData item = getItemData(itemId);
        MapleData info = item == null ? null : MapleDataTool.child(item, "info");
        return info != null && (MapleDataTool.getValueInt(info, "tradeBlock", 0) != 0 || MapleDataTool.getValueInt(info, "quest", 0) != 0);
    }

    /** The instant recovery of a consumable (spec of Item.wz/Consume), as MoopleDEV's MapleStatEffect. */
    public static final class Recovery {

        public final int hp, mp, hpPercent, mpPercent;
        /** Whether spec has anything besides instant hp/mp/hpR/mpR and the timed stats of MapleStatEffect (cures, moves). */
        public final boolean other;

        Recovery(int hp, int mp, int hpPercent, int mpPercent, boolean other) {
            this.hp = hp;
            this.mp = mp;
            this.hpPercent = hpPercent;
            this.mpPercent = mpPercent;
            this.other = other;
        }
    }

    /** spec of a USE item, or null when the item has none. */
    public Recovery getRecovery(int itemId) throws IOException {
        MapleData item = ItemConstants.isUse(itemId) ? getItemData(itemId) : null;
        MapleData spec = item == null ? null : MapleDataTool.child(item, "spec");
        if (spec == null) {
            return null;
        }
        boolean other = false;
        for (MapleData entry : spec.getChildren()) {
            String name = entry.getName();
            if (name.equals("hp") || name.equals("mp") || name.equals("hpR") || name.equals("mpR")) {
                continue;
            }
            if (name.equals("time") || MapleStatEffect.isBuffKey(name)) {
                // A timed stat is applied as a buff (MapleStatEffect.item).
                continue;
            }
            other = true;
        }
        return new Recovery(MapleDataTool.getValueInt(spec, "hp", 0), MapleDataTool.getValueInt(spec, "mp", 0),
                MapleDataTool.getValueInt(spec, "hpR", 0), MapleDataTool.getValueInt(spec, "mpR", 0), other);
    }

    /** spec/moveTo of a return scroll: a map ID, 999999999 for the nearest town, or 0 when absent. */
    public int getMoveTo(int itemId) throws IOException {
        MapleData item = ItemConstants.isUse(itemId) ? getItemData(itemId) : null;
        MapleData spec = item == null ? null : MapleDataTool.child(item, "spec");
        return spec == null ? 0 : MapleDataTool.getValueInt(spec, "moveTo", 0);
    }

    private final Map<String, Map<String, String>> equipInfoCache = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * MoopleDEV getEquipStats: the direct values of the info node of Character.wz/&lt;group&gt;/&lt;id&gt;.img
     * (name -> value text), cached per item. Only the info node is read (streaming), not the animation
     * frames of the image, which made the first login after a restart take seconds per worn item.
     */
    public Map<String, String> getEquipInfoValues(String group, int itemId) throws IOException {
        String key = characterImage(group, itemId);
        Map<String, String> cached = equipInfoCache.get(key);
        if (cached != null) {
            return cached;
        }
        java.nio.file.Path file = MapleDataProviderFactory.getDataPath("Character.wz", key + ".xml");
        Map<String, String> values = new java.util.LinkedHashMap<>();
        boolean found = false;
        if (java.nio.file.Files.isRegularFile(file)) {
            try (java.io.InputStream input = java.nio.file.Files.newInputStream(file)) {
                javax.xml.stream.XMLStreamReader reader = provider.wz.XmlSecurity.newXmlInputFactory().createXMLStreamReader(input);
                int depth = 0;
                int infoDepth = -1;
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == javax.xml.stream.XMLStreamConstants.START_ELEMENT) {
                        depth++;
                        String name = reader.getAttributeValue(null, "name");
                        if (infoDepth < 0 && depth == 2 && "imgdir".equals(reader.getLocalName()) && "info".equals(name)) {
                            infoDepth = depth;
                            found = true;
                        } else if (infoDepth > 0 && depth == infoDepth + 1 && name != null) {
                            String value = reader.getAttributeValue(null, "value");
                            if (value != null) {
                                values.put(name, value);
                            }
                        }
                    } else if (event == javax.xml.stream.XMLStreamConstants.END_ELEMENT) {
                        if (depth == infoDepth) {
                            break;
                        }
                        depth--;
                    }
                }
                reader.close();
            } catch (javax.xml.stream.XMLStreamException malformed) {
                throw new IOException("Invalid Classic XML metadata", malformed);
            }
        } else {
            MapleData info = getEquipInfo(group, itemId);
            if (info != null) {
                found = true;
                for (MapleData child : info.getChildren()) {
                    Object raw = child.getData();
                    if (raw instanceof String || raw instanceof Number) {
                        values.put(child.getName(), raw.toString());
                    }
                }
            }
        }
        if (!found) {
            return null;
        }
        Map<String, String> result = java.util.Collections.unmodifiableMap(values);
        equipInfoCache.put(key, result);
        return result;
    }

    /** The info node of Character.wz/&lt;group&gt;/&lt;id&gt;.img, or null when the image has none. */
    public MapleData getEquipInfo(String group, int itemId) throws IOException {
        return MapleDataTool.child(MapleDataProviderFactory.getImage("Character.wz", characterImage(group, itemId)), "info");
    }

    /** Whether Character.wz has the image (equipment, face, hair; group null for the archive root, e.g. skins). */
    public boolean hasCharacterAsset(String group, long itemId) {
        return MapleDataProviderFactory.hasImage("Character.wz", characterImage(group, itemId));
    }

    private static String characterImage(String group, long itemId) {
        String file = String.format(Locale.ROOT, "%08d.img", itemId);
        return group == null ? file : group + "/" + file;
    }
}
