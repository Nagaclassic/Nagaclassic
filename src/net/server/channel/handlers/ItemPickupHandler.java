// Credits: NagasakiGG
package net.server.channel.handlers;

import constants.ItemConstants;
import client.CharacterStore;
import client.MesoStore;
import client.MapleCharacter;
import client.MapleClient;
import client.autoban.AutobanFactory;
import client.autoban.AutobanManager;
import java.awt.Point;
import java.util.ArrayList;
import java.util.List;
import net.server.channel.ClassicGameSession;
import server.maps.MapleMap;
import server.maps.MapleMapItem;
import server.quest.ClassicQuests;
import tools.packets.InventoryPackets;
import tools.packets.StatPackets;

/**
 * MoopleDEV ItemPickupHandler: takes a drop (USE/SETUP/ETC items, equipment, meso) into the character's
 * inventory. A quest drop needs the quest started. Always answers, so the client's pickup latch is released
 * also on rejection.
 * ITEM_PICKUP (18.11 0x032A), captured twice on the Sentinel quest drop: 34 body bytes, u8 0, u32 tick, u32 0,
 * i16 x, i16 y, u32 drop object ID (equal to the DROP_ENTER_FIELD object), u32, u8 1, u32, u32, u32. The object ID
 * and x/y are used; x/y is taken to be the character position as in v83 (readPos), which is not verified yet.
 *
 * Item vac (MoopleDEV SHORT_ITEM_VAC/ITEM_VAC with the v83 limits, see AutobanFactory): checked inside the map's
 * pickup, after the drop exists and may be looted, and before the inventory/meso transaction commits. A rejected
 * pickup rolls back, so no item or meso is written, and is answered like every refusal. Only a pickup that would
 * otherwise have succeeded yields evidence: a gone drop, another player's drop, a full inventory, an inactive
 * quest or a lost race for the drop never do. The evidence is reported after the session lock is released.
 * Not covered: pet pickup (no Classic packet handled yet).
 */
public final class ItemPickupHandler extends net.AbstractMaplePacketHandler {

    static final int BODY_LENGTH = 34;
    /** MoopleDEV distanceSq limits (50 and 300 units); v83 reference values, not verified for Classic. */
    static final double SHORT_ITEM_VAC_DISTANCE_SQ = 2500, ITEM_VAC_DISTANCE_SQ = 90000;

    /** Outcome of a pickup and the item vac evidence, if any. */
    public static final class Result {

        public final boolean taken;
        public final AutobanManager.Evidence evidence;

        Result(boolean taken, AutobanManager.Evidence evidence) {
            this.taken = taken;
            this.evidence = evidence;
        }
    }

