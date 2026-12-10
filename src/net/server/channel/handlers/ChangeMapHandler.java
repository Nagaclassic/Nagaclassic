// Credits: NagasakiGG
package net.server.channel.handlers;

import client.VitalsStore;
import client.MapleCharacter;
import client.MapleClient;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import scripting.portal.PortalScriptManager;
import server.maps.ClassicMaps;
import tools.data.input.SeekableLittleEndianAccessor;

/**
 * CHANGE_MAP (MoopleDEV ChangeMapHandler): a portal, the revive dialog or a direct map request (GM); the bare opcode
 * leaves the Cash Shop.
 */
public final class ChangeMapHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                if (slea.available() == 0 && s.isInCashShop()) {
                    s.leaveCashShop();
                    return true;
                }
                if (s.isInCashShop()) {
                    throw new IOException("Portal request outside field");
                }
                enterPortal(c, parse(slea));
            }
            return true;
        });
    }

    private static void enterPortal(MapleClient c, PortalRequest request) throws Exception {
        MapleCharacter chr = c.getPlayer();
        if (request.fieldKey != 0) {
            throw new IOException("Unexpected field key");
        }
        if (request.revive) {
            boolean revived = VitalsStore.revive(chr.getRecord().id, VitalsStore.DEFAULT_REVIVE_HP);
            if (!revived) {
                throw new IOException("Revive request of a living character");
            }
            long back = ClassicMaps.load(chr.getRecord().map).returnMap;
            chr.changeMap(back, ClassicMaps.load(back).returnPortal());
            return;
        }
        if (request.direct) {
            if (!chr.canUseGmCommands()) {
                return;
            }
            ClassicMaps.load(request.target).portal(0);
            chr.changeMap(request.target, 0);
            return;
        }
        if (request.target != 0xffffffffL) {
            throw new IOException("Unexpected portal target");
        }
        ClassicMaps.Portal from = ClassicMaps.load(chr.getRecord().map).named(request.name);
        if (PortalScriptManager.handle(c.getGameSession(), from)) {
            return;
        }
        // As in MoopleDEV, the target decides and not the portal type: 1 (invisible, e.g. into the trees of 10002070) and
        // 3 (walked into) lead to other maps just as 2 (visible) does.
        if (from.targetMap == server.maps.ClassicMaps.NO_MAP) {
            c.announce(tools.packets.InventoryPackets.acknowledgeAction(), "local_portal_refused");
            return;
        }
        ClassicMaps.Portal to = ClassicMaps.load(from.targetMap).named(from.targetName);
        chr.changeMap(from.targetMap, to.index);
    }

    /** A CHANGE_MAP request: a named portal, or a direct map ID (GM). */
    private static final class PortalRequest {

        public final String name;
        public final int fieldKey;
        public final long target;
        public final boolean direct;
        /** Mode 1 without a portal name: the revive dialog of a dead character (124C1D0 calls 182AF20 with target 0). */
        public final boolean revive;

        PortalRequest(String name, int fieldKey, long target, boolean direct, boolean revive) {
            this.revive = revive;
            this.name = name;
            this.fieldKey = fieldKey;
            this.target = target;
            this.direct = direct;
        }
    }

    private static PortalRequest parse(SeekableLittleEndianAccessor slea) throws IOException {
        if (slea.readInt() != 100) {
            throw new IOException("Unexpected portal prefix");
        }
        slea.readShort();
        slea.readLong();
        int mode = slea.readByte() & 255;
        if (mode > 1) {
            throw new IOException("Unsupported portal mode");
        }
        int key = slea.readByte() & 255;
        long target = Integer.toUnsignedLong(slea.readInt());
        int length = slea.readShort() & 65535;
        if (length > 32 || slea.available() != length + (length == 0 ? 3 : 7)) {
            throw new IOException("Unexpected portal request size");
        }
        String name = new String(slea.read(length), StandardCharsets.US_ASCII);
        if (length != 0) {
            slea.readPos();
        }
        if (slea.readByte() != 0 || slea.readByte() != 0) {
            throw new IOException("Unsupported portal transition option");
        }
        int direct = slea.readByte() & 255;
        boolean revive = mode == 1 && length == 0 && direct == 0;
        if (!revive && (mode != 0 || direct > 1 || (direct == 1) != (length == 0))) {
            throw new IOException("Unexpected direct map request");
        }
        return new PortalRequest(name, key, target, direct == 1, revive);
    }
}
