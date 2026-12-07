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
// Credits: NagasakiGG
package server;

/**
 * One item offered in an NPC shop (shops / shopitems).
 */
public final class MapleShopItem {

    public final int shopId;
    public final int itemId;
    public final int price;
    public final int position;
    public final int reqItem;
    public final int reqItemQ;

    public MapleShopItem(int shopId, int itemId, int price, int position, int reqItem, int reqItemQ) {
        this.shopId = shopId;
        this.itemId = itemId;
        this.price = price;
        this.position = position;
        this.reqItem = reqItem;
        this.reqItemQ = reqItemQ;
    }
}
