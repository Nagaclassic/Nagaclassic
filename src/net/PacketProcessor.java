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
package net;

import java.util.LinkedHashMap;
import java.util.Map;
import net.server.channel.handlers.ChangeMapHandler;
import net.server.channel.handlers.ChangeChannelHandler;
import net.server.channel.handlers.GeneralchatHandler;
import net.server.channel.handlers.AdminCommandHandler;
import net.server.channel.handlers.NPCTalkHandler;
import net.server.channel.handlers.NPCMoreTalkHandler;
import net.server.channel.handlers.QuestActionHandler;
import net.server.channel.handlers.MovePlayerHandler;
import net.server.channel.handlers.PlayerLoggedinHandler;
import net.server.channel.handlers.ItemMoveHandler;
import net.server.channel.handlers.UseItemHandler;
import net.server.channel.handlers.UseCashItemHandler;
import net.server.channel.handlers.DistributeAPHandler;
import net.server.channel.handlers.AutoAssignHandler;
import net.server.channel.handlers.DistributeSPHandler;
import net.server.channel.handlers.SpecialMoveHandler;
import net.server.channel.handlers.ItemPickupHandler;
import net.server.channel.handlers.BeautyAlbumHandler;
import net.server.channel.handlers.CloseRangeDamageHandler;
import net.server.channel.handlers.MoveLifeHandler;
import net.server.channel.handlers.EnterCashShopHandler;
import net.server.channel.handlers.TouchingCashShopHandler;
import net.server.channel.handlers.CashOperationHandler;
import net.server.channel.handlers.SpawnPetHandler;
import net.server.channel.handlers.PartyOperationHandler;
import net.server.channel.handlers.DenyPartyRequestHandler;
import net.server.channel.handlers.BuddylistModifyHandler;
import net.server.channel.handlers.BuddyLocationHandler;
import net.server.channel.handlers.GroupChatHandler;
import net.server.handlers.ChangeLanguageHandler;
import net.server.handlers.KeepAliveHandler;
import net.server.handlers.login.CharSelectedHandler;
import net.server.handlers.login.ServerlistRequestHandler;
import net.server.handlers.login.CharlistRequestHandler;
import net.server.handlers.login.CheckCharNameHandler;
import net.server.handlers.login.CreateCharHandler;
import net.server.handlers.login.DeleteCharHandler;
import net.server.handlers.login.LoginPasswordHandler;
import net.server.handlers.login.OpenCharCreationHandler;
import net.server.handlers.login.RefreshWorldAccountHandler;
import net.server.handlers.login.ServerStatusRequestHandler;

/**
 * One stateless handler table per world/channel pair; channel &lt; 0 is the login server.
 * Opcode values are defined in RecvOpcode.
 */
public final class PacketProcessor {

    private final static Map<String, PacketProcessor> instances = new LinkedHashMap<>();
    private MaplePacketHandler[] handlers;

    private PacketProcessor() {
        int maxRecvOp = 0;
        for (RecvOpcode op : RecvOpcode.values()) {
            if (op.getValue() > maxRecvOp) {
                maxRecvOp = op.getValue();
            }
        }
        handlers = new MaplePacketHandler[maxRecvOp + 1];
    }

    public MaplePacketHandler getHandler(short packetId) {
        return getHandler(packetId & 0xFFFF);
    }

    public MaplePacketHandler getHandler(int packetId) {
        if (packetId < 0 || packetId >= handlers.length) {
            return null;
        }
        return handlers[packetId];
    }

    /** NagaClassic: a second handler for one opcode is a configuration error, not an override. */
    public void registerHandler(RecvOpcode code, MaplePacketHandler handler) {
        if (handler == null) {
            throw new IllegalArgumentException("No handler for " + code);
        }
        if (code.getValue() < 0) {
            // Not part of the selected client's opcode set ("none").
            return;
        }
        if (handlers[code.getValue()] != null) {
            throw new IllegalArgumentException("Handler already registered: " + code);
        }
        handlers[code.getValue()] = handler;
    }

    public synchronized static PacketProcessor getProcessor(int world, int channel) {
        final String lolpair = world + " " + channel;
        PacketProcessor processor = instances.get(lolpair);
        if (processor == null) {
            processor = new PacketProcessor();
            processor.reset(channel);
            instances.put(lolpair, processor);
        }
        return processor;
    }

