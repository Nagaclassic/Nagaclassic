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
// Classic adaptation of MoopleDEV 1052001.js: NagasakiGG
// Dark Lord, Kerning City: first Thief job. The v83 throwing stars 2070015 do not exist in Classic.
var status = 0;

function start() {
    if (cm.getJobId() !== 0) {
        cm.sendOk("You have chosen wisely.");
        cm.dispose();
    } else if (cm.getLevel() < 10) {
        cm.sendOk("Train a bit more and I can show you the way of the #rThief#k.");
        cm.dispose();
    } else {
        cm.sendNext("So you decided to become a #rThief#k? It is an important and final choice. You will not be able to turn back.");
    }
}

function action(mode, type, selection) {
    if (mode === -1) {
        cm.dispose();
        return;
    }
    if (mode === 0 && status < 2) {
        cm.sendNext("You know there is no other choice...");
        cm.dispose();
        return;
    }
    status++;
    if (status === 1) {
        cm.sendYesNo("Do you want to become a #rThief#k?");
    } else if (status === 2) {
        if (!cm.changeJobById(400)) {
            cm.dispose();
            return;
        }
        cm.gainItem(1472000, 1);
        cm.sendNext("So be it! Now go, and go with pride.");
    } else if (status === 3) {
        cm.sendNext("You've gotten much stronger now. I just gave you a little bit of #bSP#k. When you open up the #bSkill menu#k, there are skills you can learn by using SP. One warning, though: you can't raise it altogether all at once. There are also skills you can acquire only after having learned a couple of skills first.");
    } else if (status === 4) {
        cm.sendOk("One more warning, though it's kind of obvious. Once you have chosen your job, try your best to stay alive. Every death will cost you a certain amount of experience points, and you don't want to lose those, do you? This is all I can teach you. From here on out, it's all about training harder to become better.");
        cm.dispose();
    }
}
