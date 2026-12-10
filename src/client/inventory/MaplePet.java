// Credits: NagasakiGG
package client.inventory;

import constants.ItemConstants;
import client.CashShopStore;
import client.CharacterStore;
import java.io.IOException;
import server.maps.ClassicMaps;
import tools.packets.PetPackets;

/**
 * A pet item, as MoopleDEV's MaplePet: the cash item (unique ID, item ID, remaining life) and its WZ
 * name. NagaClassic pets live in the cash bag and have no level, closeness or fullness yet.
 */
public final class MaplePet {

    private final CashShopStore.Item item;
    private final String name;

    private MaplePet(CashShopStore.Item item, String name) {
        this.item = item;
        this.name = name;
    }

    /** MoopleDEV loadFromDb: the living pet in this cash bag slot, or null. */
    public static MaplePet loadFromBag(CharacterStore.Stored owner, int slot) throws Exception {
        if (slot == 0 || slot > CashShopStore.CASH_BAG_CAPACITY) {
            return null;
        }
        long now = System.currentTimeMillis();
        for (CashShopStore.BagItem entry : CashShopStore.bag(owner)) {
            if (entry.type == CashShopStore.CASH_ITEMS && entry.slot == slot && ItemConstants.isPet(entry.item.itemId) && entry.item.petLifeMs > now) {
                return new MaplePet(entry.item, server.CashShop.petName(entry.item.itemId));
            }
        }
        return null;
    }

    public long getUniqueId() {
        return item.id;
    }

    public int getItemId() {
        return item.itemId;
    }

    public String getName() {
        return name;
    }

    public boolean isAlive() {
        return item.petLifeMs > System.currentTimeMillis();
    }

    /** PET_VISIBILITY for this pet beside the owner's spawn portal (restore: after a field change). */
    public byte[] spawnPacket(CharacterStore.Stored owner, boolean restore) throws IOException {
        ClassicMaps.Portal portal = ClassicMaps.load(owner.map).portal(owner.portal);
        return PetPackets.show(owner.id, item.itemId, item.id, name, portal.x, portal.y, restore);
    }
}
