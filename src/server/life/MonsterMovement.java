// Credits: NagasakiGG
package server.life;

/** Validated client movement and its ordinary observer payload. */
public final class MonsterMovement {
    public final long objectId;
    public final int sequence;
    public final int x, y, foothold, direction;
    public final boolean hasPosition;
    private final byte[] broadcastData;

    public MonsterMovement(long objectId, int sequence, int x, int y,
            int foothold, int direction, boolean hasPosition, byte[] broadcastData) {
        this.objectId = objectId;
        this.sequence = sequence;
        this.x = x;
        this.y = y;
        this.foothold = foothold;
        this.direction = direction;
        this.hasPosition = hasPosition;
        this.broadcastData = broadcastData.clone();
    }

    /** Bytes following the observer packet's object ID; callers receive a copy. */
    public byte[] getBroadcastData() {
        return broadcastData.clone();
    }
}
