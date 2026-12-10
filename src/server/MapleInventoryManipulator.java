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
package server;

import constants.ItemConstants;
import client.CashShopStore;
import client.CharacterStore;
import client.MapleClient;
import client.inventory.ClassicEquipment;
import client.inventory.InventoryStore;
import client.inventory.ItemStore;
import client.inventory.MapleInventoryType;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.server.channel.ClassicGameSession;
import server.quest.ClassicRoger;
import tools.DatabaseConnection;
import tools.packets.InventoryPackets;

/**
 * Inventory changes requested by the client. NagaClassic: each change is one database transaction in
 * InventoryStore or CashShopStore, as before; MoopleDEV changes memory first and saves later.
 */
public final class MapleInventoryManipulator {

    // Same logger name as before the move, so existing log filters keep matching.
    private static final Logger LOG = Logger.getLogger(ClassicGameSession.class.getName());

    private MapleInventoryManipulator() {
    }

    /** slotMax from Item.wz; USE slot 1 stays free while Roger's tutorial apple occupies it. */
    public static final ItemStore.Rules RULES = new ItemStore.Rules() {
        @Override
        public int slotMax(int itemId) throws SQLException {
            try {
                return MapleItemInformationProvider.getInstance().getSlotMax(itemId);
            } catch (IOException failure) {
                throw new SQLException("Cannot read slotMax of item " + itemId, failure);
            }
        }

        @Override
        public boolean reserved(Connection connection, long characterId, MapleInventoryType type, int slot) throws SQLException {
            return type == MapleInventoryType.USE && slot == ClassicRoger.SLOT
                    && ClassicRoger.state(connection, characterId) == ClassicRoger.State.HAS_APPLE;
        }
    };

    /**
     * MoopleDEV addById for USE, SETUP and ETC items and for one piece of ordinary equipment (WZ base stats): one
     * transaction, then the INVENTORY_CHANGED packet. Returns false and changes nothing when the items do not fit.
     */
    public static boolean addById(MapleClient c, int itemId, short quantity) throws Exception {
        if (ItemConstants.isEquip(itemId) && quantity != 1) {
            throw new IllegalArgumentException("Equipment is added one piece at a time");
        }
        CharacterStore.Stored character = c.getPlayer().getRecord();
        List<ItemStore.Change> changes;
        try {
            changes = DatabaseConnection.inTransaction(connection -> add(connection, character, itemId, quantity));
        } catch (ItemStore.FullInventoryException full) {
            return false;
        }
        c.getPlayer().invalidateInventory();
        c.announce(InventoryPackets.changes(changes, true), "local_item_gain");
        return true;
    }

    /** Whether the bag of this store can hold the item: stackable items and ordinary equipment, no cash items. */
    public static boolean isOrdinary(int itemId) {
        return ItemConstants.isEquip(itemId) || ItemStore.typeOf(itemId) != null;
    }

    /**
     * Adds ordinary equipment (WZ base stats) or stackable items inside the caller's transaction.
     * Throws FullInventoryException when they do not fit; the caller rolls back.
     */
    public static List<ItemStore.Change> add(Connection connection, CharacterStore.Stored character, int itemId, int quantity) throws SQLException, IOException {
        if (!ItemConstants.isEquip(itemId)) {
            return ItemStore.add(connection, character.accountId, character.id, itemId, quantity, RULES);
        }
        int bodyPart = ClassicEquipment.slotFor(itemId);
        // Refuses equipment the client could not read before anything is written.
        ClassicEquipment.encode(bodyPart, itemId);
        List<ItemStore.Change> changes = new ArrayList<>();
        for (int i = 0; i < quantity; i++) {
            int slot = InventoryStore.firstFreeBag(InventoryStore.equipment(connection, character.id, true));
            if (slot == 0) {
                throw new ItemStore.FullInventoryException(MapleInventoryType.EQUIP);
            }
            InventoryStore.insertEquipment(connection, character.accountId, character.id, slot, itemId, bodyPart);
            changes.add(ItemStore.Change.added(MapleInventoryType.EQUIP, slot, itemId, 1));
        }
        return changes;
    }

    /** Takes ordinary equipment out of the bag or stackable items inside the caller's transaction; null when there are fewer. */
    public static List<ItemStore.Change> remove(Connection connection, long characterId, int itemId, int quantity) throws SQLException {
        return ItemConstants.isEquip(itemId) ? removeEquipment(connection, characterId, itemId, quantity) : ItemStore.remove(connection, characterId, itemId, quantity);
    }

