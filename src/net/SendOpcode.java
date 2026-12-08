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
 * Stable send packet names; wire values live in config/opcodes/<set>/send.properties (set chosen by opcodes in server.properties).
 */
public enum SendOpcode implements Opcode {

    LOGIN_STATUS,
    WORLD_LIST,
    WORLD_CHECK_RESULT,
    CHARACTER_LIST,
    CHANNEL_REDIRECT,
    WORLD_ACCOUNT,
    CHARACTER_NAME_RESULT,
    CREATE_CHARACTER_RESULT,
    DELETE_CHARACTER_RESULT,
    PING,
    STARTUP_UPDATE_COMPLETE,
    CHANNEL_STATUS,
    CHANGE_LANGUAGE_RESULT,
    LOCAL_LOGIN_MODE,
    INVENTORY_CHANGED,
    STAT_CHANGED,
    SKILL_CHANGED,
    TEMPORARY_STAT_SET,
    TEMPORARY_STAT_RESET,
    GIVE_FOREIGN_BUFF,
    CANCEL_FOREIGN_BUFF,
    COOLDOWN,
    GAME_MESSAGE,
    PARTY_RESULT,
    BUDDY_RESULT,
    GROUP_CHAT,
    BUDDY_LOCATION_RESULT,
    RETURN_TO_LOGIN,
    CASH_ITEM_USE_RESULT,
    CASH_ITEM_USE_FAILED,
    BEAUTY_ALBUM_RESULT,
    SET_FIELD,
    SET_CASH_SHOP,
    PLAYER_ENTER_FIELD,
    PLAYER_LEAVE_FIELD,
    FIELD_CHAT,
    POLICE_BLOCK,
    PET_VISIBILITY,
    PLAYER_MOVE,
    MOB_ENTER_FIELD,
    MOB_CONTROLLER,
    MOB_LEAVE_FIELD,
    MOB_MOVE_RESPONSE,
    APPLY_MONSTER_STATUS,
    CANCEL_MONSTER_STATUS,
    DAMAGE_MONSTER,
    MOB_HEALTH,
    MOB_MOVE,
    DROP_ENTER_FIELD,
    DROP_LEAVE_FIELD,
    NPC_ENTER_FIELD,
    CRAFTING_RESULT,
    QUEST_RESULT,
    NPC_CONTROLLER,
    SCRIPT_DIALOGUE,
    STORAGE,
    PLAYER_INTERACTION,
    CASH_BALANCE,
    CASH_SHOP_RESULT,
    CHARACTER_CREATION_OPENED,
    KEYMAP,
    PET_AUTO_HP,
    PET_AUTO_MP,
    OPEN_NPC_SHOP,
    CONFIRM_SHOP_TRANSACTION,
    REACTOR_CHANGE_STATE,
    REACTOR_ENTER_FIELD,
    REACTOR_LEAVE_FIELD,
    SHOW_EFFECT;

    private static final OpcodeTable TABLE = OpcodeTable.load("send", values());

    @Override
    public int getValue() {
        return TABLE.value(name());
    }
}
