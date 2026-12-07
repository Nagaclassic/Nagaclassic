// Credits: NagasakiGG
package server;

/**
 * One item offered in an NPC shop (shops / shopitems).
 */
public final class MapleShopItem {

    public final int shopId;
    public final int itemId;
    public final int price;
    public final int position;
    public final int reqItem;
    public final int reqItemQ;

    public MapleShopItem(int shopId, int itemId, int price, int position, int reqItem, int reqItemQ) {
        this.shopId = shopId;
        this.itemId = itemId;
        this.price = price;
        this.position = position;
        this.reqItem = reqItem;
        this.reqItemQ = reqItemQ;
    }
}
