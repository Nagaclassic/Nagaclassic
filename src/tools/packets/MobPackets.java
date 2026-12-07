// Credits: NagasakiGG
package tools.packets;

import net.SendOpcode;
import server.life.MapleLifeFactory;
import server.life.MapleMonsterStats;
import server.life.MonsterSnapshot;
import server.life.MonsterMovement;
import server.maps.ClassicMaps.Mob;
import tools.data.output.PacketWriter;

/**
 * Monster spawn, control, movement, health and removal packets.
 */
public final class MobPackets {

    private MobPackets() {
    }

    public static int initialStance(int action, int direction) {
        // Direction alone asks the client to choose an action before its vectors exist.
        return action | (direction & 1);
    }

    public static byte[] controller(MonsterSnapshot monster) {
        return controller(monster.objectId, monster.template, monster.x, monster.y, monster.foothold,
                monster.direction, 100, monster.hp, monster.initialAction);
    }

    /** Grant control only after MOB_ENTER_FIELD created this ordinary mob. */
    public static byte[] controller(long objectId, Mob mob, long maxHp) {
        return controller(objectId, mob.template, mob.x, mob.y, mob.foothold, mob.direction, 100, maxHp);
    }

    public static byte[] controller(long objectId, int template, int x, int y, int foothold,
            int direction, int hpScale, long currentHp) {
        MapleMonsterStats metadata = MapleLifeFactory.getSupportedMonsterStats(template);
        if (metadata == null) throw new IllegalArgumentException("Unsupported monster template: " + template);
        return controller(objectId, template, x, y, foothold, direction, hpScale, currentHp, metadata.initialAction);
    }

    private static byte[] controller(long objectId, int template, int x, int y, int foothold,
            int direction, int hpScale, long currentHp, int initialAction) {
        // Pool 1DC0670 calls 1CDFBC0 for an existing mob: exactly 89 bytes.
        return new PacketWriter().opcode(SendOpcode.MOB_CONTROLLER)
                .u8(1).u32(objectId).u8(0).u32(template).u8(0).raw(new byte[20])
                .u16(x).u16(y).u8(initialStance(initialAction, direction))
                .u16(foothold).u16(foothold).u8(0).u8(-1).u16(0).u16(0)
                .u32(hpScale).u64(currentHp).u32(0).u32(0).u32(0).u32(0)
                .u32(-1).u32(0).u32(0).u8(0).bytes();
    }

    public static byte[] movementAck(long objectId, int sequence, long mp) {
        // Reader 1D0DC40: no next skill or server-requested attack.
        return new PacketWriter().opcode(SendOpcode.MOB_MOVE_RESPONSE)
                .u32(objectId).u16(sequence).u8(0).u32(mp).u32(0).u16(0)
                .u32(0).u32(0).u8(0).bytes();
    }

    public static byte[] death(long objectId) {
        // 1DBF870: remove type 1 includes both u32 fields selected by 3017E0.
        return new PacketWriter().opcode(SendOpcode.MOB_LEAVE_FIELD)
                .u32(objectId).u8(1).u8(0).u32(0).u32(0).bytes();
    }

    /** Show the ordinary monster's remaining health, measured from 0 to 100. */
    public static byte[] health(long objectId, int percent) {
        if (percent < 0 || percent > 100) {
            throw new IllegalArgumentException("Monster health percentage must be 0..100");
        }
        // 1D0F020 reads u32 gauge and u8 show flag after the pool's object ID.
        return new PacketWriter().opcode(SendOpcode.MOB_HEALTH)
                .u32(objectId).u32(percent).u8(1).bytes();
    }

