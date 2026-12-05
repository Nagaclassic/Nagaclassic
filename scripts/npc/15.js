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
/* Author: Xterminator
	NPC Name: 		Shanks
	Map(s): 		Maple Road : Southperry (60000)
	Description: 		Brings you to Victoria Island
*/
// Classic adaptation of MoopleDEV 22000.js: NagasakiGG
// Shanks, Southperry: ship to Lith Harbor. The v83 recommendation letter does not exist in Classic.
var status = 0;

function start() {
    cm.sendYesNo("Take this ship and you'll head off to a bigger continent. For #e150 mesos#n, I'll take you to #bVictoria Island#k. The thing is, once you leave this place, you can't ever come back. What do you think? Do you want to go to Victoria Island?");
}

function action(mode, type, selection) {
    if (mode !== 1) {
        if (mode === 0) cm.sendOk("Hmm... I guess you still have things to do here?");
        cm.dispose();
        return;
    }
    status++;
    if (status === 1) {
        cm.sendNext("Bored of this place? Here... Give me #e150 mesos#n first...");
    } else if (status === 2) {
        if (cm.getLevel() < 7) {
            cm.sendOk("Let's see... I don't think you are strong enough. You'll have to be at least Level 7 to go to Victoria Island.");
            cm.dispose();
        } else if (cm.getMeso() < 150) {
            cm.sendOk("What? You're telling me you wanted to go without any money? You're one weirdo...");
            cm.dispose();
        } else {
            cm.sendNext("Awesome! #e150#n mesos accepted! Alright, off to Victoria Island!");
        }
    } else {
        if (cm.gainMeso(-150)) cm.warp(10000000, 0);
        cm.dispose();
    }
}
