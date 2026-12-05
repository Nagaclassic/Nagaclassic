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
// Classic adaptation of MoopleDEV 1052006.js: NagasakiGG
// Jake, Subway Ticketing Booth: construction site tickets for Shumi's quests (Classic 10312-10314).
var status = 0;
var zones = [];
var cost = 1000;

function start() {
    for (var i = 0; i < 3; i++) {
        if (cm.isQuestStarted(10312 + i) || cm.isQuestCompleted(10312 + i)) zones.push(i);
    }
    if (zones.length === 0) {
        cm.sendOk("Monsters that like the dark often hide inside the subway, so please be careful if you're thinking of going in!");
        cm.dispose();
    } else {
        cm.sendNext("Hi, I'm the ticket salesman.");
    }
}

function action(mode, type, selection) {
    if (mode !== 1) {
        cm.dispose();
        return;
    }
    status++;
    if (status === 1) {
        var text = "Which ticket would you like?#b";
        for (var i = 0; i < zones.length; i++) text += "\r\n#L" + zones[i] + "#Construction site B" + (zones[i] + 1) + " (" + cost + " mesos)#l";
        cm.sendSimple(text);
    } else {
        var ticket = 4031036 + selection;
        if (!cm.canHold(ticket)) cm.sendOk("Please check and see if you have an empty slot available at your etc. inventory.");
        else if (!cm.gainMeso(-cost)) cm.sendOk("You do not have enough mesos.");
        else if (!cm.gainItem(ticket, 1, true)) cm.gainMeso(cost);
        cm.dispose();
    }
}
