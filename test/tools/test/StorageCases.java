// Credits: NagasakiGG
package tools.test;

import client.inventory.MapleInventoryType;
import client.inventory.StorageStore;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.Callable;
import server.MapleStorage;
import tools.packets.StoragePackets;

/** Storage window packets and the meso limits; the layouts are proven in analysis/storage/README.md. */
final class StorageCases {

    private StorageCases() {
    }

    static void all(Map<String, Callable<byte[]>> c) {
        c.put("storage.open", () -> WzCases.withFixtures(() -> StoragePackets.open(105, storage())));
        c.put("storage.open.empty", () -> StoragePackets.open(105, new StorageStore.Stored(1L, 4, 0L)));
        c.put("storage.stored", () -> StoragePackets.stored(storage(), MapleInventoryType.USE));
        c.put("storage.takenOut.equip", () -> WzCases.withFixtures(() -> StoragePackets.takenOut(storage(), MapleInventoryType.EQUIP)));
        c.put("storage.takenOut.lastItem", () -> StoragePackets.takenOut(storage(), MapleInventoryType.SETUP));
        c.put("storage.arranged", () -> WzCases.withFixtures(() -> StoragePackets.arranged(storage())));
        c.put("storage.meso", () -> StoragePackets.meso(storage()));
        c.put("storage.full", () -> StoragePackets.error(StoragePackets.STORAGE_FULL));
        c.put("storage.mesoTransfer", StorageCases::mesoTransfer);
    }

    private static StorageStore.Stored storage() {
        StorageStore.Stored storage = new StorageStore.Stored(1L, 4, 1234567L);
        storage.items.add(new StorageStore.StoredItem(11L, MapleInventoryType.EQUIP, 1040002, 1, 0));
        storage.items.add(new StorageStore.StoredItem(12L, MapleInventoryType.USE, 2000000, 50, 0));
        storage.items.add(new StorageStore.StoredItem(13L, MapleInventoryType.USE, 2070000, 0, 0));
        storage.items.add(new StorageStore.StoredItem(14L, MapleInventoryType.ETC, 4000000, 7, 0));
        return storage;
    }

    /** Requested (positive takes out), carried, stored: the mesos the character gains. */
    private static byte[] mesoTransfer() {
        long max = Integer.MAX_VALUE;
        long[][] cases = { { 100, 0, 100 }, { 101, 0, 100 }, { -100, 100, 0 }, { -101, 100, 0 }, { 500, max - 100, 500 }, { -500, 500, max - 100 },
                { 500, max, 500 }, { 0, 5, 5 }, { Long.MIN_VALUE, 5, 5 }, { Long.MAX_VALUE, 5, 5 } };
        StringBuilder out = new StringBuilder();
        for (long[] row : cases) {
            out.append(row[0]).append(' ').append(row[1]).append(' ').append(row[2]).append(" = ").append(MapleStorage.mesoTransfer(row[0], row[1], row[2])).append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }
}
