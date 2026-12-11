/**
 * Original MoopleDEV authors:
 *
 * @author Matze
 */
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
package scripting.npc;

import client.CharacterStore;
import client.GuildStore;
import client.MesoStore;
import client.MapleCharacter;
import java.io.IOException;
import net.server.channel.ClassicGameSession;
import net.server.channel.MapleAdminActions;
import net.server.guild.MapleGuild;
import net.server.world.World;
import scripting.AbstractScriptDialogue;
import scripting.AbstractScriptManager;
import scripting.PlayerScriptApi;
import scripting.quest.QuestConversationData;
import server.quest.Citizenship;
import server.quest.ClassicQuests;
import tools.DatabaseConnection;
import tools.packets.FieldPackets;
import tools.packets.NpcPackets;
import tools.packets.StatPackets;

/**
 * One NPC conversation, as MoopleDEV's NPCConversationManager: the script's "cm" binding (prompts, player
 * API, quest helpers, GM tools for the Maple Administrator) and its start/action callbacks.
 */
public final class NPCConversationManager extends AbstractScriptDialogue {

    private final AbstractScriptManager script;

    public NPCConversationManager(ClassicGameSession session, int npc, boolean remoteAdmin) throws Exception {
        this(session, npc, AbstractScriptManager.Kind.NPC, Integer.toString(npc), remoteAdmin);
    }

    public NPCConversationManager(ClassicGameSession session, int npc, AbstractScriptManager.Kind kind, String scriptName, boolean remoteAdmin) throws Exception {
        super(session, npc);
        AbstractScriptManager.Api api = bindPrompts(PlayerScriptApi.create(session, this::dispose));
        api.method("getNpc", args -> npc);
        api.method("getNpcName", args -> server.life.MapleLifeFactory.getNPCName(npc));
        api.method("openShop", args -> {
            int shopId = args.length == 0 ? npc : (int) AbstractScriptManager.number(args, 0, 1, Integer.MAX_VALUE);
            return session.getPlayer().openShop(shopId);
        });
        if (kind == AbstractScriptManager.Kind.NPC && npc == MapleAdminActions.NPC) {
            MapleAdminActions.bind(api, session, remoteAdmin);
        }
        if (kind == AbstractScriptManager.Kind.NPC) {
            QuestConversationData.bind(api, npc, session);
            bindCitizenship(api);
            bindGuild(api);
        }
        script = AbstractScriptManager.open(kind, scriptName, "cm", api);
    }

    /** Guild Headquarters (Mariel 113, Inky 114): the contract dialogues of the guild packet. */
    private void bindGuild(AbstractScriptManager.Api api) {
        api.method("getGuildCreationCost", args -> MapleGuild.CREATE_GUILD_COST);
        api.method("getGuildEmblemCost", args -> MapleGuild.CHANGE_EMBLEM_COST);
        api.method("getGuildRandomEmblemCost", args -> MapleGuild.RANDOM_EMBLEM_COST);
        api.method("getGuildMinLevel", args -> MapleGuild.CREATE_GUILD_MIN_LEVEL);
        api.method("getGuildMaxCapacity", args -> GuildStore.MAX_CAPACITY);
        api.method("getGuildTagDays", args -> MapleGuild.TAG_DAYS);
        api.method("getGuildCapacity", args -> {
            GuildStore.Guild guild = MapleGuild.guild(session.currentCharacter().id);
            return guild == null ? 0 : guild.capacity;
        });
        api.method("getGuildMemberCount", args -> {
            GuildStore.Guild guild = MapleGuild.guild(session.currentCharacter().id);
            return guild == null ? 0 : guild.members.size();
        });
        api.method("getGuildExpansionCost", args -> {
            GuildStore.Guild guild = MapleGuild.guild(session.currentCharacter().id);
            return guild == null ? 0 : MapleGuild.expansionCost(guild.capacity);
        });
        api.method("getGuildTagCost", args -> {
            GuildStore.Guild guild = MapleGuild.guild(session.currentCharacter().id);
            return guild == null ? 0 : MapleGuild.tagCost(guild.capacity);
        });
        api.method("isGuildMaster", args -> {
            GuildStore.Guild guild = MapleGuild.guild(session.currentCharacter().id);
            return guild != null && guild.leader == session.currentCharacter().id;
        });
        api.method("hasGuildEmblemPermission", args -> {
            long id = session.currentCharacter().id;
            GuildStore.Guild guild = MapleGuild.guild(id);
            GuildStore.Member member = guild == null ? null : guild.member(id);
            return member != null && (member.rank == GuildStore.RANK_MASTER
                    || (guild.rankPerms(member.rank) & GuildStore.PERM_EMBLEM) != 0);
        });
        api.method("hasGuildEmblem", args -> {
            GuildStore.Guild guild = MapleGuild.guild(session.currentCharacter().id);
            return guild != null && guild.logo != 0;
        });
        api.method("showGuildCreation", args -> {
            MapleGuild.offerCreation(session);
            return null;
        });
        api.method("showGuildDissolve", args -> {
            MapleGuild.offerDissolve(session);
            return null;
        });
        api.method("showGuildExpansion", args -> {
            MapleGuild.offerExpansion(session);
            return null;
        });
        api.method("showGuildEmblem", args -> {
            MapleGuild.offerEmblem(session);
            return null;
        });
        api.method("showGuildRandomEmblem", args -> {
            MapleGuild.offerRandomEmblem(session);
            return null;
        });
        api.method("showGuildEmblemDelete", args -> {
            MapleGuild.offerDeleteEmblem(session);
            return null;
        });
        api.method("showGuildTag", args -> {
            MapleGuild.offerTag(session);
            return null;
        });
    }

