// Credits: NagasakiGG
package net.server.channel.handlers;

import client.CharacterStore;
import client.MapleCharacter;
import client.MapleClient;
import java.sql.Connection;
import java.util.Collections;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.AbstractMaplePacketHandler;
import net.server.channel.ClassicGameSession;
import server.Crafting;
import server.CraftingFactory;
import tools.DatabaseConnection;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.CraftingPackets;
import tools.packets.InventoryPackets;
import tools.packets.StatPackets;

/**
 * CRAFTING_REQUEST (0x02F1, MoopleDEV MakerSkillHandler role). The client opens its crafting window
 * itself; the request is u32 mode:
 * <ul>
 * <li>0 start (writer 1174A50): u32 tab value, u32 recipe ID, u8 use catalyst, u32 count (-1: as many
 * as possible); the client repeats the start for every craft of a batch;</li>
 * <li>3 complete (1172CF0): sent after the recipe's ProcessTimeMS;</li>
 * <li>1 cancel (1174BE0).</li>
 * </ul>
 * The recipe ID is the client key (10 * profession + level) * 1000 + index. Everything is checked and
 * applied at completion in one transaction.
 */
public final class CraftingHandler extends AbstractMaplePacketHandler {

    private static final Logger LOG = Logger.getLogger(CraftingHandler.class.getName());
    private static final int START = 0, CANCEL = 1, COMPLETE = 3;
    /** Tolerance for the client's own process timer. */
    private static final long CLOCK_SLACK_MS = 500;

    /** A started craft waiting for its completion request. */
    public static final class Job {

        final CraftingFactory.Recipe recipe;
        final boolean additive;
        final long startedAt;

        Job(CraftingFactory.Recipe recipe, boolean additive, long startedAt) {
            this.recipe = recipe;
            this.additive = additive;
            this.startedAt = startedAt;
        }
    }

    @Override
    public void handlePacket(SeekableLittleEndianAccessor slea, MapleClient c) {
        final ClassicGameSession s = c.getGameSession();
        run(c, () -> {
            synchronized (s) {
                if (!s.inField()) {
                    return false;
                }
                if (slea.available() < 4) {
                    return false;
                }
                int mode = slea.readInt();
                switch (mode) {
                    case START:
                        return start(s, c.getPlayer(), slea);
                    case COMPLETE:
                        return complete(s, c.getPlayer());
                    case CANCEL:
                        c.getPlayer().setCraftingJob(null);
                        s.getSend().packet(CraftingPackets.result(CraftingPackets.RESET, 0), "local_crafting_cancelled");
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private static boolean start(ClassicGameSession s, MapleCharacter chr, SeekableLittleEndianAccessor slea) throws Exception {
        if (slea.available() != 13) {
            return false;
        }
        int tab = slea.readInt();
        int recipeId = slea.readInt();
        boolean additive = slea.readByte() != 0;
        slea.readInt(); // batch count: the client repeats the start for each craft
        CraftingFactory.Recipe recipe = CraftingFactory.getRecipe(recipeId);
        if (recipe == null) {
            LOG.info("Unknown crafting recipe " + recipeId + " (tab " + tab + ")");
            s.getSend().packet(CraftingPackets.result(CraftingPackets.STARTED, CraftingPackets.FAILED), "local_crafting_refused");
            return true;
        }
        try (Connection connection = DatabaseConnection.getConnection()) {
            Crafting.check(connection, chr.getRecord(), recipe, additive);
        } catch (Crafting.Refused refused) {
            chr.setCraftingJob(null);
            s.getSend().packet(CraftingPackets.result(CraftingPackets.STARTED, CraftingPackets.FAILED), "local_crafting_refused");
            return true;
        }
        // The client crashed once between the start and the end of a craft (KNOWN_ISSUES); the log names the recipe.
        LOG.info("Crafting started: recipe " + recipe.id + " result " + recipe.resultItemId + " catalyst " + additive);
        chr.setCraftingJob(new Job(recipe, additive, System.currentTimeMillis()));
        s.getSend().packet(CraftingPackets.result(CraftingPackets.STARTED, CraftingPackets.OK), "local_crafting_started");
        return true;
    }

    private static boolean complete(ClassicGameSession s, MapleCharacter chr) throws Exception {
        Job job = chr.getCraftingJob();
        chr.setCraftingJob(null);
        if (job == null || System.currentTimeMillis() - job.startedAt + CLOCK_SLACK_MS < job.recipe.processTimeMs) {
            s.getSend().packet(CraftingPackets.result(CraftingPackets.COMPLETED, CraftingPackets.FAILED), "local_crafting_too_early");
            return true;
        }
        CharacterStore.Stored character = chr.getRecord();
        Crafting.Result result;
        try {
            result = DatabaseConnection.inTransaction(
                    connection -> Crafting.craft(connection, character, job.recipe, job.additive,
                            chr.craftingExpPercent(job.recipe.profession, System.currentTimeMillis())));
        } catch (Crafting.Refused refused) {
            s.getSend().packet(CraftingPackets.result(CraftingPackets.COMPLETED, CraftingPackets.FAILED), "local_crafting_refused");
            return true;
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Crafting " + job.recipe.id + " could not be completed", failure);
            s.getSend().packet(CraftingPackets.result(CraftingPackets.COMPLETED, CraftingPackets.FAILED), "local_crafting_failed");
            return true;
        }
        LOG.info("Crafting completed: recipe " + job.recipe.id);
        chr.reloadRecord();
        server.MapleInventoryManipulator.announceChanges(chr.getClient(), result.items);
        if (result.equipmentSlot > 0) {
            s.getSend().packet(InventoryPackets.equipmentAdded(result.equipmentSlot, result.equipmentItemId), "local_crafted_equipment");
        }
        if (result.meso >= 0) {
            s.getSend().packet(StatPackets.meso(result.meso, false), "local_crafting_meso");
        }
        s.getSend().packet(StatPackets.skillUpdates(Collections.singletonMap(result.skillId, result.skillValue)), "local_crafting_exp");
        s.getSend().packet(StatPackets.itemGained(job.recipe.resultItemId, job.recipe.resultCount), "local_crafting_notice");
        s.getSend().packet(CraftingPackets.result(CraftingPackets.COMPLETED, CraftingPackets.OK), "local_crafting_completed");
        return true;
    }
}