    /**
     * APPLY_MONSTER_STATUS (MoopleDEV applyMonsterStatus): u32 object, 20-byte mask, per status in ascending bit order
     * u32 value, u32 skill and u16 time in units of 500 ms (4CEF1A), then one u32 for each status with an extra value,
     * u16, u8 and for a movement status one u8 (analysis/mob-stat/mobstat_trace.py).
     */
    public static byte[] applyMonsterStatus(long objectId, client.status.MonsterStatusEffect effect, long remainingMs) {
        PacketWriter w = new PacketWriter().opcode(SendOpcode.APPLY_MONSTER_STATUS).u32(objectId);
        writeStatusMask(w, effect.stati.keySet());
        int time = (int) Math.min(65535, (Math.max(0, remainingMs) + 499) / 500);
        effect.stati.forEach((status, value) -> w.u32(value).u32(effect.skillId).u16(time));
        boolean movement = false;
        for (client.status.MonsterStatus status : effect.stati.keySet()) {
            if (status.extra) w.u32(status == client.status.MonsterStatus.DISORDER ? effect.characterId : 0);
            movement |= status.isMovement();
        }
        w.u16(0).u8(0);
        if (movement) w.u8(0);
        return w.bytes();
    }

    /**
     * DAMAGE_MONSTER (MoopleDEV damageMonster, 0x03E8): shows damage without an attack. Reader 1C7B020 reads u8 kind
     * (anything != 2 shows the number), u64 damage and, only when damagedByMob > 0, u64 HP and u64 maximum HP.
     */
    public static byte[] damageMonster(MonsterSnapshot monster, long damage) {
        return damageMonster(monster.objectId, damage, monster.damagedByMob, monster.hp, monster.maxHp);
    }

    static byte[] damageMonster(long objectId, long damage, boolean damagedByMob, long hp, long maxHp) {
        PacketWriter w = new PacketWriter().opcode(SendOpcode.DAMAGE_MONSTER).u32(objectId).u8(0).u64(damage);
        if (damagedByMob) {
            w.u64(hp).u64(maxHp);
        }
        return w.bytes();
    }

    /** CANCEL_MONSTER_STATUS: u32 object, 20-byte mask, u8 and for a movement status one u8. */
    public static byte[] cancelMonsterStatus(long objectId, java.util.Set<client.status.MonsterStatus> stati) {
        PacketWriter w = new PacketWriter().opcode(SendOpcode.CANCEL_MONSTER_STATUS).u32(objectId);
        writeStatusMask(w, stati);
        w.u8(0);
        if (stati.stream().anyMatch(client.status.MonsterStatus::isMovement)) w.u8(0);
        return w.bytes();
    }

    private static void writeStatusMask(PacketWriter w, java.util.Set<client.status.MonsterStatus> stati) {
        if (stati.isEmpty()) throw new IllegalArgumentException("No monster status");
        int[] mask = new int[5];
        for (client.status.MonsterStatus status : stati) mask[status.bit >> 5] |= 1 << (31 - (status.bit & 31));
        for (int dword : mask) w.u32(dword & 0xffffffffL);
    }

    public static byte[] movementBroadcast(MonsterMovement movement) {
        return new PacketWriter().opcode(SendOpcode.MOB_MOVE)
                .u32(movement.objectId).raw(movement.getBroadcastData()).bytes();
    }

    public static byte[] spawn(MonsterSnapshot monster) {
        // Ordinary CMob consumes 140 bytes, including the absent optional fields.
        return new PacketWriter().opcode(SendOpcode.MOB_ENTER_FIELD).u8(0).u32(monster.objectId)
                .u8(0).u32(monster.template).u8(0).raw(new byte[20])
                .u16(monster.x).u16(monster.y).u8(initialStance(monster.initialAction, monster.direction))
                .u16(monster.foothold).u16(monster.foothold).u8(0).u8(-1).u16(0).u16(0)
                .u32(100).u64(monster.hp).u32(0).u32(0).u32(0).u32(0)
                .u32(-1).raw(new byte[13])
                // Size percentage also scales the hitbox; zero makes monsters unhittable.
                .u32(100).raw(new byte[43]).bytes();
    }
}
