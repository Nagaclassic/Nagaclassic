// Credits: NagasakiGG
package client.command;

import client.CharacterStore;
import client.GameRuntimeStore;
import client.MapleClient;
import client.inventory.ClassicEquipment;
import client.inventory.ItemStore;
import java.io.IOException;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.server.channel.MapleAdminActions;
import scripting.npc.NPCScriptManager;
import server.MapleInventoryManipulator;
import server.MapleItemInformationProvider;
import server.WzStringSearch;
import server.life.MapleLifeFactory;
import server.life.MapleMonster;
import server.life.MapleMonsterStats;
import server.maps.MapleMap;
import server.quest.ClassicQuests;
import tools.DatabaseConnection;
import tools.packets.InventoryPackets;
import tools.packets.StatPackets;

/**
 * GM chat commands for quest tests, after MoopleDEV's !item and MoopleEurope's item/mob search:
 * - /item &lt;text&gt; lists item IDs by String.wz name, /item &lt;ID&gt; [count] gives the item.
 * - /mob &lt;text&gt; lists monster IDs by String.wz name.
 * - /killmob &lt;ID&gt; [count] applies kills of that monster as if this GM had killed them: EXP and the quest kill
 *   counters, with the same packets as a real kill (MapleMonster.giveExpToCharacter, ClassicGameSession.monsterReward).
 * - /killall (MoopleDEV !killall) kills the monsters of the GM's map, with EXP, quest kill counters and drops.
 * The caller has checked GM rights; results appear as yellow chat lines.
 */
final class ClassicGmTestCommands {

    /** Lines shown for a name search; longer results end with a hint to refine it. */
    static final int SEARCH_LINES = 30;
    static final int MAX_EQUIPMENT = 24, MAX_KILLS = 999;

    private ClassicGmTestCommands() {
    }

    /** The command for a chat word (/item, !item, ...), or null. */
    static ClassicGmCommands named(String command) {
        ClassicGmCommands known = ClassicGmCommands.named(command);
        return known == ClassicGmCommands.ITEM || known == ClassicGmCommands.MOB || known == ClassicGmCommands.KILL_MOB
                || known == ClassicGmCommands.KILL_ALL ? known : null;
    }

    static void run(MapleClient c, ClassicGmCommands command, String arguments) throws Exception {
        String[] words = arguments.trim().isEmpty() ? new String[0] : arguments.trim().split("\\s+");
        synchronized (c.getGameSession()) {
            switch (command) {
                case ITEM:
                    if (words.length == 0) {
                        usage(c, command);
                    } else if (!words[0].matches("[0-9]+")) {
                        search(c, WzStringSearch.items(), arguments, "item");
                    } else if (words.length <= 2 && (words.length == 1 || words[1].matches("[0-9]{1,5}"))) {
                        giveItem(c, Integer.parseInt(words[0]), words.length == 2 ? Integer.parseInt(words[1]) : 1);
                    } else {
                        usage(c, command);
                    }
                    return;
                case MOB:
                    if (words.length == 0) {
                        usage(c, command);
                    } else {
                        search(c, WzStringSearch.mobs(), arguments, "monster");
                    }
                    return;
                case KILL_MOB:
                    if (words.length >= 1 && words.length <= 2 && words[0].matches("[0-9]{1,7}") && (words.length == 1 || words[1].matches("[0-9]{1,3}"))) {
                        killMob(c, Integer.parseInt(words[0]), words.length == 2 ? Integer.parseInt(words[1]) : 1);
                    } else {
                        usage(c, command);
                    }
                    return;
                case KILL_ALL:
                    if (words.length == 0) {
                        killAll(c);
                    } else {
                        usage(c, command);
                    }
                    return;
                default:
                    throw new IllegalArgumentException("Not a quest test command: " + command);
            }
        }
    }

    private static void usage(MapleClient c, ClassicGmCommands command) throws IOException {
        NPCScriptManager.speak(c, MapleAdminActions.NPC, command.usage());
    }

    private static void say(MapleClient c, String line) throws IOException {
        c.getPlayer().dropMessage(StatPackets.CHAT_YELLOW, line);
    }

    static List<String> searchLines(Map<Integer, String> names, String text, String kind) {
        return Commands.formatSearchLines(WzStringSearch.search(names, text),
                "No " + kind + " name contains \"" + text.trim() + "\".", SEARCH_LINES);
    }

    private static void search(MapleClient c, Map<Integer, String> names, String text, String kind) throws IOException {
        for (String line : searchLines(names, text, kind)) {
            say(c, line);
        }
    }

    private static String itemName(int itemId) throws IOException {
        String name = WzStringSearch.items().get(itemId);
        return name == null ? Integer.toString(itemId) : name + " (" + itemId + ")";
    }

