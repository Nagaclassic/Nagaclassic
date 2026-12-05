// Credits: NagasakiGG
package net.server.world;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.server.PlayerStorage;
import net.server.channel.Channel;

/**
 * One world, as in MoopleDEV. Its PlayerStorage holds every online character of all channels, which is
 * what party and buddy lookups use. NagaClassic serves one world (0) from one process.
 */
public final class World {

    private static final Map<Integer, World> WORLDS = new ConcurrentHashMap<>();
    private final int id;
    private final PlayerStorage players = new PlayerStorage();

    private World(int id) {
        this.id = id;
    }

    public static World getInstance(int world) {
        return WORLDS.computeIfAbsent(world, World::new);
    }

    public int getId() {
        return id;
    }

    public PlayerStorage getPlayerStorage() {
        return players;
    }

    public Channel getChannel(int channel) {
        return Channel.getInstance(channel);
    }

    /** The channel connection of an online character, or null (party and buddy lookups). */
    public net.server.channel.ClassicGameSession getGameSession(long characterId) {
        client.MapleCharacter online = players.getCharacterById(characterId);
        return online == null ? null : online.getClient().getGameSession();
    }
}