    @Override
    public void handlePacket(tools.data.input.SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            Result result;
            synchronized (s) {
                if (slea.available() != BODY_LENGTH) {
                    s.getSend().packet(InventoryPackets.acknowledgeAction(), "local_pickup_malformed");
                    return false;
                }
                Request request = Request.read(slea);
                result = pickup(s, c, request.objectId, request.position);
            }
            if (result.evidence != null) {
                // Outside the session and map locks: a ban writes the account and ends the connection.
                result.evidence.rule.addPoint(c.getPlayer().getAutobanManager(), result.evidence);
            }
            return result.taken;
        });
    }

    /** The used fields of an ITEM_PICKUP request. */
    static final class Request {

        final Point position;
        final long objectId;

        private Request(Point position, long objectId) {
            this.position = position;
            this.objectId = objectId;
        }

        static Request read(tools.data.input.SeekableLittleEndianAccessor slea) {
            slea.readByte();
            slea.readInt();
            slea.readInt();
            Point position = slea.readPos();
            return new Request(position, Integer.toUnsignedLong(slea.readInt()));
        }
    }

    /**
     * MoopleDEV ItemPickupHandler distance checks: the pickup position against the drop (SHORT_ITEM_VAC), else the
     * character's accepted position against the drop (ITEM_VAC). Null when in range or the rule is off.
     */
    static AutobanFactory vacRule(Point pickup, Point character, MapleMapItem item) {
        if (pickup.distanceSq(item.x, item.y) > SHORT_ITEM_VAC_DISTANCE_SQ) {
            return AutobanFactory.SHORT_ITEM_VAC.isEnabled() ? AutobanFactory.SHORT_ITEM_VAC : null;
        }
        if (character.distanceSq(item.x, item.y) > ITEM_VAC_DISTANCE_SQ) {
            return AutobanFactory.ITEM_VAC.isEnabled() ? AutobanFactory.ITEM_VAC : null;
        }
        return null;
    }

    /** The item vac evidence of a pickup that was taken or rejected for it. */
    static AutobanManager.Evidence vacEvidence(AutobanFactory rule, MapleCharacter chr, MapleMapItem item, Point pickup,
            Point character, long positionAgeMillis, boolean rejected) {
        boolean shortVac = rule == AutobanFactory.SHORT_ITEM_VAC;
        long distance = (long) (shortVac ? pickup.distanceSq(item.x, item.y) : character.distanceSq(item.x, item.y));
        return AutobanManager.Evidence.of(rule, chr, "drop=0x" + Long.toHexString(item.objectId) + " item=" + item.itemId,
                "pickup=" + pickup.x + "," + pickup.y + " character=" + character.x + "," + character.y + " positionAgeMs="
                        + positionAgeMillis + " drop=" + item.x + "," + item.y + " distanceSq=" + distance,
                "distanceSq<=" + (long) (shortVac ? SHORT_ITEM_VAC_DISTANCE_SQ : ITEM_VAC_DISTANCE_SQ) + " (v83)", rejected);
    }

    public static Result pickup(ClassicGameSession s, MapleClient c, long objectId, Point pickupPosition) throws Exception {
        if (s.isInCashShop()) {
            return new Result(false, null);
        }
        MapleCharacter player = c.getPlayer();
        CharacterStore.Stored character = player.getRecord();
        Point characterPosition = player.getPosition();
        long positionAge = player.getPositionAgeMillis();
        List<client.inventory.ItemStore.Change> taken = new ArrayList<>();
        long[] meso = { -1 };
        int[] equipmentSlot = { 0 };
        MapleMapItem[] picked = new MapleMapItem[1];
        AutobanFactory[] vac = new AutobanFactory[1];
        boolean[] vacRejected = { false };
        MapleMap map = s.fieldLife().map();
        if (map == null) {
            return new Result(false, null);
        }
        MapleMap.Pickup result = map.pickItemDrop(character.id, objectId, item -> {
            picked[0] = item;
            if (item.questId > 0 && ClassicQuests.status(character.id, item.questId) != 1) {
                return false;
            }
            AutobanFactory rule = vacRule(pickupPosition, characterPosition, item);
            boolean reject = rule != null && rule.rejects(player);
            try (java.sql.Connection connection = tools.DatabaseConnection.getConnection()) {
                connection.setAutoCommit(false);
                try {
                    if (ItemConstants.isEquip(item.itemId)) {
                        // Equipment: the first free bag slot, WZ base stats (as the GM item grant).
                        int slot = client.inventory.InventoryStore.firstFreeBag(client.inventory.InventoryStore.equipment(connection, character.id, true));
                        if (slot == 0) {
                            connection.rollback();
                            return false;
                        }
                        client.inventory.InventoryStore.insertEquipment(connection, character.accountId, character.id, slot, item.itemId,
                                client.inventory.ClassicEquipment.slotFor(item.itemId));
                        vac[0] = rule;
                        if (!book(connection, reject, vacRejected)) return false;
                        equipmentSlot[0] = slot;
                        return true;
                    }
                    if (item.isMeso()) {
                        long total = MesoStore.gainMeso(connection, character.id, item.quantity);
                        if (total < 0) {
                            connection.rollback();
                            return false;
                        }
                        vac[0] = rule;
                        if (!book(connection, reject, vacRejected)) return false;
                        meso[0] = total;
                        return true;
                    }
                    List<client.inventory.ItemStore.Change> changes = client.inventory.ItemStore.add(connection, character.accountId,
                            character.id, item.itemId, item.quantity, server.MapleInventoryManipulator.RULES);
                    vac[0] = rule;
                    if (!book(connection, reject, vacRejected)) return false;
                    taken.addAll(changes);
                    return true;
                } catch (client.inventory.ItemStore.FullInventoryException full) {
                    connection.rollback();
                    return false;
                } catch (java.sql.SQLException | RuntimeException failure) {
                    vac[0] = null;
                    connection.rollback();
                    throw failure;
                }
            }
        });
        AutobanManager.Evidence evidence = vac[0] != null && (result == MapleMap.Pickup.TAKEN || vacRejected[0])
                ? vacEvidence(vac[0], player, picked[0], pickupPosition, characterPosition, positionAge, vacRejected[0]) : null;
        if (result == MapleMap.Pickup.TAKEN) {
            if (equipmentSlot[0] > 0) {
                player.reloadRecord();
                s.getSend().packet(InventoryPackets.equipmentAdded(equipmentSlot[0], picked[0].itemId), "local_pickup_equipment");
                s.getSend().packet(StatPackets.itemGained(picked[0].itemId, 1), "local_pickup_item_notice");
            } else if (meso[0] >= 0) {
                s.getSend().packet(StatPackets.meso(meso[0], true), "local_pickup_meso");
                s.getSend().packet(StatPackets.mesoGained(picked[0].quantity), "local_pickup_meso_notice");
            } else {
                server.MapleInventoryManipulator.announceChanges(c, taken);
                s.getSend().packet(StatPackets.itemGained(picked[0].itemId, picked[0].quantity), "local_pickup_item_notice");
            }
            return new Result(true, evidence);
        }
        s.getSend().packet(InventoryPackets.acknowledgeAction(), "local_pickup_rejected");
        return new Result(false, evidence);
    }

    /**
     * Commits the pickup's transaction, or rolls it back when item vac rejects it (the inventory work ran only to
     * know that the pickup would otherwise have succeeded).
     */
    private static boolean book(java.sql.Connection connection, boolean reject, boolean[] rejected) throws java.sql.SQLException {
        if (reject) {
            connection.rollback();
            rejected[0] = true;
            return false;
        }
        connection.commit();
        return true;
    }
}