    public void reset(int channel) {
        handlers = new MaplePacketHandler[handlers.length];

        registerHandler(RecvOpcode.PONG, new KeepAliveHandler());
        registerHandler(RecvOpcode.CHANGE_LANGUAGE, new ChangeLanguageHandler());
        if (channel < 0) {//login
            registerHandler(RecvOpcode.LOGIN_PASSWORD, new LoginPasswordHandler());
            registerHandler(RecvOpcode.SERVERSTATUS_REQUEST, new ServerStatusRequestHandler());
            registerHandler(RecvOpcode.SERVERLIST_REREQUEST, new ServerlistRequestHandler());
            registerHandler(RecvOpcode.RETURN_TO_WORLD_LIST, new ServerlistRequestHandler());
            registerHandler(RecvOpcode.REFRESH_WORLD_ACCOUNT, new RefreshWorldAccountHandler());
            registerHandler(RecvOpcode.CHARLIST_REQUEST, new CharlistRequestHandler());
            registerHandler(RecvOpcode.CHAR_SELECT, new CharSelectedHandler());
            registerHandler(RecvOpcode.CHECK_CHAR_NAME, new CheckCharNameHandler());
            registerHandler(RecvOpcode.OPEN_CHARACTER_CREATION, new OpenCharCreationHandler());
            registerHandler(RecvOpcode.CREATE_CHAR, new CreateCharHandler());
            registerHandler(RecvOpcode.DELETE_CHAR, new DeleteCharHandler());
        } else {
            //CHANNEL HANDLERS
            registerHandler(RecvOpcode.ENTER_CASHSHOP, new EnterCashShopHandler());
            registerHandler(RecvOpcode.CHECK_CASH, new TouchingCashShopHandler());
            registerHandler(RecvOpcode.CASHSHOP_OPERATION, new CashOperationHandler());
            registerHandler(RecvOpcode.SPAWN_PET, new SpawnPetHandler());
            registerHandler(RecvOpcode.PARTY_OPERATION, new PartyOperationHandler());
            registerHandler(RecvOpcode.GUILD_OPERATION, new net.server.channel.handlers.GuildOperationHandler());
            registerHandler(RecvOpcode.DENY_PARTY_REQUEST, new DenyPartyRequestHandler());
            registerHandler(RecvOpcode.PLAYER_INTERACTION, new net.server.channel.handlers.PlayerInteractionHandler());
            registerHandler(RecvOpcode.BUDDYLIST_MODIFY, new BuddylistModifyHandler());
            registerHandler(RecvOpcode.GROUP_CHAT, new GroupChatHandler());
            registerHandler(RecvOpcode.BUDDY_LOCATION_REQUEST, new BuddyLocationHandler());
            registerHandler(RecvOpcode.CLOSE_RANGE_ATTACK, new CloseRangeDamageHandler());
            registerHandler(RecvOpcode.RANGED_ATTACK, new net.server.channel.handlers.RangedAttackHandler());
            registerHandler(RecvOpcode.TAKE_DAMAGE, new net.server.channel.handlers.TakeDamageHandler());
            registerHandler(RecvOpcode.MAGIC_ATTACK, new net.server.channel.handlers.MagicDamageHandler());
            registerHandler(RecvOpcode.MOVE_LIFE, new MoveLifeHandler());
            registerHandler(RecvOpcode.MOB_DAMAGE_MOB_FRIENDLY, new net.server.channel.handlers.MobDamageMobFriendlyHandler());
            registerHandler(RecvOpcode.ITEM_MOVE, new ItemMoveHandler());
            registerHandler(RecvOpcode.USE_ITEM, new UseItemHandler());
            registerHandler(RecvOpcode.USE_RETURN_SCROLL, new net.server.channel.handlers.UseReturnScrollHandler());
            registerHandler(RecvOpcode.USE_CASH_ITEM, new UseCashItemHandler());
            registerHandler(RecvOpcode.DISTRIBUTE_AP, new DistributeAPHandler());
            registerHandler(RecvOpcode.AUTO_DISTRIBUTE_AP, new AutoAssignHandler());
            registerHandler(RecvOpcode.DISTRIBUTE_SP, new DistributeSPHandler());
            registerHandler(RecvOpcode.SPECIAL_MOVE, new SpecialMoveHandler());
            registerHandler(RecvOpcode.CANCEL_BUFF, new net.server.channel.handlers.CancelBuffHandler());
            registerHandler(RecvOpcode.ITEM_PICKUP, new ItemPickupHandler());
            registerHandler(RecvOpcode.BEAUTY_ALBUM, new BeautyAlbumHandler());
            registerHandler(RecvOpcode.PLAYER_LOGGEDIN, new PlayerLoggedinHandler());
            registerHandler(RecvOpcode.CHANGE_MAP, new ChangeMapHandler());
            registerHandler(RecvOpcode.CHANGE_CHANNEL, new ChangeChannelHandler());
            registerHandler(RecvOpcode.GENERAL_CHAT, new GeneralchatHandler());
            registerHandler(RecvOpcode.ADMIN_COMMAND, new AdminCommandHandler());
            registerHandler(RecvOpcode.NPC_TALK, new NPCTalkHandler());
            registerHandler(RecvOpcode.NPC_TALK_MORE, new NPCMoreTalkHandler());
            registerHandler(RecvOpcode.NPC_SHOP_ACTION, new net.server.channel.handlers.NpcShopHandler());
            registerHandler(RecvOpcode.REACTOR_HIT, new net.server.channel.handlers.ReactorHitHandler());
            registerHandler(RecvOpcode.STORAGE, new net.server.channel.handlers.StorageHandler());
            registerHandler(RecvOpcode.QUEST_ACTION, new QuestActionHandler());
            registerHandler(RecvOpcode.CRAFTING_REQUEST, new net.server.channel.handlers.CraftingHandler());
            registerHandler(RecvOpcode.USE_CRAFTING_KIT, new net.server.channel.handlers.UseCraftingKitHandler());
            registerHandler(RecvOpcode.MOVE_PLAYER, new MovePlayerHandler());
            registerHandler(RecvOpcode.CHANGE_KEYMAP, new net.server.channel.handlers.KeymapChangeHandler());
            registerHandler(RecvOpcode.QUICKSLOT_CHANGE, new net.server.channel.handlers.QuickslotChangeHandler());
        }
    }
}
