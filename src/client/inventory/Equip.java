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

/**
 * Equipment. NagaClassic persists no upgrade stats yet, only the body slot the item is worn in.
 */
public class Equip extends Item {

    private final int equipSlot;

    public Equip(int id, short position, int equipSlot) {
        super(id, position, (short) 1);
        this.equipSlot = equipSlot;
    }

    @Override
    public Item copy() {
        Equip ret = new Equip(getItemId(), getPosition(), equipSlot);
        ret.setDbId(getDbId());
        ret.setExpiration(getExpiration());
        ret.setSN(getSN());
        ret.setGiftFrom(getGiftFrom());
        ret.setOwner(getOwner());
        return ret;
    }

    @Override
    public byte getType() {
        return 1;
    }

    /** Body slot from Character.wz (1 = cap, 5 = coat, 11 = weapon, ...). */
    public int getEquipSlot() {
        return equipSlot;
    }
}
