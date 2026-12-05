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
package client.inventory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One inventory tab, slot to item. NagaClassic: a read model built by ItemFactory; every change is
 * written by the stores in its own transaction, so callers reload instead of saving.
 */
public class MapleInventory implements Iterable<Item> {

    private final Map<Short, Item> inventory = new LinkedHashMap<>();
    private short slotLimit;
    private final MapleInventoryType type;

    public MapleInventory(MapleInventoryType type, short slotLimit) {
        this.type = type;
        this.slotLimit = slotLimit;
    }

    public boolean isEquipInventory() {
        return type == MapleInventoryType.EQUIP || type == MapleInventoryType.EQUIPPED;
    }

    public short getSlotLimit() {
        return slotLimit;
    }

    public void setSlotLimit(int newLimit) {
        slotLimit = (short) newLimit;
    }

    public Item findById(int itemId) {
        for (Item item : inventory.values()) {
            if (item.getItemId() == itemId) {
                return item;
            }
        }
        return null;
    }

    public int countById(int itemId) {
        int possesed = 0;
        for (Item item : inventory.values()) {
            if (item.getItemId() == itemId) {
                possesed += item.getQuantity();
            }
        }
        return possesed;
    }

    public List<Item> listById(int itemId) {
        List<Item> ret = new ArrayList<>();
        for (Item item : inventory.values()) {
            if (item.getItemId() == itemId) {
                ret.add(item);
            }
        }
        Collections.sort(ret);
        return ret;
    }

    public Collection<Item> list() {
        return Collections.unmodifiableCollection(inventory.values());
    }

    /** Puts the item into the next free slot; returns the slot or -1 when full. */
    public short addItem(Item item) {
        short slotId = getNextFreeSlot();
        if (slotId < 0 || item == null) {
            return -1;
        }
        addSlot(slotId, item);
        item.setPosition(slotId);
        return slotId;
    }

    public void addFromDB(Item item) {
        if (item.getPosition() < 0 && !isEquipInventory()) {
            return;
        }
        addSlot(item.getPosition(), item);
    }

    /** Swaps or moves two slots in memory. Quantities are not merged (Classic equipment is unstackable). */
    public void move(short sSlot, short dSlot) {
        Item source = inventory.remove(sSlot);
        if (source == null) {
            return;
        }
        Item target = inventory.remove(dSlot);
        source.setPosition(dSlot);
        addSlot(dSlot, source);
        if (target != null) {
            target.setPosition(sSlot);
            addSlot(sSlot, target);
        }
    }

    private void addSlot(short slot, Item item) {
        inventory.put(slot, item);
    }

    public Item getItem(short slot) {
        return inventory.get(slot);
    }

    public void removeItem(short slot) {
        removeItem(slot, (short) 1, false);
    }

    public void removeItem(short slot, short quantity, boolean allowZero) {
        Item item = inventory.get(slot);
        if (item == null) {
            return;
        }
        item.setQuantity((short) (item.getQuantity() - quantity));
        if (item.getQuantity() < 0) {
            item.setQuantity((short) 0);
        }
        if (item.getQuantity() == 0 && !allowZero) {
            removeSlot(slot);
        }
    }

    public void removeSlot(short slot) {
        inventory.remove(slot);
    }

    public boolean isFull() {
        return inventory.size() >= slotLimit;
    }

    public boolean isFull(int margin) {
        return inventory.size() + margin >= slotLimit;
    }

    /** Lowest free positive slot, or -1. */
    public short getNextFreeSlot() {
        if (isFull()) {
            return -1;
        }
        for (short i = 1; i <= slotLimit; i++) {
            if (!inventory.containsKey(i)) {
                return i;
            }
        }
        return -1;
    }

    public short getNumFreeSlot() {
        if (isFull()) {
            return 0;
        }
        short free = 0;
        for (short i = 1; i <= slotLimit; i++) {
            if (!inventory.containsKey(i)) {
                free++;
            }
        }
        return free;
    }

    public MapleInventoryType getType() {
        return type;
    }

    @Override
    public Iterator<Item> iterator() {
        return Collections.unmodifiableCollection(inventory.values()).iterator();
    }
}
