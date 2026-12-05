// Credits: NagasakiGG
package net.server.channel;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import server.maps.MapleMapFactory;

/**
 * One game channel, as in MoopleDEV. NagaClassic serves every channel from one listener in
 * net.server.Server, so channels are looked up by number instead of Server.getInstance().getChannel.
 */
public final class Channel {

    private static final Map<Integer, Channel> CHANNELS = new ConcurrentHashMap<>();
    private final int channel;
    private final MapleMapFactory mapFactory;

    private Channel(int channel) {
        this.channel = channel;
        this.mapFactory = new MapleMapFactory(channel);
    }

    public static Channel getInstance(int channel) {
        return CHANNELS.computeIfAbsent(channel, Channel::new);
    }

    public int getId() {
        return channel;
    }

    public MapleMapFactory getMapFactory() {
        return mapFactory;
    }
}
