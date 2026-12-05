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
/**
-- Odin JavaScript --------------------------------------------------------------------------------
	Hotel Receptionist - Sleepywood Hotel(105040400)
-- By ---------------------------------------------------------------------------------------------
	Unknown
-- Version Info -----------------------------------------------------------------------------------
        1.3 - More Cleanup by Moogra (12/17/09)
        1.2 - Cleanup and Statement fix by Moogra
	1.1 - Statement fix [Information]
	1.0 - First Version by Unknown
---------------------------------------------------------------------------------------------------
**/
// Classic adaptation of MoopleDEV 1061100.js: NagasakiGG
// Hotel Receptionist, Sleepywood Hotel. The VIP sauna charges its own price (the v83 script always took the regular one).
var status = 0;
var rooms = [[10005002, 499], [10005003, 999]];
var room;

function start() {
    cm.sendNext("Welcome. We're the Sleepywood Hotel. Our hotel works hard to serve you the best at all times. If you are tired and worn out from hunting, how about a relaxing stay at our hotel?");
}

function action(mode, type, selection) {
    if (mode !== 1) {
        if (mode === 0 && status === 2) cm.sendNext("We offer other kinds of services, too, so please think carefully and then make your decision.");
        cm.dispose();
        return;
    }
    status++;
    if (status === 1) {
        cm.sendSimple("We offer two kinds of rooms for our service. Please choose the one of your liking.\r\n#b#L0#Regular sauna (" + rooms[0][1] + " mesos per use)#l\r\n#L1#VIP sauna (" + rooms[1][1] + " mesos per use)#l");
    } else if (status === 2) {
        room = rooms[selection];
        cm.sendYesNo(selection === 0 ? "You have chosen the regular sauna. Your HP and MP will recover fast and you can even purchase some items there. Are you sure you want to go in?"
            : "You've chosen the VIP sauna. Your HP and MP will recover even faster than that of the regular sauna and you can even find a special item in there. Are you sure you want to go in?");
    } else {
        if (cm.gainMeso(-room[1])) cm.warp(room[0], 0);
        else cm.sendNext("I'm sorry. It looks like you don't have enough mesos. It will cost you at least " + room[1] + " mesos to stay at our hotel.");
        cm.dispose();
    }
}
