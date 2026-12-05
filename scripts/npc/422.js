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
// Classic adaptation of MoopleDEV 1052010.js: NagasakiGG
// Treasure Chest, Line 3 Construction Site B3 (Shumi's quest 10314).
var prizes = [4010001, 4010002, 4010003, 4010004, 4010005, 4010006];

function start() {
    var item = cm.isQuestStarted(10314) && !cm.haveItem(4031041) ? 4031041 : prizes[Math.floor(Math.random() * prizes.length)];
    if (cm.gainItem(item, 1, true)) cm.warp(10003000, 0);
    cm.dispose();
}