    /** MoopleDEV countById over the bag and, for equipment, the worn pieces too. */
    public static int count(Connection connection, long characterId, int itemId) throws SQLException {
        if (!ItemConstants.isEquip(itemId)) {
            return ItemStore.count(connection, characterId, itemId);
        }
        int count = 0;
        for (InventoryStore.Equipment piece : InventoryStore.equipment(connection, characterId, false)) {
            if (piece.itemId == itemId) {
                count++;
            }
        }
        return count;
    }

    /** Takes pieces of equipment out of the bag, lowest slot first, never worn ones; null when there are fewer. */
    private static List<ItemStore.Change> removeEquipment(Connection connection, long characterId, int itemId, int quantity) throws SQLException {
        List<ItemStore.Change> changes = new ArrayList<>();
        for (InventoryStore.Equipment piece : InventoryStore.equipment(connection, characterId, true)) {
            if (changes.size() < quantity && piece.itemId == itemId && piece.position() > 0) {
                InventoryStore.deleteEquipment(connection, characterId, piece.id);
                changes.add(ItemStore.Change.removed(MapleInventoryType.EQUIP, piece.position(), itemId));
            }
        }
        return changes.size() == quantity ? changes : null;
    }

    /** MoopleDEV removeById: false, with nothing removed, when the character has fewer than quantity in the bag. */
    public static boolean removeById(MapleClient c, int itemId, int quantity) throws Exception {
        CharacterStore.Stored character = c.getPlayer().getRecord();
        List<ItemStore.Change> changes = DatabaseConnection.inOptionalTransaction(connection -> remove(connection, character.id, itemId, quantity));
        if (changes == null) {
            return false;
        }
        c.getPlayer().invalidateInventory();
        c.announce(InventoryPackets.changes(changes, true), "local_item_loss");
        return true;
    }

    /** One line of an exchange: count is negative for an item that is taken; days limits a cash item, 0 is permanent. */
    public static final class Exchange {

        final int itemId, count, days;

        public Exchange(int itemId, int count, int days) {
            this.itemId = itemId;
            this.count = count;
            this.days = days;
        }
    }

    /**
     * Takes and gives several items in one transaction: all of them or none. Items are taken first, so their slots count as
     * free. Stackable items and cash items or pets only. With commit false it only tells whether the exchange is possible.
     */
    public static boolean exchange(MapleClient c, List<Exchange> entries, boolean commit) throws Exception {
        CharacterStore.Stored character = c.getPlayer().getRecord();
        long now = System.currentTimeMillis();
        List<ItemStore.Change> changes = new ArrayList<>();
        List<CashShopStore.BagItem> cash = new ArrayList<>();
        try {
            boolean ok = DatabaseConnection.inTransaction(connection -> {
                boolean possible = true;
                for (Exchange entry : entries) {
                    if (entry.count < 0 && possible) {
                        List<ItemStore.Change> taken = ItemStore.remove(connection, character.id, entry.itemId, -entry.count);
                        possible = taken != null;
                        if (possible) changes.addAll(taken);
                    }
                }
                for (Exchange entry : entries) {
                    if (entry.count <= 0 || !possible) continue;
                    if (ItemConstants.isCash(entry.itemId)) {
                        cash.add(CashShopStore.grantToBag(connection, character.accountId, character.id, entry.itemId, entry.count,
                                entry.days == 0 ? 0 : now + entry.days * 86_400_000L, CashShop.petLifetime(entry.itemId, now), now));
                    } else {
                        changes.addAll(ItemStore.add(connection, character.accountId, character.id, entry.itemId, entry.count, RULES));
                    }
                }
                if (!possible || !commit) {
                    connection.rollback();
                    return possible;
                }
                return true;
            });
            if (!ok || !commit) {
                return ok;
            }
        } catch (ItemStore.FullInventoryException | CashShopStore.Rejected full) {
            return false;
        }
        announceChanges(c, changes);
        for (CashShopStore.BagItem item : cash) {
            c.getPlayer().invalidateInventory();
            c.announce(InventoryPackets.cashItemAdded(item), "local_item_gain");
        }
        for (Exchange entry : entries) {
            c.announce(tools.packets.StatPackets.itemGained(entry.itemId, entry.count), "local_item_notice");
        }
        return true;
    }

