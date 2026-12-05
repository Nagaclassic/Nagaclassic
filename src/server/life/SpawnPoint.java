// Credits: NagasakiGG
package server.life;

import server.maps.ClassicMaps;

/**
 * A Map.wz monster spawn, as MoopleDEV's SpawnPoint: where the monster appears and when it comes back.
 * mobTime &lt; 0 never respawns, 0 uses the map's interval, &gt; 0 is in seconds.
 */
public final class SpawnPoint {

    private final ClassicMaps.Mob life;
    private final MapleMonsterStats stats;

    public SpawnPoint(ClassicMaps.Mob life, MapleMonsterStats stats) {
        this.life = life;
        this.stats = stats;
    }

    public MapleMonsterStats getStats() {
        return stats;
    }

    public int getMobTime() {
        return life.mobTime;
    }

    public boolean respawns() {
        return life.mobTime >= 0;
    }

    /** Respawn delay in milliseconds for this spawn on a map with the given default interval. */
    public long respawnDelay(long mapInterval) {
        return life.mobTime > 0 ? life.mobTime * 1000L : mapInterval;
    }

    /** A fresh monster at this spawn with full HP. */
    public MapleMonster getMonster(long objectId) {
        return new MapleMonster(objectId, this, stats, life.x, life.y, life.foothold, life.direction);
    }
}
