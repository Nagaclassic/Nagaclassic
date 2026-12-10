// Credits: NagasakiGG
package constants;

import client.inventory.MapleInventoryType;

/**
 * Item ID ranges (MoopleEurope ItemConstants): itemId / 1000000 is the inventory tab,
 * itemId / 10000 the item category, which is also the WZ image group (e.g. 0207.img).
 */
public final class ItemConstants {

    public static final int RETURN_SCROLL = 203;
    public static final int THROWING_STAR = 207;
    public static final int LONGCOAT = 105;
    public static final int PET = 500;

    private ItemConstants() {
    }

    /** Inventory tab number: 1 equip, 2 use, 3 setup, 4 etc, 5 cash. */
    public static int inventoryTypeId(int itemId) {
        return itemId / 1000000;
    }

    /** MoopleEurope getInventoryType; UNDEFINED for IDs outside the five tabs. */
    public static MapleInventoryType getInventoryType(int itemId) {
        MapleInventoryType type = MapleInventoryType.getByType((byte) inventoryTypeId(itemId));
        return type == null ? MapleInventoryType.UNDEFINED : type;
    }

    public static boolean isEquip(int itemId) {
        return inventoryTypeId(itemId) == MapleInventoryType.EQUIP.getType();
    }

    public static boolean isUse(int itemId) {
        return inventoryTypeId(itemId) == MapleInventoryType.USE.getType();
    }

    public static boolean isCash(int itemId) {
        return inventoryTypeId(itemId) == MapleInventoryType.CASH.getType();
    }

    /** Item category, e.g. 207 throwing stars, 500 pets; for weapons the weapon type. */
    public static int category(int itemId) {
        return itemId / 10000;
    }

    /** MoopleEurope isThrowingStar; such a stack may be empty. */
    public static boolean isThrowingStar(int itemId) {
        return category(itemId) == THROWING_STAR;
    }

    public static boolean isPet(int itemId) {
        return category(itemId) == PET;
    }

    public static boolean isReturnScroll(int itemId) {
        return category(itemId) == RETURN_SCROLL;
    }

    public static boolean isLongcoat(int itemId) {
        return category(itemId) == LONGCOAT;
    }
}