    private void bindCitizenship(AbstractScriptManager.Api api) {
        api.method("citizenshipShopPrice", args -> {
            int town = (int) AbstractScriptManager.number(args, 0, Citizenship.HENESYS, Citizenship.KERNING);
            int basePrice = (int) AbstractScriptManager.number(args, 1, 0, Integer.MAX_VALUE);
            return Citizenship.discountedShopPrice(
                    Citizenship.loadAccount(session.currentCharacter().accountId), town, basePrice);
        });
        api.method("getCitizenshipTown", args -> Citizenship.loadAccount(session.currentCharacter().accountId).activeTown());
        api.method("getCitizenshipStatus", args -> {
            int town = (int) AbstractScriptManager.number(args, 0, Citizenship.HENESYS, Citizenship.KERNING);
            return Citizenship.loadAccount(session.currentCharacter().accountId).state(town);
        });
        api.method("getCitizenshipGrade", args -> {
            int town = (int) AbstractScriptManager.number(args, 0, Citizenship.HENESYS, Citizenship.KERNING);
            return Citizenship.loadAccount(session.currentCharacter().accountId).grade(town);
        });
        api.method("citizenshipTownName", args -> Citizenship.townName((int) AbstractScriptManager.number(args, 0, Citizenship.HENESYS, Citizenship.KERNING)));
        api.method("citizenshipGradeName", args -> Citizenship.gradeName((int) AbstractScriptManager.number(args, 0, 0, Citizenship.MAX_GRADE)));
        api.method("citizenshipClerkStart", args -> {
            int town = (int) AbstractScriptManager.number(args, 0, Citizenship.HENESYS, Citizenship.KERNING);
            return startCitizenshipClerk(town, AbstractScriptManager.text(args, 1));
        });
        api.method("citizenshipClerkAction", args -> {
            int town = (int) AbstractScriptManager.number(args, 0, Citizenship.HENESYS, Citizenship.KERNING);
            int mode = (int) AbstractScriptManager.number(args, 1, -1, 255);
            int type = (int) AbstractScriptManager.number(args, 2, 0, 255);
            int selection = (int) AbstractScriptManager.number(args, 3, -1, Integer.MAX_VALUE);
            return stepCitizenshipClerk(town, mode, type, selection);
        });
    }

