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

import client.CharacterStore;
import client.GameRuntimeStore;
import client.MapleClient;
import client.inventory.ClassicEquipment;
import client.inventory.InventoryStore;
import client.inventory.ItemStore;
import client.inventory.MapleInventoryType;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import tools.DatabaseConnection;
import tools.packets.InventoryPackets;
import tools.packets.ShopPackets;
import tools.packets.StatPackets;

/**
 * Classic NPC shop (MoopleDEV MapleShop adapted to NagaClassic's transactional inventory stores).
 */
public final class MapleShop {

    private static final Logger LOG = Logger.getLogger(MapleShop.class.getName());

    private final int shopId;
    private final int npcId;
    private final List<MapleShopItem> items;

    public MapleShop(int shopId, int npcId, List<MapleShopItem> items) {
        this.shopId = shopId;
        this.npcId = npcId;
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
    }

    public int getShopId() {
        return shopId;
    }

    public int getNpcId() {
        return npcId;
    }

    public List<MapleShopItem> getItems() {
        return items;
    }

    public void sendShop(MapleClient c) throws IOException {
        c.setShop(this);
        c.announce(ShopPackets.openShop(npcId, items, MapleItemInformationProvider.getInstance()), "local_shop_open");
    }

    /** Buys quantity of the item at slotIndex if it matches itemId and fits in inventory/mesos. */
    public void buy(MapleClient c, int slotIndex, int itemId, int quantity) throws IOException {
        if (slotIndex < 0 || slotIndex >= items.size() || quantity < 1) {
            c.announce(ShopPackets.confirm(ShopPackets.ERROR), "local_shop_bad_slot");
            return;
        }
        MapleShopItem entry = items.get(slotIndex);
        if (entry.itemId != itemId) {
            c.announce(ShopPackets.confirm(ShopPackets.ERROR), "local_shop_mismatch");
            return;
        }
        MapleItemInformationProvider ii = MapleItemInformationProvider.getInstance();
        boolean equip = itemId / 1000000 == 1;
        boolean rechargeable = ii.isRechargeable(itemId);
        final int grantQty;
        if (equip) {
            if (quantity != 1) {
                c.announce(ShopPackets.confirm(ShopPackets.ERROR), "local_shop_bad_qty");
                return;
            }
            grantQty = 1;
        } else if (rechargeable) {
            if (quantity != 1) {
                c.announce(ShopPackets.confirm(ShopPackets.ERROR), "local_shop_bad_qty");
                return;
            }
            grantQty = Math.max(1, ii.getSlotMax(itemId));
        } else {
            int slotMax = ii.getSlotMax(itemId);
            if (slotMax <= 0 || quantity > slotMax) {
                c.announce(ShopPackets.confirm(ShopPackets.ERROR), "local_shop_bad_qty");
                return;
            }
            grantQty = quantity;
        }
        long totalReq = (long) entry.reqItemQ * quantity;
        if (entry.price < 0 || totalReq > Integer.MAX_VALUE) {
            c.announce(ShopPackets.confirm(ShopPackets.NOT_ENOUGH_MESOS), "local_shop_overflow");
            return;
        }
        run(c, "buy", ShopPackets.ERROR, (connection, chr) -> {
            int unitPrice = entry.price;
            boolean needCitizenship = server.quest.Citizenship.isValidTown(entry.citizenshipTown);
            boolean canDiscount = !rechargeable && server.quest.Citizenship.isValidTown(entry.citizenshipDiscount)
                    && 70L * entry.price >= 100L * Math.max(0, ii.getPrice(itemId));
            if (needCitizenship || canDiscount) {
                server.quest.Citizenship.State cit = server.quest.Citizenship.loadAccount(connection, chr.accountId);
                if (needCitizenship) {
                    if (!cit.isActiveTown(entry.citizenshipTown)) {
                        throw new Refused(ShopPackets.citizenshipRequired(entry.citizenshipTown));
                    }
                    if (entry.citizenshipGrade > 0 && cit.grade(entry.citizenshipTown) < entry.citizenshipGrade) {
                        throw new Refused(ShopPackets.citizenshipGradeRequired(entry.citizenshipTown, entry.citizenshipGrade));
                    }
                }
                if (canDiscount) {
                    unitPrice = server.quest.Citizenship.discountedShopPrice(cit, entry.citizenshipDiscount, unitPrice);
                }
            }
            long totalCost = (long) unitPrice * quantity;
            if (totalCost < 0 || totalCost > GameRuntimeStore.MAX_MESO) {
                throw new Refused(ShopPackets.NOT_ENOUGH_MESOS);
            }
            long newMeso = GameRuntimeStore.gainMeso(connection, chr.id, -totalCost);
            if (newMeso < 0) {
                throw new Refused(ShopPackets.NOT_ENOUGH_MESOS);
            }
            List<ItemStore.Change> changes = new ArrayList<>();
            if (entry.reqItem > 0 && totalReq > 0) {
                List<ItemStore.Change> taken = ItemStore.remove(connection, chr.id, entry.reqItem, (int) totalReq);
                if (taken == null) {
                    throw new Refused(ShopPackets.ERROR);
                }
                changes.addAll(taken);
            }
            Answer ans = new Answer();
            ans.meso = newMeso;
            ans.confirm = ShopPackets.confirmBuy(itemId);
            if (equip) {
                int equipSlot = ClassicEquipment.slotFor(itemId);
                int bagSlot = InventoryStore.firstFreeBag(InventoryStore.equipment(connection, chr.id, true));
                if (bagSlot == 0) {
                    throw new Refused(ShopPackets.INVENTORY_FULL);
                }
                InventoryStore.insertEquipment(connection, chr.accountId, chr.id, bagSlot, itemId, equipSlot);
                ans.inventoryPacket = InventoryPackets.equipmentAdded(bagSlot, itemId, 0);
                if (!changes.isEmpty()) {
                    ans.extraInventoryPacket = InventoryPackets.changes(changes, false);
                }
            } else {
                try {
                    if (rechargeable) {
                        changes.add(ItemStore.addDedicatedSlot(connection, chr.accountId, chr.id, itemId, grantQty, MapleInventoryManipulator.RULES));
                    } else {
                        changes.addAll(ItemStore.add(connection, chr.accountId, chr.id, itemId, grantQty, MapleInventoryManipulator.RULES));
                    }
                } catch (ItemStore.FullInventoryException full) {
                    throw new Refused(ShopPackets.INVENTORY_FULL);
                }
                ans.inventoryPacket = InventoryPackets.changes(changes, true);
            }
            return ans;
        });
    }