    /** INVENTORY_CHANGED for item changes that a quest, craft or pickup committed; the inventory is reloaded on use. */
    public static void announceChanges(MapleClient c, List<ItemStore.Change> changes) throws IOException {
        if (!changes.isEmpty()) {
            c.getPlayer().invalidateInventory();
            c.announce(InventoryPackets.changes(changes, true), "local_item_change");
        }
    }

    /** MoopleDEV checkSpace. */
    public static boolean checkSpace(MapleClient c, int itemId, int quantity) throws Exception {
        if (quantity <= 0) {
            return false;
        }
        long characterId = c.getPlayer().getRecord().id;
        try (Connection connection = DatabaseConnection.getConnection()) {
            if (ItemConstants.isEquip(itemId)) {
                int free = 0;
                boolean[] occupied = new boolean[25];
                for (InventoryStore.Equipment piece : InventoryStore.equipment(connection, characterId, false)) {
                    if (piece.position() > 0 && piece.position() <= 24) {
                        occupied[piece.position()] = true;
                    }
                }
                for (int slot = 1; slot <= 24; slot++) {
                    if (!occupied[slot]) free++;
                }
                return free >= quantity;
            }
            return ItemStore.fits(connection, characterId, itemId, quantity, RULES);
        }
    }

    /**
     * Moves, equips or unequips one piece of equipment. Ordinary equipment (EQUIP) and cash
     * equipment (CASH_EQUIP) each move in one transaction that also covers equip and unequip, so
     * there are no separate equip/unequip methods as in MoopleDEV. Always answers the client, also
     * on rejection, because the client waits for the reply before accepting more inventory input.
     */
    public static void move(MapleClient c, MapleInventoryType type, short src, short dst) throws IOException {
        CharacterStore.Stored character = c.getPlayer().getRecord();
        boolean moved = false;
        // Newly bound worn equipment: item ID and its full stored flag byte after binding.
        int boundItem = 0, boundFlag = 0;
        try {
            if (type == MapleInventoryType.EQUIP) {
                int[] bound = DatabaseConnection.inTransaction(connection -> {
                    boolean ok = InventoryStore.moveEquipment(connection, character.accountId, character.id, src, dst);
                    int item = 0, flag = 0;
                    if (ok && dst < 0 && InventoryStore.bindWorn(connection, character.id, -dst)) {
                        Integer worn = InventoryStore.equipped(connection, character.id).get((int) -dst);
                        item = worn == null ? 0 : worn;
                        flag = InventoryStore.wornFlag(connection, character.id, -dst);
                    }
                    return new int[] { ok ? 1 : 0, item, flag };
                });
                moved = bound[0] == 1;
                boundItem = bound[1];
                boundFlag = bound[2];
            } else {
                CashShopStore.moveEquipment(character, src, dst);
                moved = true;
            }
        } catch (CashShopStore.Rejected denied) {
            // Release the inventory input latch even for a rejected move.
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Equipment movement could not be completed", failure);
            moved = false;
            boundItem = 0;
        }
        if (moved) {
            c.getPlayer().invalidateInventory();
            c.announce(InventoryPackets.equipmentMoved(type.getType(), src, dst), "local_equipment_moved");
            if (boundItem != 0 && boundFlag >= 0) {
                // Equip trade block: the worn item is updated in place (INVENTORY_CHANGED operation 5) with its
                // whole stored flag byte, so no other flag is lost.
                try {
                    c.announce(InventoryPackets.equipmentUpdated(-dst, boundItem, boundFlag), "local_equipment_bound");
                } catch (Exception failure) {
                    LOG.log(Level.WARNING, "Bound equipment could not be sent", failure);
                }
            }
        } else {
            c.announce(InventoryPackets.acknowledgeAction(), "local_equipment_move_rejected");
        }
    }

    /**
     * MoopleDEV move for a USE, SETUP or ETC stack: merge, move or swap inside the tab.
     * Rejections are answered too (empty INVENTORY_CHANGED), because the client keeps its request
     * latch (CWvsContext+2290, checked by the ITEM_MOVE sender 2CDB090) until a reply arrives.
     */
    public static void moveStack(MapleClient c, MapleInventoryType type, short src, short dst) throws IOException {
        CharacterStore.Stored character = c.getPlayer().getRecord();
        List<ItemStore.Change> changes = null;
        try {
            changes = DatabaseConnection.inOptionalTransaction(
                    connection -> ItemStore.moveStack(connection, character.id, type, src, dst, RULES));
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Item movement could not be completed", failure);
        }
        if (changes == null) {
            c.announce(InventoryPackets.acknowledgeAction(), "local_item_move_rejected");
            return;
        }
        c.getPlayer().invalidateInventory();
        c.announce(InventoryPackets.changes(changes, true), "local_item_moved");
    }