    private Object startCitizenshipClerk(int town, String greeting) throws Exception {
        Citizenship.State state = Citizenship.loadAccount(session.currentCharacter().accountId);
        int townState = state.state(town);
        int activeTown = state.activeTown();
        int grade = state.grade(town);
        String townName = Citizenship.townName(town);
        StringBuilder text = new StringBuilder(greeting).append("#b");
        if (townState == 0 && activeTown == 0) {
            text.append("\r\n#L1#Become a citizen of ").append(townName).append("#l");
        } else if (townState == 0 && activeTown != 0) {
            text.append("\r\n#L2#Transfer citizenship to ").append(townName).append(" (100,000 mesos)#l");
        } else if (townState == 1) {
            if (grade < Citizenship.MAX_GRADE) {
                text.append("\r\n#L5#Apply for citizenship promotion#l");
            }
            text.append("\r\n#L3#Renounce citizenship#l");
        } else if (townState == 2) {
            text.append("\r\n#L6#Reactivate citizenship#l");
        }
        text.append("\r\n#L4#Check citizenship status#l#k");
        return menu(text.toString());
    }

    private Object stepCitizenshipClerk(int town, int mode, int type, int selection) throws Exception {
        if (NpcPackets.isCitizenshipContract(type)) {
            if (mode != 1) {
                dispose();
                return null;
            }
            executeCitizenshipContract(type, town);
            return null;
        }
        if (type == NpcPackets.CITIZENSHIP_CONTRACT_RESULT || mode != 1) {
            dispose();
            return null;
        }
        CharacterStore.Stored chr = session.currentCharacter();
        Citizenship.State state = Citizenship.loadAccount(chr.accountId);
        int townState = state.state(town);
        int activeTown = state.activeTown();
        int grade = state.grade(town);
        if (selection == 1 && townState == 0 && activeTown == 0) {
            if (chr.runtime.level < Citizenship.MIN_JOIN_LEVEL) {
                say("You need to be at least Level " + Citizenship.MIN_JOIN_LEVEL + " to apply for citizenship.", false, false);
                dispose();
                return null;
            }
            openCitizenshipContract(NpcPackets.CITIZENSHIP_OATH, town, chr, state);
        } else if (selection == 2 && townState == 0 && activeTown != 0 && activeTown != town) {
            if (chr.runtime.level < Citizenship.MIN_JOIN_LEVEL) {
                say("You need to be at least Level " + Citizenship.MIN_JOIN_LEVEL + " to transfer your citizenship.", false, false);
                dispose();
                return null;
            }
            if (MesoStore.meso(chr.id) < Citizenship.TRANSFER_FEE_MESOS) {
                say("You need 100,000 mesos to transfer your citizenship.", false, false);
                dispose();
                return null;
            }
            openCitizenshipContract(NpcPackets.CITIZENSHIP_TRANSFER, town, chr, state);
        } else if (selection == 3 && townState == 1) {
            openCitizenshipContract(NpcPackets.CITIZENSHIP_RENOUNCE, town, chr, state);
        } else if (selection == 4) {
            String townName = Citizenship.townName(town);
            String statusText = townState == 1 ? "Active" : (townState == 2 ? "Inactive" : "None");
            StringBuilder msg = new StringBuilder();
            msg.append("#e").append(townName).append(" Citizenship#n\r\n");
            msg.append("Active Citizenship: ").append(activeTown > 0 ? Citizenship.townName(activeTown) : "None").append("\r\n");
            msg.append(townName).append(" Status: ").append(statusText).append("\r\n");
            if (grade > 0) {
                msg.append("Grade: ").append(grade).append(" (").append(Citizenship.gradeName(grade)).append(")\r\n");
                if (grade < Citizenship.MAX_GRADE) {
                    msg.append("Contribution: ").append(state.contribution(town))
                            .append(" / ").append(Citizenship.thresholdForGrade(grade + 1)).append("\r\n");
                    msg.append("Next Promotion Required Level: ")
                            .append(Citizenship.levelForGrade(grade + 1)).append("\r\n");
                } else {
                    msg.append("Contribution: ").append(state.contribution(town)).append(" (Maximum Grade)\r\n");
                }
            }
            say(msg.toString(), false, false);
            dispose();
        } else if (selection == 5 && townState == 1 && grade < Citizenship.MAX_GRADE) {
            if (Citizenship.canPromote(state, town, chr.runtime.level)) {
                openCitizenshipContract(NpcPackets.CITIZENSHIP_GRADE_UPDATE, town, chr, state);
                return null;
            }
            int nextGrade = grade + 1;
            say("To promote to #b" + Citizenship.gradeName(nextGrade) + " (Grade " + nextGrade + ")#k, you need Level #b"
                    + Citizenship.levelForGrade(nextGrade) + "#k and #b" + Citizenship.thresholdForGrade(nextGrade)
                    + "#k contribution points (current: Lv " + chr.runtime.level + ", "
                    + state.contribution(town) + ").", false, false);
            dispose();
        } else if (selection == 6 && townState == 2) {
            // Reactivate 0x45 omitted: fee schedule unconfirmed in client/WZ/MeowDB.
            say("Reactivating a previous citizenship is currently unavailable.", false, false);
            dispose();
        } else {
            dispose();
        }
        return null;
    }

