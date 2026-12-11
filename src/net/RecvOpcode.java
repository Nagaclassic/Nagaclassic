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
 * Wire opcodes client to server for the Classic client MSCW 3.0.0.
 * CHAR_SELECT is the local selection adapter patched into the localhost client.
 */
public enum RecvOpcode implements Opcode {

    CHANNEL_STARTUP(0x0070),
    LOGIN_PASSWORD(0x0074),
    SERVERSTATUS_REQUEST(0x0075),
    SERVERLIST_REREQUEST(0x0080),
    CHARLIST_REQUEST(0x0076),
    PLAYER_LOGGEDIN(0x007D),
    CHECK_CHAR_NAME(0x0081),
    RETURN_TO_WORLD_LIST(0x0082),
    CREATE_CHAR(0x008A),
    DELETE_CHAR(0x008B),
    PONG(0x009B),
    STARTUP_UPDATE_CHECK(0x00A1),
    OPEN_CHARACTER_CREATION(0x00A8),
    REFRESH_WORLD_ACCOUNT(0x00BB),
    CHANGE_LANGUAGE(0x00BF),
    CHANGE_MAP(0x00D2),
    CHANGE_CHANNEL(0x00D3),
    ENTER_CASHSHOP(0x00D6),
    MOVE_PLAYER(0x00DA),
    GENERAL_CHAT(0x00E8),
    CLOSE_RANGE_ATTACK(0x00E0),
    RANGED_ATTACK(0x00E1),
    MAGIC_ATTACK(0x00E2),
    TAKE_DAMAGE(0x00E6),
    MOVE_LIFE(0x02F2),
    MOB_DAMAGE_MOB_FRIENDLY(0x02F7),
    BEAUTY_ALBUM(0x02EB),
    NPC_TALK(0x00F2),
    NPC_TALK_MORE(0x00F3),
    STORAGE(0x00F6),
    USE_ITEM(0x010C),
    ITEM_MOVE(0x0105),
    USE_CASH_ITEM(0x0113),
    DISTRIBUTE_AP(0x0135),
    AUTO_DISTRIBUTE_AP(0x0136),
    DISTRIBUTE_SP(0x0138),
    ITEM_PICKUP(0x031F),
    SPECIAL_MOVE(0x0139),
    CANCEL_BUFF(0x013C),
    SPAWN_PET(0x0144),
    QUEST_ACTION(0x014E),
    PARTY_OPERATION(0x017E),
    DENY_PARTY_REQUEST(0x017F),
    PLAYER_INTERACTION(0x017A),
    GUILD_OPERATION(0x0182),
    ADMIN_COMMAND(0x0183),
    BUDDYLIST_MODIFY(0x018D),
    GROUP_CHAT(0x0175),
    BUDDY_LOCATION_REQUEST(0x0177),
    LOGOUT_REQUEST(0x01B4),
    CHECK_CASH(0x03CD),
    CASHSHOP_OPERATION(0x03CE),
    CRAFTING_REQUEST(0x02E5),
    USE_CRAFTING_KIT(0x02E6),
    USE_RETURN_SCROLL(0x0120),
    CHANGE_KEYMAP(0x0193),
    QUICKSLOT_CHANGE(0x021B),
    CHAR_SELECT(0x7FF0),
    NPC_SHOP_ACTION(0x00F5),
    REACTOR_HIT(0x0322);

    private final int value;

    RecvOpcode(int value) {
        this.value = value;
    }

    @Override
    public int getValue() {
        return value;
    }
}