    /** Sells quantity of the item in slot (or the entire stack for rechargeable throwing stars/bullets). */
    public void sell(MapleClient c, int slot, int itemId, int quantity) throws IOException {
        if (quantity < 1) {
            c.announce(ShopPackets.confirm(ShopPackets.UNLOCK), "local_shop_sell_invalid");
            return;
        }
        MapleItemInformationProvider ii = MapleItemInformationProvider.getInstance();
        int basePrice = Math.max(0, ii.getPrice(itemId));
        boolean equip = itemId / 1000000 == 1;
        boolean rechargeable = ii.isRechargeable(itemId);
        double unitPrice = rechargeable ? ii.getUnitPrice(itemId) : 0.0;
        MapleInventoryType type = equip ? MapleInventoryType.EQUIP : ItemStore.typeOf(itemId);
        if (type == null || slot < 1 || (equip && (slot > 24 || quantity != 1)) || (!equip && slot > ItemStore.CAPACITY)) {
            c.announce(ShopPackets.confirm(ShopPackets.UNLOCK), "local_shop_sell_invalid");
            return;
        }
        run(c, "sell", ShopPackets.UNLOCK, (connection, chr) -> {
            // Lock character before inventory so GameRuntimeStore lock order matches everywhere else.
            if (GameRuntimeStore.gainMeso(connection, chr.id, 0) < 0) {
                throw new SQLException("Invalid stored mesos");
            }
            List<ItemStore.Change> changes = new ArrayList<>();
            long gain;
            if (equip) {
                InventoryStore.Equipment found = null;
                for (InventoryStore.Equipment piece : InventoryStore.equipment(connection, chr.id, true)) {
                    if (piece.position() == slot && piece.itemId == itemId) {
                        found = piece;
                        break;
                    }
                }
                if (found == null) {
                    throw new Refused(ShopPackets.UNLOCK);
                }
                InventoryStore.deleteEquipment(connection, chr.id, found.id);
                changes.add(ItemStore.Change.removed(MapleInventoryType.EQUIP, slot, itemId));
                gain = basePrice;
            } else if (rechargeable) {
                ItemStore.Stack removed = ItemStore.deleteSlot(connection, chr.id, type, slot, itemId);
                if (removed == null) {
                    throw new Refused(ShopPackets.UNLOCK);
                }
                changes.add(ItemStore.Change.removed(type, slot, itemId));
                gain = sellPrice(basePrice, true, removed.quantity, unitPrice);
            } else {
                ItemStore.Change ch = ItemStore.removeFromSlot(connection, chr.id, type, slot, itemId, quantity);
                if (ch == null) {
                    throw new Refused(ShopPackets.UNLOCK);
                }
                changes.add(ch);
                gain = sellPrice(basePrice, false, quantity, 0.0);
            }
            long newMeso = GameRuntimeStore.gainMeso(connection, chr.id, gain);
            if (newMeso < 0) {
                throw new Refused(ShopPackets.ERROR);
            }
            Answer ans = new Answer();
            ans.meso = newMeso;
            ans.inventoryPacket = InventoryPackets.changes(changes, true);
            ans.confirm = ShopPackets.confirm(ShopPackets.UNLOCK);
            return ans;
        });
    }