    private void openCitizenshipContract(int contractType, int town, CharacterStore.Stored chr,
            Citizenship.State state) throws IOException {
        byte[] packet;
        if (contractType == NpcPackets.CITIZENSHIP_OATH) {
            packet = NpcPackets.citizenshipOath(npc, town, chr.id);
        } else if (contractType == NpcPackets.CITIZENSHIP_TRANSFER) {
            packet = NpcPackets.citizenshipTransfer(npc, town, state.activeTown(), chr.id);
        } else if (contractType == NpcPackets.CITIZENSHIP_RENOUNCE) {
            packet = NpcPackets.citizenshipRenounce(npc, town, state.grade(town), chr.id);
        } else if (contractType == NpcPackets.CITIZENSHIP_GRADE_UPDATE) {
            packet = NpcPackets.citizenshipGradeUpdate(npc, town, state.grade(town) + 1, chr.id);
        } else {
            throw new IllegalArgumentException("Unsupported citizenship contract type: " + contractType);
        }
        contract(contractType, packet);
    }

    private void executeCitizenshipContract(int contractType, int town) throws Exception {
        synchronized (session) {
            CharacterStore.Stored chr = session.currentCharacter();
            Citizenship.ContractResult committed = DatabaseConnection.inOptionalTransaction(c -> {
                Citizenship.ContractResult result = Citizenship.applyContract(
                        c, contractType, chr.id, chr.accountId, town, chr.runtime.level, System.currentTimeMillis());
                return result.accepted ? result : null;
            });
            boolean accepted = committed != null;
            if (accepted) {
                session.getSend().packet(ClassicQuests.questRecordExPacket(
                        (int) Citizenship.RECORD_ID, committed.state.format()), "local_quest_record_ex");
                if (committed.meso >= 0) {
                    session.getSend().packet(StatPackets.meso(committed.meso, false), "local_meso");
                }
                if (contractType == NpcPackets.CITIZENSHIP_OATH || contractType == NpcPackets.CITIZENSHIP_TRANSFER) {
                    session.getSend().packet(FieldPackets.showEffect(FieldPackets.CITIZENSHIP_GET),
                            "local_citizenship_effect");
                } else if (contractType == NpcPackets.CITIZENSHIP_GRADE_UPDATE) {
                    session.getSend().packet(FieldPackets.showEffect(FieldPackets.CITIZENSHIP_GRADE_UP),
                            "local_citizenship_effect");
                    if (committed.grade == Citizenship.MAX_GRADE) {
                        // StringPool[6079] (18.11)
                        byte[] cheer = StatPackets.chatMessage(StatPackets.CHAT_YELLOW,
                                String.format("Let us all congratulate %s for becoming a Citizen of Honor in %s!",
                                        chr.name, Citizenship.townName(town)));
                        session.getSend().packet(cheer, "local_citizenship_cheer");
                        for (MapleCharacter online : World.getInstance(0).getPlayerStorage().getAllCharacters()) {
                            ClassicGameSession recipient = online.getClient().getGameSession();
                            if (recipient == null || recipient == session || recipient.isInCashShop()) {
                                continue;
                            }
                            try {
                                recipient.getSend().packet(cheer, "local_citizenship_cheer");
                            } catch (IOException unavailable) {
                                /* A closing recipient cannot interrupt the promoted citizen. */
                            }
                        }
                    }
                }
            }
            contractResult(contractType, accepted);
        }
    }

    public boolean exists() {
        return script != null;
    }

    public boolean open(String entry) throws Exception {
        script.call(entry);
        return pending();
    }

    @Override
    protected void action(int mode, int type, Number selection) throws Exception {
        if (script.has("action")) {
            script.call("action", mode, type, selection);
        }
    }
}
