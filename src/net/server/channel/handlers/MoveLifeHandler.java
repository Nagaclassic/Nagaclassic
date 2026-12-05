// Credits: NagasakiGG
package net.server.channel.handlers;

import client.MapleClient;
import java.io.IOException;
import java.util.Arrays;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import net.server.channel.ClassicMovement;
import server.life.MonsterMovement;
import server.life.MonsterSnapshot;
import server.maps.MapleMap;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.data.output.PacketWriter;
import tools.packets.MobPackets;

/**
 * MOVE_LIFE (MoopleDEV MoveLifeHandler): the controller's movement of a monster, applied on the map and
 * acknowledged with the monster's MP; the map relays it to the other members.
 */
public final class MoveLifeHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                MapleMap map = s.fieldLife().map();
                if (map == null) {
                    return false;
                }
                MonsterMovement movement = parseMovement(slea);
                MonsterSnapshot monster = map.getMonsterByOid(movement.objectId);
                if (monster != null && map.moveMonster(s.currentCharacter().id, movement)) {
                    s.getSend().packet(MobPackets.movementAck(movement.objectId, movement.sequence, monster.maxMp), "mob_move_ack");
                    return true;
                }
                return false;
            }
        });
    }

    /** The controller request contains extra telemetry which observers do not read. */
    private static MonsterMovement parseMovement(SeekableLittleEndianAccessor slea) throws IOException {
        // Two ranges of the frame go to the observers unchanged.
        byte[] packet = packet(slea);
        long objectId = Integer.toUnsignedLong(slea.readInt());
        int sequence = Short.toUnsignedInt(slea.readShort());
        int flags = slea.readByte() & 0xff;
        int action = slea.readByte() & 0xff;
        long actionData = slea.readLong();
        slea.skip(2);
        int targetsStart = (int) slea.getPosition();
        int targetCount = slea.readByte() & 0xff;
        slea.skip(targetCount * 4);
        int areaCount = slea.readByte() & 0xff;
        slea.skip(areaCount * 2);
        if (Integer.toUnsignedLong(slea.readInt()) != 0) {
            throw new IOException("Special monster movement context is unsupported");
        }
        byte[] targets = Arrays.copyOfRange(packet, targetsStart, (int) slea.getPosition());
        readBoolean(slea);
        readBoolean(slea);
        slea.skip(16);
        long auxiliary = Integer.toUnsignedLong(slea.readInt());
        slea.skip(1);
        int movementStart = (int) slea.getPosition();
        slea.skip(4);
        int x = slea.readShort();
        int y = slea.readShort();
        slea.skip(4);
        int count = slea.readShort();
        if (count < 0 || count > slea.available() / 2) {
            throw new IOException("Invalid monster movement record count");
        }
        int foothold = -1;
        int direction = action == 255 ? -1 : action & 1;
        for (int i = 0; i < count; i++) {
            int command = slea.readByte() & 0xff;
            int size = ClassicMovement.recordSize(command, "monster");
            byte[] record = slea.read(size - 1);
            if (ClassicMovement.isAbsolute(command)) {
                x = shortAt(record, 0);
                y = shortAt(record, 2);
            }
            int fhOffset = ClassicMovement.footholdOffset(command);
            if (fhOffset >= 0) {
                foothold = shortAt(record, fhOffset);
            }
            if (command != 10 && command != 50 && command != 52) {
                direction = record[size - 5] & 1;
            }
        }
        byte[] movement = Arrays.copyOfRange(packet, movementStart, (int) slea.getPosition());
        int nibbleCount = slea.readByte() & 0xff;
        slea.skip((nibbleCount + 1) / 2);
        // 1D43FEF..1D44241: movement diagnostics, positions, flags and tick.
        slea.skip(28);
        readBoolean(slea);
        slea.skip(4);
        requireAvailable(slea, 0);
        // 1D0CF90/1DE54B0: no controller-only telemetry or nibble array.
        byte[] observer = new PacketWriter().u8(flags).u8(action).u64(actionData)
                .raw(targets).u32(auxiliary).raw(movement).u8(0).bytes();
        return new MonsterMovement(objectId, sequence, x, y, foothold,
                direction, true, observer);
    }

    /** s16 at an offset of a movement record. */
    private static int shortAt(byte[] record, int offset) {
        return (short) (record[offset] & 0xff | record[offset + 1] << 8);
    }
}