    /**
     * MoopleDEV drop for one piece of ordinary equipment, worn or in the bag. Bound equipment and drop-restricted items
     * disappear; anything else falls on the field, free for all. Every refusal is answered, as in moveStack.
     */
    public static void dropEquipment(MapleClient c, short src) throws IOException {
        CharacterStore.Stored character = c.getPlayer().getRecord();
        int itemId = 0;
        boolean bound = false;
        try {
            int[] dropped = DatabaseConnection.inTransaction(connection -> {
                int id = 0, isBound = 0;
                for (InventoryStore.Equipment piece : InventoryStore.equipment(connection, character.id, true)) {
                    if (piece.position() == src) {
                        isBound = (InventoryStore.flags(connection, character.id).getOrDefault((int) src, 0) & ClassicEquipment.FLAG_EQUIP_BOUND) != 0 ? 1 : 0;
                        InventoryStore.deleteEquipment(connection, character.id, piece.id);
                        id = piece.itemId;
                    }
                }
                return new int[] { id, isBound };
            });
            itemId = dropped[0];
            bound = dropped[1] == 1;
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Equipment drop could not be completed", failure);
        }
        if (itemId == 0) {
            c.announce(InventoryPackets.acknowledgeAction(), "local_item_drop_rejected");
            return;
        }
        if (src < 0) {
            try {
                c.getPlayer().reloadRecord();
            } catch (Exception failure) {
                LOG.log(Level.WARNING, "Character could not be reloaded after an equipment drop", failure);
            }
        }
        c.getPlayer().invalidateInventory();
        c.announce(InventoryPackets.changes(java.util.Collections.singletonList(ItemStore.Change.removed(MapleInventoryType.EQUIP, src, itemId)), true), "local_item_dropped");
        server.maps.MapleMap map = c.getPlayer().getMap();
        if (!bound && !MapleItemInformationProvider.getInstance().isDropRestricted(itemId) && map != null) {
            map.spawnPlayerDrop(character.id, c.getPlayer().getObjectId(), itemId, 1, c.getPlayer().getPosition());
        }
    }

    /**
     * MoopleDEV drop (ITEM_MOVE with destination 0) for a USE, SETUP or ETC stack.
     * - The quantity leaves the slot.
     * - A drop-restricted item (info/tradeBlock or info/quest) disappears.
     * - Anything else falls on the field, free for all.
     * Rejections are answered as in moveStack.
     */
    public static void drop(MapleClient c, MapleInventoryType type, short src, short quantity) throws IOException {
        CharacterStore.Stored character = c.getPlayer().getRecord();
        ItemStore.Change change = null;
        int itemId = 0;
        try {
            change = DatabaseConnection.inOptionalTransaction(connection -> {
                ItemStore.Stack stack = quantity > 0 && !RULES.reserved(connection, character.id, type, src)
                        ? ItemStore.stackAt(connection, character.id, type, src) : null;
                if (stack != null && quantity <= stack.quantity) {
                    return ItemStore.removeFromSlot(connection, character.id, type, src, stack.itemId, quantity);
                }
                return null;
            });
            if (change != null) {
                itemId = change.itemId;
            }
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Item drop could not be completed", failure);
        }
        if (change == null) {
            c.announce(InventoryPackets.acknowledgeAction(), "local_item_drop_rejected");
            return;
        }
        c.getPlayer().invalidateInventory();
        c.announce(InventoryPackets.changes(java.util.Collections.singletonList(change), true), "local_item_dropped");
        boolean restricted = MapleItemInformationProvider.getInstance().isDropRestricted(itemId);
        server.maps.MapleMap map = c.getPlayer().getMap();
        if (!restricted && map != null) {
            map.spawnPlayerDrop(character.id, c.getPlayer().getObjectId(), itemId, quantity, c.getPlayer().getPosition());
        }
    }

    /** Removes all owned stackable copies of itemId (used at PQ start/exit to clear passes/coupons/seeds). */
    public static int removeAll(MapleClient c, int itemId) throws Exception {
        int owned = c.getPlayer().getItemQuantity(itemId, false);
        if (owned > 0 && removeById(c, itemId, owned)) {
            return owned;
        }
        return 0;
    }
}
