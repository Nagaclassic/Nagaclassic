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
// Classic adaptation of MoopleDEV 1061006.js: NagasakiGG
// Mysterious Statue, Sleepywood: entrance of the Deep Forest of Patience (John's quests 10006-10008).
var status = 0;
var names = ["Deep Forest of Patience 1", "Deep Forest of Patience 2", "Deep Forest of Patience 3"];
var maps = [10005040, 10005042, 10005044];
var zones = 0;

function start() {
    for (var i = 0; i < maps.length; i++) {
        if (cm.isQuestStarted(10006 + i)) zones = i + 1;
    }
    if (zones === 0) {
        cm.sendOk("(A strange statue. It's hard to tell whether it's laughing or crying.)");
        cm.dispose();
    } else {
        cm.sendNext("You feel a mysterious force surrounding this statue.");
    }
}

function action(mode, type, selection) {
    if (mode !== 1) {
        cm.dispose();
        return;
    }
    status++;
    if (status === 1) {
        var text = "Its power allows you to will yourself deep inside the forest.#b";
        for (var i = 0; i < zones; i++) text += "\r\n#L" + i + "#" + names[i] + "#l";
        cm.sendSimple(text);
    } else {
        cm.warp(maps[selection], 0);
        cm.dispose();
    }
}
