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
// Classic adaptation of MoopleDEV 1052007.js: NagasakiGG
// The Ticket Gate, Subway Ticketing Booth. No New Leaf City in Classic.
var status = 0;
var maps = [10003100, 10003103, 10003106];
var ticket = -1;

function start() {
    var text = "";
    for (var i = 0; i < maps.length; i++) {
        if (cm.haveItem(4031036 + i)) text += "\r\n#L" + i + "##t" + (4031036 + i) + "##l";
    }
    if (text === "") {
        cm.sendOk("Here's the ticket reader.");
        cm.dispose();
    } else {
        cm.sendSimple("Here's the ticket reader. You will be brought in immediately. Which ticket would you like to use?#b" + text);
    }
}

function action(mode, type, selection) {
    if (mode === 1 && cm.gainItem(4031036 + selection, -1)) cm.warp(maps[selection], 0);
    cm.dispose();
}
