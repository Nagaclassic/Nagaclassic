package server;

import client.CashShopStore;
import client.CharacterStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.PacketSender;
import net.SendOpcode;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.data.output.PacketWriter;
import tools.packets.CashShopPackets;
import tools.packets.InventoryPackets;

public final class CashCrates {

    static final int SHOP_OPEN = 0x40;
    private static final int MAX_OPEN = 5;
    private static final int ITEM_REJECTED = 0x3f, INVENTORY_FULL = 0x1a;
    private static final Logger LOG = Logger.getLogger(CashCrates.class.getName());

    private CashCrates() {
    }

    public static void openFromInventory(CharacterStore.Stored character, int itemId, int firstSlot,
            SeekableLittleEndianAccessor reader, PacketSender sender) throws Exception {
        open(character, itemId, firstSlot, false, false, reader, sender);
    }

    static void openFromShop(CharacterStore.Stored character, SeekableLittleEndianAccessor reader,
            PacketSender sender) throws Exception {
        if (reader.available() < 5) {
            sender.packet(failure(true, ITEM_REJECTED, 0), "local_cash_crate_rejected");
            return;
        }
        int mode = reader.readByte() & 255;
        int itemId = reader.readInt();
        if (mode > 1) {
            sender.packet(failure(true, ITEM_REJECTED, itemId), "local_cash_crate_rejected");
            return;
        }
        open(character, itemId, 0, true, mode == 1, reader, sender);
    }

    private static void open(CharacterStore.Stored character, int itemId, int firstSlot, boolean shop, boolean lockerMode,
            SeekableLittleEndianAccessor reader, PacketSender sender) throws Exception {
        CashShopStore.CrateReward result;
        try {
            if (!CashCrateFactory.isCrate(itemId)) {
                throw new IllegalArgumentException("Unknown cash crate");
            }
            List<CashShopStore.CrateUse> uses = readUses(reader, firstSlot, shop, lockerMode);
            List<Integer> rewards = new ArrayList<>(MAX_OPEN);
            for (CashShopStore.CrateUse use : uses) {
                for (int index = 0; index < use.quantity; index++) {
                    rewards.add(CashCrateFactory.roll(itemId).itemId);
                }
            }
            result = CashShopStore.openCrate(character, itemId, uses, rewards, lockerMode);
        } catch (CashShopStore.Rejected rejection) {
            int reason = rejection.reason == CashShopStore.Rejection.FULL ? INVENTORY_FULL : ITEM_REJECTED;
            sender.packet(failure(shop, reason, itemId), "local_cash_crate_rejected");
            return;
        } catch (IllegalArgumentException invalid) {
            sender.packet(failure(shop, ITEM_REJECTED, itemId), "local_cash_crate_rejected");
            return;
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Cash crate transaction could not be completed", failure);
            sender.packet(failure(shop, ITEM_REJECTED, itemId), "local_cash_crate_rejected");
            return;
        }

        if (!lockerMode) {
            for (CashShopStore.BagItem source : result.sources) {
                sender.packet(InventoryPackets.quantityChanged(source), "local_cash_crate_consumed");
            }
        }
        for (CashShopStore.BagItem reward : result.rewards) {
            sender.packet(InventoryPackets.cashItemAdded(reward), "local_cash_crate_reward");
        }
        sender.packet(success(shop, lockerMode, itemId, result.rewards), "local_cash_crate_result");
        if (lockerMode) {
            sender.packet(CashShopPackets.showCashInventory(CashShopStore.locker(character.accountId)), "local_cash_crate_locker");
        }
    }

    // MSCW 3.0.0: 0x142C3FE93 (shop), 0x142C3FF72 (field).
    static List<CashShopStore.CrateUse> readUses(SeekableLittleEndianAccessor reader, int firstSlot, boolean shop, boolean lockerMode) {
        if (reader.available() < 4) {
            throw new IllegalArgumentException("Missing crate count");
        }
        int count = reader.readInt();
        if (count < 1 || count > MAX_OPEN || reader.available() != count * 16L + (shop ? 1 : 0)) {
            throw new IllegalArgumentException("Invalid crate list length");
        }
        List<CashShopStore.CrateUse> uses = new ArrayList<>(count);
        int total = 0;
        for (int index = 0; index < count; index++) {
            long id = reader.readLong();
            int slot = reader.readInt();
            int quantity = reader.readInt();
            if (id <= 0 || quantity < 1 || quantity > MAX_OPEN || total + quantity > MAX_OPEN
                    || (lockerMode ? slot != 0 : slot < 1 || slot > CashShopStore.CASH_BAG_CAPACITY)
                    || (!shop && index == 0 && slot != firstSlot)) {
                throw new IllegalArgumentException("Invalid crate source");
            }
            total += quantity;
            uses.add(new CashShopStore.CrateUse(id, slot, quantity));
        }
        if (shop) {
            reader.readByte();
        }
        return uses;
    }

    // The DWORD following each typed item is a display attribute. Zero uses the ordinary reward display.
    static byte[] success(boolean shop, boolean lockerMode, int itemId, List<CashShopStore.BagItem> rewards) throws IOException {
        PacketWriter writer = new PacketWriter().opcode(SendOpcode.CASH_ITEM_USE_RESULT)
                .u8(shop ? 1 : 0).u8(lockerMode ? 1 : 0).u32(itemId).u32(rewards.size());
        for (CashShopStore.BagItem reward : rewards) {
            CashShopPackets.addCashItemInformation(writer, reward.item);
            writer.u32(0);
        }
        return writer.bytes();
    }

    private static byte[] failure(boolean shop, int reason, int itemId) {
        return new PacketWriter().opcode(SendOpcode.CASH_ITEM_USE_FAILED)
                .u8(shop ? 1 : 0).u8(reason).u32(itemId).u32(0).bytes();
    }
}
