// Credits: NagasakiGG
package server;

import constants.ItemConstants;
import client.CharacterStore;
import client.MesoStore;
import client.MapleClient;
import client.inventory.ClassicEquipment;
import client.inventory.InventoryStore;
import client.inventory.ItemStore;
import client.inventory.MapleInventoryType;
import client.inventory.StorageStore;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import provider.MapleData;
import provider.MapleDataProviderFactory;
import provider.MapleDataTool;
import tools.DatabaseConnection;
import tools.packets.InventoryPackets;
import tools.packets.StatPackets;
import tools.packets.StoragePackets;

/**
 * The storage window a client has open at a storage keeper (MoopleDEV MapleStorage). Each operation is one
 * transaction over character and storage; the packets follow the commit. The client waits for an answer to every
 * request (dialog latch +334), so refused and failed requests are answered too.
 */
public final class MapleStorage {

    private static final Logger LOG = Logger.getLogger(MapleStorage.class.getName());

    private final MapleClient c;
    private final int npcId;
    private final int storeFee;

    private MapleStorage(MapleClient c, int npcId, int storeFee) {
        this.c = c;
        this.npcId = npcId;
        this.storeFee = storeFee;
    }

    /** A request the client is told about with a StoragePackets result; nothing was changed. */
    private static final class Refused extends Exception {

        final int result;

        Refused(int result) {
            super("Storage result " + result, null, false, false);
            this.result = result;
        }
    }

    @FunctionalInterface
    private interface Operation {

        /** Changes the database and returns the packets to send after the commit. */
        Answer run(Connection connection, CharacterStore.Stored chr, StorageStore.Stored storage) throws Exception;
    }

    private static final class Answer {

        byte[] inventory;
        long meso = -1;
        byte[] storage;
    }

    /** MoopleDEV sendStorage: opens the storage of the account at an NPC on the player's map. */
    public static void sendStorage(MapleClient c, int npcId) throws Exception {
        if (!c.getGameSession().inField() || !c.getGameSession().npcOnMap(npcId)) {
            throw new IllegalArgumentException("Storage keeper is not on the map: " + npcId);
        }
        int fee = storeFee(npcId, c.getPlayer().getRecord().accountId);
        MapleStorage window = new MapleStorage(c, npcId, fee);
        byte[] packet = window.transaction((connection, chr, storage) -> {
            Answer answer = new Answer();
            answer.storage = StoragePackets.open(npcId, storage);
            return answer;
        }).storage;
        c.setStorage(window);
        c.announce(packet, "local_storage_open");
    }

    /** Npc.wz info/trunkPut with active citizenshipTown discount (5% * grade, 18.11 0x14214D310 -> 0x140327F40); taking out is free. */
    private static int storeFee(int npcId, long accountId) throws Exception {
        MapleData info = MapleDataTool.child(MapleDataProviderFactory.getImage("Npc.wz", String.format(java.util.Locale.ROOT, "%07d.img", npcId)), "info");
        if (info == null) {
            return 0;
        }
        int baseFee = Math.max(0, MapleDataTool.getValueInt(info, "trunkPut", 0));
        int npcTown = MapleDataTool.getValueInt(info, "citizenshipTown", 0);
        if (baseFee <= 0 || !server.quest.Citizenship.isValidTown(npcTown)) {
            return baseFee;
        }
        return server.quest.Citizenship.discountedStorageFee(server.quest.Citizenship.loadAccount(accountId), npcTown, baseFee);
    }

    public int getNpcId() {
        return npcId;
    }

