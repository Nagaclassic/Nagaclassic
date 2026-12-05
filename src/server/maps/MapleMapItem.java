// Credits: NagasakiGG
package server.maps;

/**
 * An item lying on a map, as in MoopleDEV: who may pick it up (owner and owner type) and which quest, if
 * any, it belongs to. Immutable; the map registry owns its lifetime.
 */
public final class MapleMapItem {

    /** MoopleDEV drop types: only the owner, the owner's party, everyone, explosive (everyone). */
    public static final int OWNER = 0, PARTY = 1, FREE_FOR_ALL = 2, EXPLOSIVE = 3;
    /** Owner-only drops become free for all after this time, as in GMS. */
    public static final long OWNERSHIP_MILLIS = 15_000;
    /** MoopleDEV ExpireMapItemJob delay. */
    public static final long EXPIRY_MILLIS = 180_000;

    public final long objectId, ownerId, dropperObjectId, droppedAt;
    /** itemId 0 is a meso drop; quantity is then the meso amount. */
    public final int itemId, quantity, ownerType, questId, x, y, sourceX, sourceY;

    public MapleMapItem(long objectId, int itemId, int quantity, long ownerId, int ownerType, int questId,
            int x, int y, long dropperObjectId, int sourceX, int sourceY, long droppedAt) {
        this.objectId = objectId;
        this.itemId = itemId;
        this.quantity = quantity;
        this.ownerId = ownerId;
        this.ownerType = ownerType;
        this.questId = questId;
        this.x = x;
        this.y = y;
        this.dropperObjectId = dropperObjectId;
        this.sourceX = sourceX;
        this.sourceY = sourceY;
        this.droppedAt = droppedAt;
    }

    public boolean isMeso() {
        return itemId == 0;
    }

    /** Whether the character may take the item now (party drops are treated as owner drops). */
    public boolean canLoot(long characterId, long now) {
        return ownerType >= FREE_FOR_ALL || characterId == ownerId || now - droppedAt >= OWNERSHIP_MILLIS;
    }
}
