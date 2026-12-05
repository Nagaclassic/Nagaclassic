// Credits: NagasakiGG
package net.server.channel;

import client.CashBalanceStore;
import client.GameRuntimeStore;
import client.MapleClient;
import client.command.ClassicGmCommands;
import constants.ClassicJobs;
import constants.ServerConstants;
import scripting.AbstractScriptManager;
import scripting.npc.NPCScriptManager;
import server.CraftingFactory;
import server.life.MapleMonsterInformationProvider;

/**
 * Server-side authorization and operations exposed to the MapleAdmin script.
 */
public final class MapleAdminActions {

    public static final int NPC = 900001;

    private MapleAdminActions() {
    }

    public static void bind(AbstractScriptManager.Api api, ClassicGameSession session, boolean remote) {
        api.method("canManage", args -> allowed(session, remote)).method("setLevel", args -> {
               require(session, remote);
               session.getPlayer().updateStat(GameRuntimeStore.Column.LEVEL, AbstractScriptManager.number(args, 0, 1, 200));
               return null;
           }).method("getJobChoices", args -> {
               require(session, remote);
               StringBuilder line = new StringBuilder();
               ClassicJobs.available().forEach((id, name) -> line.append("#L").append(id).append('#').append(id)
                                                     .append(" - ").append(name).append("#l\r\n"));
               return line.toString();
           }).method("setJob", args -> {
               require(session, remote);
               int job = (int) AbstractScriptManager.number(args, 0, 0, 65535);
               if (!ClassicJobs.available().containsKey(job)) {
                   throw new IllegalArgumentException("Unknown Classic job");
               }
               setJob(session.getPlayer().getClient(), job);
               return null;
           }).method("warpToStart", args -> {
               require(session, remote);
               java.util.Properties settings = ServerConstants.getProperties();
               session.getPlayer().changeMap(Long.parseLong(settings.getProperty("character.start.map")), Integer.parseInt(settings.getProperty("character.start.portal")));
               return null;
           }).method("getNx", args -> {
               require(session, remote);
               return CashBalanceStore.nx(session.currentCharacter().accountId);
           }).method("grantNx", args -> {
               require(session, remote);
               int amount = (int) AbstractScriptManager.number(args, 0, 1, Integer.MAX_VALUE);
               return CashBalanceStore.grantToGm(session.currentCharacter().accountId, amount);
           }).method("resetExp", args -> {
               require(session, remote);
               session.getPlayer().updateStat(GameRuntimeStore.Column.EXPERIENCE, 0);
               return null;
           }).method("getTestItemMenu", args -> {
               require(session, remote);
               return MapleAdminTestItems.menu();
           }).method("giveTestItems", args -> {
               require(session, remote);
               return MapleAdminTestItems.give(session, (int) AbstractScriptManager.number(args, 0, 0, MapleAdminTestItems.SETS.size() - 1));
           }).method("setCraftingLevel", args -> {
               require(session, remote);
               MapleAdminTestItems.craftingLevel(session, (int) AbstractScriptManager.number(args, 0, 0, CraftingFactory.TOP_LEVEL));
               return null;
           }).method("gainMeso", args -> {
               require(session, remote);
               return MapleAdminTestItems.meso(session, AbstractScriptManager.number(args, 0, 1, Integer.MAX_VALUE));
           }).method("reloadDrops", args -> {
               require(session, remote);
               MapleMonsterInformationProvider.getInstance().clearDrops();
               return null;
           }).method("getCommandsMenu", args -> {
               require(session, remote);
               return ClassicGmCommands.menu();
           }).method("getCommandHelp", args -> {
               require(session, remote);
               ClassicGmCommands[] commands = ClassicGmCommands.values();
               return commands[(int) AbstractScriptManager.number(args, 0, 0, commands.length - 1)].usage();
           });
    }

    /** /job and the job menu: sets the job, or lists the installed ones when it has no skill data. */
    public static void setJob(MapleClient c, long job) throws Exception {
        if (job != ClassicJobs.GAME_MASTER && !ClassicJobs.hasSkillData(job)) {
            NPCScriptManager.speak(c, NPC, "This job is unavailable.\r\nInstalled job IDs: " + ClassicJobs.available()
                    .keySet() + "\r\n" + ClassicGmCommands.JOB.usage());
            return;
        }
        c.getPlayer().updateStat(GameRuntimeStore.Column.JOB, job);
    }

    private static boolean allowed(ClassicGameSession session, boolean remote) throws Exception {
        return session.getPlayer().canUseGmCommands() && (remote || session.npcOnMap(NPC));
    }

    private static void require(ClassicGameSession session, boolean remote) throws Exception {
        if (!allowed(session, remote)) {
            throw new IllegalStateException("MapleAdmin access denied");
        }
    }
}
