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
// Classic adaptation of MoopleDEV 1002100.js: NagasakiGG
// Jane, Lith Harbor: sells potions after her final challenge (Classic quest 10005). v83 item 2001000 does not exist in Classic.
var status = 0;
var items = [[2000002, 310, "300 HP"], [2022003, 1060, "1000 HP"], [2022000, 1600, "800 MP"]];
var item;
var amount;

function start() {
    if (cm.isQuestCompleted(10005)) {
        cm.sendNext("It's you ... thanks to you I was able to get a lot done. Nowadays I've been making a bunch of items. If you need anything let me know.");
        return;
    }
    cm.sendOk(cm.isQuestCompleted(10002) ? "You don't seem strong enough to be able to purchase my potion ..."
        : "My dream is to travel all over the world, just like you. But my father won't let me.");
    cm.dispose();
}

function action(mode, type, selection) {
    if (mode !== 1) {
        if (mode === 0) cm.sendNext("I still have quite a few of the materials you got me before. The items are all there so take your time choosing.");
        cm.dispose();
        return;
    }
    status++;
    if (status === 1) {
        var text = "Which item would you like to buy?#b";
        for (var i = 0; i < items.length; i++) text += "\r\n#L" + i + "##i" + items[i][0] + "# (Price : " + items[i][1] + " mesos)#l";
        cm.sendSimple(text);
    } else if (status === 2) {
        item = items[selection];
        cm.sendGetNumber("You want #b#t" + item[0] + "##k? #t" + item[0] + "# allows you to recover " + item[2] + ". How many would you like to buy?", 1, 1, 100);
    } else if (status === 3) {
        amount = Number(selection);
        cm.sendYesNo("Will you purchase #r" + amount + "#k #b#t" + item[0] + "#(s)#k? #t" + item[0] + "# costs " + item[1] + " mesos for one, so the total comes out to be #r" + (item[1] * amount) + "#k mesos.");
    } else {
        if (!cm.canHold(item[0], amount)) {
            cm.sendNext("Please check and see if you have an empty slot available at your use inventory.");
        } else if (!cm.gainMeso(-item[1] * amount)) {
            cm.sendNext("Are you lacking mesos by any chance? Please check and see if you have at least #r" + (item[1] * amount) + "#k mesos with you.");
        } else if (!cm.gainItem(item[0], amount)) {
            cm.gainMeso(item[1] * amount);
        } else {
            cm.sendNext("Thank you for coming. Stuff here can always be made so if you need something, please come again.");
        }
        cm.dispose();
    }
}