    /** Recharges a throwing-star or bullet stack in USE slot up to slotMax. */
    public void recharge(MapleClient c, int slot) throws IOException {
        if (slot < 1 || slot > ItemStore.CAPACITY) {
            c.announce(ShopPackets.confirm(ShopPackets.UNLOCK), "local_shop_recharge_invalid");
            return;
        }
        MapleItemInformationProvider ii = MapleItemInformationProvider.getInstance();
        run(c, "recharge", ShopPackets.UNLOCK, (connection, chr) -> {
            if (GameRuntimeStore.gainMeso(connection, chr.id, 0) < 0) {
                throw new SQLException("Invalid stored mesos");
            }
            ItemStore.Stack stack = ItemStore.stackAt(connection, chr.id, MapleInventoryType.USE, slot);
            if (stack == null || !ii.isRechargeable(stack.itemId)) {
                throw new Refused(ShopPackets.UNLOCK);
            }
            int slotMax = ii.getSlotMax(stack.itemId);
            if (slotMax <= stack.quantity) {
                throw new Refused(ShopPackets.UNLOCK);
            }
            int missing = slotMax - stack.quantity;
            long cost = rechargeCost(missing, ii.getUnitPrice(stack.itemId));
            long newMeso = GameRuntimeStore.gainMeso(connection, chr.id, -cost);
            if (newMeso < 0) {
                throw new Refused(ShopPackets.NOT_ENOUGH_MESOS);
            }
            ItemStore.Change ch = ItemStore.setSlotQuantity(connection, chr.id, MapleInventoryType.USE, slot, stack.itemId, slotMax);
            if (ch == null) {
                throw new Refused(ShopPackets.UNLOCK);
            }
            Answer ans = new Answer();
            ans.meso = newMeso;
            ans.inventoryPacket = InventoryPackets.changes(Collections.singletonList(ch), true);
            ans.confirm = ShopPackets.confirm(ShopPackets.UNLOCK);
            return ans;
        });
    }

    /** Sell gain in mesos for equip/stackable (basePrice * quantity) or rechargeable (basePrice + round(qty * unitPrice)). */
    public static long sellPrice(int basePrice, boolean rechargeable, int quantity, double unitPrice) {
        if (quantity < 0 || basePrice < 0) {
            return 0;
        }
        if (rechargeable) {
            return Math.max(0L, basePrice + Math.round(quantity * unitPrice));
        }
        return quantity == 0 ? 0L : (long) basePrice * quantity;
    }

    /** Recharge meso cost for replenishing {@code missing} projectiles at {@code unitPrice}. */
    public static long rechargeCost(int missing, double unitPrice) {
        if (missing <= 0 || unitPrice <= 0.0) {
            return 0;
        }
        return Math.max(1L, Math.round(missing * unitPrice));
    }

    private interface TransactionBody {
        Answer run(Connection connection, CharacterStore.Stored chr) throws Exception;
    }

    private static final class Answer {
        byte[] inventoryPacket;
        byte[] extraInventoryPacket;
        byte[] confirm;
        long meso = -1;
    }

    private static final class Refused extends Exception {
        final byte[] packet;

        Refused(int code) {
            this(ShopPackets.confirm(code));
        }

        Refused(byte[] packet) {
            this.packet = packet;
        }
    }

    private void run(MapleClient c, String op, int fallbackError, TransactionBody body) throws IOException {
        CharacterStore.Stored chr = c.getPlayer().getRecord();
        Answer ans;
        try {
            ans = DatabaseConnection.inTransaction(connection -> {
                try {
                    return body.run(connection, chr);
                } catch (Refused | SQLException ex) {
                    connection.rollback();
                    throw ex;
                }
            });
        } catch (Refused refused) {
            c.announce(refused.packet, "local_shop_" + op + "_refused");
            return;
        } catch (Exception ex) {
            LOG.log(Level.WARNING, "Shop " + op + " failed for shop " + shopId, ex);
            c.announce(ShopPackets.confirm(fallbackError), "local_shop_" + op + "_error");
            return;
        }
        if (ans.inventoryPacket != null) {
            c.getPlayer().invalidateInventory();
            c.announce(ans.inventoryPacket, "local_shop_inventory");
        }
        if (ans.extraInventoryPacket != null) {
            c.announce(ans.extraInventoryPacket, "local_shop_inventory_extra");
        }
        if (ans.meso >= 0) {
            c.announce(StatPackets.meso(ans.meso, true), "local_shop_meso");
        }
        c.announce(ans.confirm, "local_shop_" + op);
    }
}
