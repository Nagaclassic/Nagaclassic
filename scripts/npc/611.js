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
// Classic adaptation of MoopleDEV 1063000.js: NagasakiGG
// A pile of pink flowers: goal of the jump quest. The random v83 clothes do not exist in Classic.
var quest = 10006;
var item = 4031042;
var count = 10;

function start() {
    if (cm.isQuestStarted(quest) && !cm.haveItem(item, count)) {
        if (!cm.gainItem(item, count, true)) {
            cm.dispose();
            return;
        }
    }
    cm.warp(10005000, 0);
    cm.dispose();
}
