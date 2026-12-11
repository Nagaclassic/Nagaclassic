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
 * Wire opcodes server to client for the Classic client MSCW 3.0.0.
 * CHAR_SELECT is the local selection adapter patched into the localhost client.
 */
public enum SendOpcode implements Opcode {

    LOGIN_STATUS(0x0000),
    WORLD_LIST(0x000B),
    WORLD_CHECK_RESULT(0x000E),
    CHARACTER_LIST(0x000F),
    CHANNEL_REDIRECT(0x0010),
    WORLD_ACCOUNT(0x0011),
    CHARACTER_NAME_RESULT(0x0013),
    CREATE_CHARACTER_RESULT(0x0014),
    DELETE_CHARACTER_RESULT(0x0015),
    PING(0x001A),
    STARTUP_UPDATE_COMPLETE(0x0031),
    CHANNEL_STATUS(0x0044),
    CHANGE_LANGUAGE_RESULT(0x004C),
    LOCAL_LOGIN_MODE(0x004D),
    INVENTORY_CHANGED(0x0072),
    STAT_CHANGED(0x007E),
    SKILL_CHANGED(0x0083),
    TEMPORARY_STAT_SET(0x007F),
    TEMPORARY_STAT_RESET(0x0080),
    GIVE_FOREIGN_BUFF(0x02B2),
    CANCEL_FOREIGN_BUFF(0x02B3),
    COOLDOWN(0x0394),
    GAME_MESSAGE(0x008B),
    PARTY_RESULT(0x00A6),
    GUILD_OPERATION(0x00AA),
    BUDDY_RESULT(0x00A8),
    GROUP_CHAT(0x01B5),
    BUDDY_LOCATION_RESULT(0x01B6),
    RETURN_TO_LOGIN(0x0106),
    CASH_ITEM_USE_RESULT(0x019D),
    CASH_ITEM_USE_FAILED(0x019E),
    BEAUTY_ALBUM_RESULT(0x019F),
    SET_FIELD(0x01A3),
    SET_CASH_SHOP(0x01A6),
    PLAYER_ENTER_FIELD(0x0227),
    PLAYER_LEAVE_FIELD(0x0228),
    FIELD_CHAT(0x0229),
    PET_VISIBILITY(0x0279),
    PLAYER_MOVE(0x0295),
    PLAYER_GUILD_NAME_TAG(0x02B5),
    MOB_ENTER_FIELD(0x03BC),
    MOB_CONTROLLER(0x03C8),
    MOB_LEAVE_FIELD(0x03C7),
    MOB_MOVE_RESPONSE(0x03DA),
    APPLY_MONSTER_STATUS(0x03DC),
    CANCEL_MONSTER_STATUS(0x03DD),
    DAMAGE_MONSTER(0x03E0),
    MOB_HEALTH(0x03E6),
    MOB_MOVE(0x03CF),
    DROP_ENTER_FIELD(0x0464),
    DROP_LEAVE_FIELD(0x0467),
    NPC_ENTER_FIELD(0x0445),
    CRAFTING_RESULT(0x038D),
    QUEST_RESULT(0x02D7),
    NPC_CONTROLLER(0x0447),
    SCRIPT_DIALOGUE(0x0551),
    STORAGE(0x0568),
    PLAYER_INTERACTION(0x056B),
    CASH_BALANCE(0x05A3),
    CASH_SHOP_RESULT(0x05A4),
    CHARACTER_CREATION_OPENED(0x05EB),
    KEYMAP(0x05E8),
    PET_AUTO_HP(0x05E9),
    PET_AUTO_MP(0x05EA),
    OPEN_NPC_SHOP(0x0553),
    CONFIRM_SHOP_TRANSACTION(0x0554),
    REACTOR_CHANGE_STATE(0x0470),
    REACTOR_ENTER_FIELD(0x047C),
    REACTOR_LEAVE_FIELD(0x047D),
    SHOW_EFFECT(0x02D2);

    private final int value;

    SendOpcode(int value) {
        this.value = value;
    }

    @Override
    public int getValue() {
        return value;
    }
}