    /** MoopleDEV store: a piece of equipment, a quantity of a stack, or a whole stack of throwing stars. */
    public void store(int slot, int itemId, int quantity) throws IOException {
        answer("store", (connection, chr, storage) -> {
            Answer answer = new Answer();
            // Locks the character row, as every inventory change does first.
            answer.meso = MesoStore.gainMeso(connection, chr.id, -storeFee);
            if (answer.meso < 0) {
                throw new Refused(StoragePackets.CANNOT_PAY_FEE);
            }
            if (storage.items.size() >= storage.slots) {
                throw new Refused(StoragePackets.STORAGE_FULL);
            }
            if (!storable(itemId)) {
                throw new Refused(StoragePackets.FAILED);
            }
            MapleInventoryType type = ItemConstants.isEquip(itemId) ? MapleInventoryType.EQUIP : ItemStore.typeOf(itemId);
            ItemStore.Change change;
            if (type == MapleInventoryType.EQUIP) {
                InventoryStore.Equipment piece = bagEquipment(connection, chr.id, slot, itemId);
                if ((InventoryStore.flags(connection, chr.id).getOrDefault(slot, 0) & ClassicEquipment.FLAG_EQUIP_BOUND) != 0) {
                    throw new Refused(StoragePackets.FAILED);
                }
                StorageStore.put(connection, storage, chr.id, piece.id);
                change = ItemStore.Change.removed(type, slot, itemId);
            } else {
                ItemStore.Stack stack = MapleInventoryManipulator.RULES.reserved(connection, chr.id, type, slot) ? null
                        : ItemStore.stackAt(connection, chr.id, type, slot);
                if (stack == null || stack.itemId != itemId) {
                    throw new Refused(StoragePackets.FAILED);
                }
                if (ItemConstants.isThrowingStar(itemId) || quantity == stack.quantity) {
                    StorageStore.put(connection, storage, chr.id, stack.id);
                    change = ItemStore.Change.removed(type, slot, itemId);
                } else {
                    change = quantity < 1 ? null : ItemStore.removeFromSlot(connection, chr.id, type, slot, itemId, quantity);
                    if (change == null) {
                        throw new Refused(StoragePackets.FAILED);
                    }
                    StorageStore.putNew(connection, storage, chr.accountId, type, itemId, quantity);
                }
            }
            answer.inventory = InventoryPackets.changes(Collections.singletonList(change), true);
            answer.storage = StoragePackets.stored(StorageStore.load(connection, chr.accountId, chr.id), type);
            return answer;
        });
    }

    /** MoopleDEV takeOut: index counts within the tab, as the client lists it. */
    public void takeOut(int typeId, int index, int quantity) throws IOException {
        answer("take out", (connection, chr, storage) -> {
            MapleInventoryType type = MapleInventoryType.getByType((byte) typeId);
            List<StorageStore.StoredItem> items = type == null ? Collections.<StorageStore.StoredItem>emptyList() : storage.items(type);
            if (index >= items.size()) {
                throw new Refused(StoragePackets.FAILED);
            }
            StorageStore.StoredItem item = items.get(index);
            if (flag(item.itemId, "only") && owns(connection, chr.id, item.itemId)) {
                throw new Refused(StoragePackets.ONE_OF_A_KIND);
            }
            Answer answer = new Answer();
            if (type == MapleInventoryType.EQUIP) {
                int slot = InventoryStore.firstFreeBag(InventoryStore.equipment(connection, chr.id, true));
                requireSlot(slot);
                StorageStore.take(connection, item, chr.id, slot);
                answer.inventory = InventoryPackets.equipmentAdded(slot, item.itemId, item.flag);
            } else if (ItemConstants.isThrowingStar(item.itemId)) {
                int slot = freeSlot(connection, chr.id, type);
                requireSlot(slot);
                StorageStore.take(connection, item, chr.id, slot);
                answer.inventory = InventoryPackets.changes(Collections.singletonList(ItemStore.Change.added(type, slot, item.itemId, item.quantity)), true);
            } else {
                if (quantity < 1 || quantity > item.quantity) {
                    throw new Refused(StoragePackets.FAILED);
                }
                StorageStore.reduce(connection, item, quantity);
                try {
                    answer.inventory = InventoryPackets.changes(
                            ItemStore.add(connection, chr.accountId, chr.id, item.itemId, quantity, MapleInventoryManipulator.RULES), true);
                } catch (ItemStore.FullInventoryException full) {
                    throw new Refused(StoragePackets.INVENTORY_FULL);
                }
            }
            answer.storage = StoragePackets.takenOut(StorageStore.load(connection, chr.accountId, chr.id), type);
            return answer;
        });
    }

    /** The Arrange button. */
    public void arrange() throws IOException {
        answer("arrange", (connection, chr, storage) -> {
            StorageStore.arrange(connection, storage);
            Answer answer = new Answer();
            answer.storage = StoragePackets.arranged(storage);
            return answer;
        });
    }

    /** MoopleDEV meso: positive takes out, negative stores; the amount is limited to what the other side can hold. */
    public void meso(long requested) throws IOException {
        answer("meso", (connection, chr, storage) -> {
            long carried = MesoStore.meso(connection, chr.id);
            long gain = mesoTransfer(requested, carried, storage.meso);
            if (gain == 0) {
                throw new Refused(StoragePackets.NOT_ENOUGH_MESOS);
            }
            Answer answer = new Answer();
            answer.meso = MesoStore.gainMeso(connection, chr.id, gain);
            if (answer.meso < 0) {
                throw new Refused(StoragePackets.NOT_ENOUGH_MESOS);
            }
            StorageStore.setMeso(connection, storage, storage.meso - gain);
            answer.storage = StoragePackets.meso(StorageStore.load(connection, chr.accountId, chr.id));
            return answer;
        });
    }

