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
// Credits: NagasakiGG
package net;

/**
 * Stable recv packet names; wire values live in config/opcodes/<set>/recv.properties (set chosen by opcodes in server.properties).
 */
public enum RecvOpcode implements Opcode {

    CHANNEL_STARTUP,
    LOGIN_PASSWORD,
    SERVERSTATUS_REQUEST,
    SERVERLIST_REREQUEST,
    CHARLIST_REQUEST,
    PLAYER_LOGGEDIN,
    CHECK_CHAR_NAME,
    CREATE_CHAR,
    DELETE_CHAR,
    PONG,
    STARTUP_UPDATE_CHECK,
    OPEN_CHARACTER_CREATION,
    REFRESH_WORLD_ACCOUNT,
    CHANGE_LANGUAGE,
    CHANGE_MAP,
    CHANGE_CHANNEL,
    ENTER_CASHSHOP,
    MOVE_PLAYER,
    GENERAL_CHAT,
    CLOSE_RANGE_ATTACK,
    RANGED_ATTACK,
    MAGIC_ATTACK,
    TAKE_DAMAGE,
    MOVE_LIFE,
    MOB_DAMAGE_MOB_FRIENDLY,
    BEAUTY_ALBUM,
    NPC_TALK,
    NPC_TALK_MORE,
    STORAGE,
    USE_ITEM,
    ITEM_MOVE,
    USE_CASH_ITEM,
    DISTRIBUTE_AP,
    AUTO_DISTRIBUTE_AP,
    DISTRIBUTE_SP,
    ITEM_PICKUP,
    SPECIAL_MOVE,
    CANCEL_BUFF,
    SPAWN_PET,
    QUEST_ACTION,
    PARTY_OPERATION,
    DENY_PARTY_REQUEST,
    PLAYER_INTERACTION,
    ADMIN_COMMAND,
    BUDDYLIST_MODIFY,
    GROUP_CHAT,
    BUDDY_LOCATION_REQUEST,
    LOGOUT_REQUEST,
    CHECK_CASH,
    CASHSHOP_OPERATION,
    CRAFTING_REQUEST,
    USE_CRAFTING_KIT,
    USE_RETURN_SCROLL,
    CHANGE_KEYMAP,
    QUICKSLOT_CHANGE,
    CHAR_SELECT,
    NPC_SHOP_ACTION,
    REACTOR_HIT;

    private static final OpcodeTable TABLE = OpcodeTable.load("recv", values());

    @Override
    public int getValue() {
        return TABLE.value(name());
    }
}
