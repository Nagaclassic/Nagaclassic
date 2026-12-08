// Credits: NagasakiGG
package net.server.channel.handlers;

import client.AccountStore;
import client.CharacterStore;
import client.GameRuntimeStore;
import client.MapleCharacter;
import client.MapleClient;
import client.Skill;
import client.SkillFactory;
import client.command.ClassicGmTestCommands;
import client.command.Commands;
import client.inventory.ClassicEquipment;
import constants.GmCommandId;
import java.io.IOException;
import java.util.Collections;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import net.server.channel.MapleAdminActions;
import net.server.world.World;
import scripting.npc.NPCScriptManager;
import server.MapleItemInformationProvider;
import server.maps.ClassicMaps;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.NpcPackets;
import tools.packets.StatPackets;

/**
 * The client's own GM command packet (MoopleDEV AdminCommandHandler): u32 command (GmCommandId), then its arguments.
 */
public final class AdminCommandHandler extends AbstractMaplePacketHandler {

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        run(c, () -> {
            execute(slea, c);
            return true;
        });
    }

    private static void execute(SeekableLittleEndianAccessor slea, MapleClient c) throws Exception {
        MapleCharacter chr = c.getPlayer();
        if (!chr.canUseGmCommands() || c.getGameSession().isInCashShop()) {
            // Ignored silently. The ADMIN_COMMAND sender 18E7B6C sets the request latch (CWvsContext+2290), so the
            // first STAT_CHANGED flag releases it (2D63942 -> 2CD9970(0)).
            c.announce(StatPackets.abilityStats(chr.getRecord().runtime, 0), "local_gm_command_ignored");
            return;
        }
        if (slea.available() < 4) {
            throw new IOException("Truncated GM subcommand");
        }
        int command = slea.readInt();
        switch (command) {
            case GmCommandId.SET_APPEARANCE:
                appearance(c, integerArgument(slea));
                return;
            case GmCommandId.SEND_CHARACTER:
                {
                    CharacterStore.Stored target = target(readString(slea, 12));
                    long map = integerArgument(slea);
                    ClassicMaps.load(map).portal(0);
                    ClassicGameSession online = World.getInstance(0).getGameSession(target.id);
                    if (online != null) {
                        online.warp(map, 0);
                    } else {
                        CharacterStore.move(target.accountId, target.id, map, 0);
                    }
                    return;
                }
            case GmCommandId.CHASE_CHARACTER:
                {
                    CharacterStore.Stored target = target(readString(slea, 12));
                    requireAvailable(slea, 0);
                    chr.changeMap(target.map, target.portal);
                    return;
                }
            case GmCommandId.CREATE_EQUIPMENT:
                createItem(slea, c);
                return;
            case GmCommandId.GRANT_EXP:
                {
                    if (slea.available() < 10) {
                        throw new IOException("Truncated experience command");
                    }
                    long amount = slea.readLong();
                    readString(slea, 256);
                    requireAvailable(slea, 0);
                    if (amount < 0) {
                        throw new IOException("Invalid experience grant");
                    }
                    chr.updateStat(GameRuntimeStore.Column.EXPERIENCE, Math.addExact(chr.getRecord().runtime.experience, amount));
                    return;
                }
            case GmCommandId.SET_JOB:
                MapleAdminActions.setJob(c, integerArgument(slea));
                return;
            case GmCommandId.SET_LEVEL:
                chr.updateStat(GameRuntimeStore.Column.LEVEL, integerArgument(slea));
                return;
            case GmCommandId.SET_STR:
                chr.updateStat(GameRuntimeStore.Column.STR, integerArgument(slea));
                return;
            case GmCommandId.SET_DEX:
                chr.updateStat(GameRuntimeStore.Column.DEX, integerArgument(slea));
                return;
            case GmCommandId.SET_INT:
                chr.updateStat(GameRuntimeStore.Column.INT, integerArgument(slea));
                return;
            case GmCommandId.SET_LUK:
                chr.updateStat(GameRuntimeStore.Column.LUK, integerArgument(slea));
                return;
            case GmCommandId.SET_HP:
            case GmCommandId.SET_MAX_HP:
                chr.updateStat(GameRuntimeStore.Column.HP, integerArgument(slea));
                return;
            case GmCommandId.SET_MP:
            case GmCommandId.SET_MAX_MP:
                chr.updateStat(GameRuntimeStore.Column.MP, integerArgument(slea));
                return;
            case GmCommandId.GRANT_AP:
                {
                    int delta = slea.readInt();
                    requireAvailable(slea, 0);
                    long updated = Math.max(0L, Math.min(GameRuntimeStore.MAX_STAT, (long) chr.getRecord().runtime.abilityPoints + delta));
                    chr.updateStat(GameRuntimeStore.Column.AP, updated);
                    return;
                }
            case GmCommandId.MASTER_ALL_SKILLS:
                requireAvailable(slea, 0);
                Commands.maxSkills(c);
                return;
            case GmCommandId.SET_SKILL:
                {
                    int skillId = slea.readInt();
                    int requested = slea.readInt();
                    requireAvailable(slea, 0);
                    Skill skill = SkillFactory.getSkill(skillId);
                    if (skill == null) {
                        NPCScriptManager.speak(c, MapleAdminActions.NPC, "Unknown skill ID: " + skillId + ".");
                        return;
                    }
                    int level = Math.max(0, Math.min(skill.getMaxLevel(), requested));
                    synchronized (c.getGameSession()) {
                        GameRuntimeStore.Snapshot state = GameRuntimeStore.setSkill(chr.getAccountID(), chr.getId(), skillId, level);
                        chr.reloadRecord();
                        c.announce(StatPackets.skillUpdates(Collections.singletonMap(skillId, level)), "local_gm_set_skill");
                        c.announce(StatPackets.skillPoints(state), "local_skill_points");
                    }
                    return;
                }
            case GmCommandId.RESTORE:
                requireAvailable(slea, 0);
                chr.heal(GameRuntimeStore.MAX_VITAL, GameRuntimeStore.MAX_VITAL);
                return;
            case GmCommandId.KILL_ALL_MOBS:
                requireAvailable(slea, 0);
                ClassicGmTestCommands.killAll(c);
                return;
            case GmCommandId.FORCE_DISCONNECT:
                requireAvailable(slea, 0);
                c.announce(NpcPackets.policeBlock(NpcPackets.POLICE_SUSPICIOUS_ACTIVITY), "local_police_disconnect");
                c.disconnect();
                return;
            case GmCommandId.BLOCK_CHARACTER:
                {
                    String targetName = readString(slea, 64).trim();
                    int reason = slea.readInt();
                    int hours = slea.readInt();
                    requireAvailable(slea, 0);
                    blockCharacter(c, targetName, reason, hours);
                    return;
                }
            case GmCommandId.TOGGLE_COOLDOWN:
                if (integerArgument(slea) != 0) {
                    throw new IOException("Unexpected cooldown argument");
                }
                synchronized (c.getGameSession()) {
                    GameRuntimeStore.mutate(chr.getRecord().accountId, chr.getRecord().id, GameRuntimeStore.Column.NOCOOLTIME, chr.getRecord().runtime.noCooldown ? 0 : 1);
                    chr.reloadRecord();
                }
                NPCScriptManager.speak(c, MapleAdminActions.NPC, chr.getRecord().runtime.noCooldown ? "Cooldown override enabled." : "Cooldown override disabled.");
                return;
            default:
                // Client 335 (/setimmune @ 0x142057370) sets no request latch and awaits no reply; ignore without disconnect.
                return;
        }
    }

    private static CharacterStore.Stored target(String name) throws Exception {
        CharacterStore.Stored result = CharacterStore.findByName(name);
        if (result == null) {
            throw new IOException("Character not found");
        }
        return result;
    }

    /** /block (0x0189 sub=440 @ 0x142060C90): stores temporary block in accounts and kicks online target. */
    private static void blockCharacter(MapleClient gm, String targetName, int reason, int hours) throws Exception {
        if (reason < 1 || reason > 16 || hours < 1 || hours > 24) {
            NPCScriptManager.speak(gm, MapleAdminActions.NPC, "Usage: /block <character name> <reason 1-16> <hours 1-24>");
            return;
        }
        CharacterStore.Stored target = targetName.matches("[A-Za-z0-9]{3,12}") ? CharacterStore.findByName(targetName) : null;
        if (target == null) {
            NPCScriptManager.speak(gm, MapleAdminActions.NPC, "Character not found: " + targetName + ".");
            return;
        }
        if (target.accountId == gm.getPlayer().getAccountID()) {
            NPCScriptManager.speak(gm, MapleAdminActions.NPC, "You cannot block your own account.");
            return;
        }
        long untilMillis = System.currentTimeMillis() + hours * 3_600_000L;
        String evidence = "Blocked by GM " + gm.getPlayer().getName() + " (reason=" + reason + ", hours=" + hours + ")";
        String message = "Blocked for " + hours + " hour(s) (Reason #" + reason + ").";
        AccountStore.tempBan(target.accountId, evidence, message, reason, untilMillis);
        for (MapleCharacter online : World.getInstance(0).getPlayerStorage().getAllCharacters()) {
            if (online.getAccountID() == target.accountId) {
                online.getClient().disconnect();
            }
        }
        NPCScriptManager.speak(gm, MapleAdminActions.NPC, "Blocked " + target.name + " for " + hours + " hour(s) (reason " + reason + ").");
    }

    private static void createItem(SeekableLittleEndianAccessor slea, MapleClient c) throws Exception {
        if (slea.available() < 9) {
            throw new IOException("Truncated create command");
        }
        long item = Integer.toUnsignedLong(slea.readInt());
        // Native reason.
        readString(slea, 256);
        int hasOption = slea.readByte() & 255;
        if (hasOption > 1) {
            throw new IOException("Invalid create option flag");
        }
        if (hasOption == 1 && !readString(slea, 64).equals("1")) {
            throw new IOException("Equipment is granted one item at a time");
        }
        // Original command.
        readString(slea, 256);
        requireAvailable(slea, 0);
        int slot = ClassicEquipment.slotFor((int) item);
        ClassicEquipment.encode(slot, (int) item);
        GameRuntimeStore.giveEquipment(c.getPlayer().getRecord().accountId, c.getPlayer().getRecord().id, (int) item, slot);
        c.getGameSession().refreshField();
    }

    private static void appearance(MapleClient c, long value) throws Exception {
        if (value > Integer.MAX_VALUE) {
            throw new IOException("Invalid appearance ID");
        }
        CharacterStore.Appearance field;
        if (value <= 255 && MapleItemInformationProvider.getInstance().hasCharacterAsset(null, 2000 + value)) {
            field = CharacterStore.Appearance.SKIN;
        } else if (appearanceAsset("Face", value)) {
            field = CharacterStore.Appearance.FACE;
        } else if (appearanceAsset("Hair", value)) {
            field = CharacterStore.Appearance.HAIR;
        } else {
            throw new IOException("Appearance asset not found");
        }
        CharacterStore.gmAppearance(c.getPlayer().getRecord().accountId, c.getPlayer().getRecord().id, field, (int) value);
        c.getGameSession().refreshField();
    }

    private static boolean appearanceAsset(String group, long value) {
        return MapleItemInformationProvider.getInstance().hasCharacterAsset(group, value);
    }

    private static long integerArgument(SeekableLittleEndianAccessor slea) throws IOException {
        requireAvailable(slea, 4);
        return Integer.toUnsignedLong(slea.readInt());
    }
}