    /** The mesos the character gains (negative: stores) for a request; 0 when it is not possible. */
    public static long mesoTransfer(long requested, long carried, long stored) {
        if (requested > 0 && requested <= stored) {
            return Math.max(0, Math.min(requested, MesoStore.MAX_MESO - carried));
        }
        if (requested < 0 && requested >= -carried) {
            return -Math.max(0, Math.min(-requested, MesoStore.MAX_MESO - stored));
        }
        return 0;
    }

    /** Runs one window operation and always answers it. */
    private void answer(String name, Operation operation) throws IOException {
        Answer answer;
        try {
            answer = transaction(operation);
        } catch (Refused refused) {
            c.announce(StoragePackets.error(refused.result), "local_storage_refused");
            return;
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Storage " + name + " could not be completed", failure);
            c.announce(StoragePackets.error(StoragePackets.FAILED), "local_storage_failed");
            return;
        }
        if (answer.inventory != null) {
            c.getPlayer().invalidateInventory();
            c.announce(answer.inventory, "local_storage_inventory");
        }
        if (answer.meso >= 0) {
            c.announce(StatPackets.meso(answer.meso, false), "local_storage_meso");
        }
        c.announce(answer.storage, "local_storage_changed");
    }

    private Answer transaction(Operation operation) throws Exception {
        CharacterStore.Stored chr = c.getPlayer().getRecord();
        return DatabaseConnection.inTransaction(connection -> {
            // Character before storage: the lock order of all inventory changes.
            if (MesoStore.gainMeso(connection, chr.id, 0) < 0) {
                throw new SQLException("Invalid stored mesos");
            }
            return operation.run(connection, chr, StorageStore.load(connection, chr.accountId, chr.id));
        });
    }

    private static InventoryStore.Equipment bagEquipment(Connection connection, long characterId, int slot, int itemId) throws Exception {
        for (InventoryStore.Equipment piece : InventoryStore.equipment(connection, characterId, true)) {
            if (slot > 0 && piece.position() == slot && piece.itemId == itemId) {
                return piece;
            }
        }
        throw new Refused(StoragePackets.FAILED);
    }

    private static int freeSlot(Connection connection, long characterId, MapleInventoryType type) throws SQLException {
        boolean[] occupied = new boolean[ItemStore.CAPACITY + 1];
        for (ItemStore.Stack stack : ItemStore.stacks(connection, characterId, true)) {
            if (stack.type == type) {
                occupied[stack.slot] = true;
            }
        }
        for (int slot = 1; slot <= ItemStore.CAPACITY; slot++) {
            if (!occupied[slot] && !MapleInventoryManipulator.RULES.reserved(connection, characterId, type, slot)) {
                return slot;
            }
        }
        return 0;
    }

    private static void requireSlot(int slot) throws Refused {
        if (slot == 0) {
            throw new Refused(StoragePackets.INVENTORY_FULL);
        }
    }

    private static boolean owns(Connection connection, long characterId, int itemId) throws SQLException {
        if (!ItemConstants.isEquip(itemId)) {
            return ItemStore.count(connection, characterId, itemId) > 0;
        }
        for (InventoryStore.Equipment piece : InventoryStore.equipment(connection, characterId, true)) {
            if (piece.itemId == itemId) {
                return true;
            }
        }
        return false;
    }

    /** Untradeable and quest items stay with their character, unless the account may share them. */
    private static boolean storable(int itemId) throws IOException {
        if (!ItemConstants.isEquip(itemId) && ItemStore.typeOf(itemId) == null) {
            return false;
        }
        return flag(itemId, "accountSharable") || (!flag(itemId, "tradeBlock") && !flag(itemId, "quest"));
    }

    private static boolean flag(int itemId, String name) throws IOException {
        if (ItemConstants.isEquip(itemId)) {
            return ClassicEquipment.hasInfoFlag(itemId, name);
        }
        MapleData item = MapleItemInformationProvider.getInstance().getItemData(itemId);
        MapleData info = item == null ? null : MapleDataTool.child(item, "info");
        return info != null && MapleDataTool.getValueInt(info, name, 0) != 0;
    }
}
