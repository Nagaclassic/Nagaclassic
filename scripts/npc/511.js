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
// Classic adaptation of MoopleDEV 1022000.js: NagasakiGG
// Dances with Balrog, Perion: first Warrior job. Quests 20000-20003 lead to the second one.
var status = 0;

function start() {
    if (cm.getJobId() !== 0) {
        cm.sendOk("Those who want to become a warrior, come see me...");
        cm.dispose();
    } else if (cm.getLevel() < 10) {
        cm.sendOk("I don't think you have what it takes to become a Warrior just yet. You need to be well-trained or you won't last. Improve your strength first, then find me.");
        cm.dispose();
    } else {
        cm.sendNext("Do you wish to become a Warrior? You need to meet some criteria in order to do so. #bYou should be at least Lv. 10#k. Let's see...");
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
        cm.sendYesNo("You definitely have the look of a Warrior. You may not be there just yet, but I can already see the Warrior in you. What do you think? Do you want to become a Warrior?");
    } else if (status === 2) {
        if (!cm.changeJobById(100)) {
            cm.dispose();
            return;
        }
        cm.sendNext("From now on, you are going to be a Warrior! Please persist in your discipline. I'll enhance your abilities in hopes that you'll train to be even stronger than you are right now.");
    } else if (status === 3) {
        cm.sendNext("You've gotten much stronger now. I just gave you a little bit of #bSP#k. When you open up the #bSkill menu#k, there are skills you can learn by using SP. One warning, though: you can't raise it altogether all at once. There are also skills you can acquire only after having learned a couple of skills first.");
    } else if (status === 4) {
        cm.sendOk("One more warning, though it's kind of obvious. Once you have chosen your job, try your best to stay alive. Every death will cost you a certain amount of experience points, and you don't want to lose those, do you? This is all I can teach you. From here on out, it's all about training harder to become better.");
        cm.dispose();
    }
}
