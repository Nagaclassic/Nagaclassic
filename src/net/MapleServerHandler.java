/*
This file is part of the OdinMS Maple Story Server
Copyright (C) 2008 Patrick Huy <patrick.huy@frz.cc>
Matthias Butz <matze@odinms.de>
Jan Christian Meyer <vimes@odinms.de>

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as
published by the Free Software Foundation version 3 as published by
the Free Software Foundation. You may not use, modify or distribute
this program under any other version of the GNU Affero General Public
License.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU Affero General Public License for more details.

You should have received a copy of the GNU Affero General Public License
along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
package net;

import client.MapleClient;
import java.io.IOException;
import tools.data.input.ByteArrayByteStream;
import tools.data.input.GenericSeekableLittleEndianAccessor;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * NagaClassic keeps its blocking sockets and Classic codec in net.server.Server; this class is the
 * MoopleDEV messageReceived step: decode the opcode, look up the handler, validate, dispatch.
 */
public class MapleServerHandler {

    private final PacketProcessor processor;
    private int world = -1, channel = -1;

    public MapleServerHandler() {
        this.processor = PacketProcessor.getProcessor(-1, -1);
    }

    public MapleServerHandler(int world, int channel) {
        this.processor = PacketProcessor.getProcessor(world, channel);
        this.world = world;
        this.channel = channel;
    }

    public int getWorld() {
        return world;
    }

    public int getChannel() {
        return channel;
    }

    /**
     * Dispatches one decrypted frame. Returns false when no handler exists or the handler declined
     * the request. A failed validateState is an IOException, like the state checks it replaces;
     * handler exceptions reach the caller unchanged.
     */
    public boolean messageReceived(MapleClient client, byte[] content) throws Exception {
        if (content == null || content.length < 2) {
            throw new IOException("Packet lacks opcode");
        }
        SeekableLittleEndianAccessor slea = new GenericSeekableLittleEndianAccessor(new ByteArrayByteStream(content));
        short packetId = slea.readShort();
        final MaplePacketHandler packetHandler = processor.getHandler(packetId);
        if (packetHandler == null) {
            return false;
        }
        if (!packetHandler.validateState(client)) {
            throw new IOException(String.format("Unexpected client state for opcode 0x%04x (%s)", packetId & 0xFFFF, packetHandler.getClass().getSimpleName()));
        }
        client.setPacketHandled(true);
        try {
            packetHandler.handlePacket(slea, client);
        } catch (MaplePacketException wrapped) {
            throw wrapped.getOriginal();
        }
        return client.isPacketHandled();
    }
}