    /** MoopleDEV !item: stackables in one transaction (nothing if they do not fit), equipment piece by piece. */
    private static void giveItem(MapleClient c, int itemId, int count) throws Exception {
        if (count < 1) {
            say(c, "The count must be at least 1.");
            return;
        }
        CharacterStore.Stored character = c.getPlayer().getRecord();
        if (itemId / 1000000 == 1) {
            int slot;
            try {
                slot = ClassicEquipment.slotFor(itemId);
                ClassicEquipment.encode(slot, itemId);
            } catch (IOException unsupported) {
                say(c, "Equipment " + itemId + " is not installed or not supported: " + unsupported.getMessage());
                return;
            }
            int given = 0;
            for (; given < Math.min(count, MAX_EQUIPMENT); given++) {
                GameRuntimeStore.Item item;
                try {
                    item = GameRuntimeStore.giveEquipment(character.accountId, character.id, itemId, slot);
                } catch (GameRuntimeStore.StoreException full) {
                    if (full.reason != GameRuntimeStore.Failure.INVENTORY_FULL) {
                        throw full;
                    }
                    break;
                }
                c.announce(InventoryPackets.equipmentAdded(item.bagSlot, itemId), "local_gm_item_equipment");
            }
            say(c, "Given " + given + " x " + itemName(itemId) + (given < count ? (given < MAX_EQUIPMENT ? "; the equipment inventory is full." : "; at most " + MAX_EQUIPMENT + " pieces at once.") : "."));
            return;
        }
        if (ItemStore.typeOf(itemId) == null) {
            say(c, "Item " + itemId + " cannot be given: cash and pet items are not supported by the item store.");
            return;
        }
        if (MapleItemInformationProvider.getInstance().getItemData(itemId) == null) {
            say(c, "Item " + itemId + " does not exist in Item.wz.");
            return;
        }
        List<ItemStore.Change> changes;
        try {
            changes = DatabaseConnection.inTransaction(connection -> ItemStore.add(
                    connection, character.accountId, character.id, itemId, count, MapleInventoryManipulator.RULES));
        } catch (ItemStore.FullInventoryException full) {
            say(c, count + " x " + itemName(itemId) + " do not fit into the " + full.getMessage() + " inventory; nothing was given.");
            return;
        }
        MapleInventoryManipulator.announceChanges(c, changes);
        say(c, "Given " + count + " x " + itemName(itemId) + ".");
    }

    /** The EXP of all kills is shown once, after the last one; also when a later kill fails. */
    private static void killAll(MapleClient c) throws Exception {
        MapleMap map = c.getPlayer().getMap();
        if (map == null) {
            return;
        }
        long characterId = c.getPlayer().getRecord().id;
        MapleMonster.ExpReward[] total = new MapleMonster.ExpReward[1];
        int killed = 0;
        try {
            killed = map.killAllMonsters(characterId, monster -> {
                MapleMonster.ExpReward reward = MapleMonster.giveExpToCharacter(characterId, monster.template, monster.experience);
                total[0] = total[0] == null ? reward : total[0].merge(reward);
            });
        } finally {
            if (total[0] != null) {
                c.getGameSession().monsterReward(total[0]);
            }
        }
        say(c, killed == 0 ? "There are no monsters on this map." : "Killed " + killed + " monsters: " + total[0].experience + " EXP"
                + (total[0].levelsGained > 0 ? ", +" + total[0].levelsGained + " level(s)" : "") + ".");
    }

    /** Kills of a monster template without a monster on the map: EXP, level rewards and quest kill counts. */
    private static void killMob(MapleClient c, int templateId, int count) throws Exception {
        String name = WzStringSearch.mobs().get(templateId);
        if (name == null && !provider.MapleDataProviderFactory.hasImage("Mob.wz", String.format(java.util.Locale.ROOT, "%07d.img", templateId))) {
            say(c, "Monster " + templateId + " does not exist in String.wz/Mob.img or Mob.wz.");
            return;
        }
        if (count < 1 || count > MAX_KILLS) {
            say(c, "The count must be between 1 and " + MAX_KILLS + ".");
            return;
        }
        // Unsupported templates (skeleton, patrol, ...) cannot spawn here but still count for quests, without EXP.
        MapleMonsterStats stats = MapleLifeFactory.getMonsterStats(templateId);
        MapleMonster.ExpReward reward = MapleMonster.giveExpToCharacter(c.getPlayer().getRecord().id, templateId, stats.getExp(), count);
        c.getGameSession().monsterReward(reward);
        String label = (name == null ? "Monster" : name) + " (" + templateId + ")";
        say(c, "Killed " + count + " x " + label + ": " + reward.experience + " EXP" + (reward.levelsGained > 0 ? ", +" + reward.levelsGained + " level(s)" : "") + ".");
        if (reward.quests.isEmpty()) {
            say(c, "No started quest counts this monster (or its count is already reached).");
        }
        for (ClassicQuests.Progress quest : reward.quests) {
            say(c, "Quest " + quest.questId + questProgress(quest, templateId));
        }
    }

    /**
     * " "Name": 5/10" for the killed monster. Progress.data holds one 3-digit count per Check/1/mob entry in
     * WZ order (ClassicQuests.monsterData), the order of the entries 0, 1, 2, ...
     */
    private static String questProgress(ClassicQuests.Progress progress, int templateId) {
        try {
            server.quest.MapleQuest quest = server.quest.MapleQuest.getInstance(progress.questId);
            if (quest == null) {
                return "";
            }
            String name = quest.name();
            String line = name == null || name.isEmpty() ? "" : " \"" + name + "\"";
            for (int entry = 0; (entry + 1) * 3 <= progress.data.length(); entry++) {
                String id = quest.text("Check/1/mob/" + entry + "/id");
                if (id == null || id.isEmpty()) {
                    break;
                }
                if (Integer.parseInt(id.trim()) == templateId) {
                    return line + ": " + Integer.parseInt(progress.data.substring(entry * 3, entry * 3 + 3)) + "/" + quest.text("Check/1/mob/" + entry + "/count").trim();
                }
            }
            return line + ": kill count updated.";
        } catch (IOException | RuntimeException unavailable) {
            return ": kill count updated.";
        }
    }
}
