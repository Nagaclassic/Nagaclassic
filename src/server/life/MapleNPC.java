// Credits: NagasakiGG
package server.life;

import java.awt.Point;
import server.maps.ClassicMaps;
import server.maps.MapleMapObject;
import server.maps.MapleMapObjectType;

/** An NPC placed on a map by Map.wz, as MoopleDEV's MapleNPC (template, position, foothold, range). */
public final class MapleNPC implements MapleMapObject {

    private final long objectId;
    private final ClassicMaps.Npc life;

    public MapleNPC(long objectId, ClassicMaps.Npc life) {
        this.objectId = objectId;
        this.life = life;
    }

    public long getMapObjectId() {
        return objectId;
    }

    @Override
    public int getObjectId() {
        return (int) objectId;
    }

    @Override
    public void setObjectId(int id) {
        throw new UnsupportedOperationException("NPC object IDs are assigned by the map");
    }

    @Override
    public MapleMapObjectType getType() {
        return MapleMapObjectType.NPC;
    }

    /** Map position; y is the foothold-adjusted cy, as the client places NPCs. */
    @Override
    public Point getPosition() {
        return new Point(life.x, life.cy);
    }

    @Override
    public void setPosition(Point position) {
        throw new UnsupportedOperationException("NPCs do not move");
    }

    public int getId() {
        return life.template;
    }

    public String getName() throws java.io.IOException {
        return MapleLifeFactory.getNPCName(life.template);
    }

    public int getFh() {
        return life.fh;
    }

    public int getRx0() {
        return life.rx0;
    }

    public int getRx1() {
        return life.rx1;
    }

    /** f: 0 faces left, 1 faces right. */
    public int getF() {
        return life.direction;
    }
}
