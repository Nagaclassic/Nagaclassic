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
// Classic adaptation of MoopleDEV 1032001.js: NagasakiGG
// Grendel the Really Old, Ellinia: first Magician job. The v83 script has no text after the level check; that part follows 1022000.js.
var status = 0;

function start() {
    if (cm.getJobId() !== 0) {
        cm.sendOk("All who desire to become a magician, talk to me...");
        cm.dispose();
    } else if (cm.getLevel() < 8) {
        cm.sendOk("You need to train more. You must be at least #bLevel 8#k to become a Magician.");
        cm.dispose();
    } else {
        cm.sendNext("Do you want to be a Magician? You need to meet some requirements in order to do so. You need to be at least at #bLevel 8#k. Let's see if you have what it takes to become a Magician.");
    }
}

function action(mode, type, selection) {
    if (mode === -1) {
        cm.dispose();
        return;
    }
    if (mode === 0 && status < 2) {
        cm.sendNext("You need to think about it a little more? Sure, take your time. This is not something you should take lightly. Let me know when you have made your decision.");
        cm.dispose();
        return;
    }
    status++;
    if (status === 1) {
        cm.sendYesNo("You definitely have the look of a Magician. What do you think? Do you want to become a Magician?");
    } else if (status === 2) {
        if (!cm.changeJobById(200)) {
            cm.dispose();
            return;
        }
        cm.sendNext("From now on, you are going to be a Magician! Please persist in your discipline.");
    } else if (status === 3) {
        cm.sendNext("You've gotten much stronger now. I just gave you a little bit of #bSP#k. When you open up the #bSkill menu#k, there are skills you can learn by using SP. One warning, though: you can't raise it altogether all at once. There are also skills you can acquire only after having learned a couple of skills first.");
    } else if (status === 4) {
        cm.sendOk("One more warning, though it's kind of obvious. Once you have chosen your job, try your best to stay alive. Every death will cost you a certain amount of experience points, and you don't want to lose those, do you? This is all I can teach you. From here on out, it's all about training harder to become better.");
        cm.dispose();
    }
}
