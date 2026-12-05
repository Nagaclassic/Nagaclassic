// Credits: NagasakiGG
package client.command;

import client.GameRuntimeStore;
import client.MapleClient;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.server.channel.MapleAdminActions;
import scripting.npc.NPCScriptManager;
import server.maps.ClassicMaps;
import server.maps.MapSearch;
import tools.packets.StatPackets;

/**
 * GM commands typed into the chat (MoopleDEV client.command.Commands). The commands the client sends as its own GM
 * packet are in AdminCommandHandler. A command of a non-GM is ignored silently, as in MoopleDEV.
 */
public final class Commands {

    /** Lines shown for /m &lt;text&gt;; longer results end with a hint to refine the search. */
    static final int MAP_SEARCH_LINES = 30;

    private Commands() {
    }

    /** Runs the chat line if it is a command; false when it is ordinary chat. A line starting with "/" is never chat. */
    public static boolean execute(MapleClient c, String text) throws Exception {
        String[] parts = text.trim().split("\\s+", 2);
        String command = parts[0].toLowerCase(Locale.ROOT);
        if (ClassicGmCommands.named(command) == ClassicGmCommands.HELP) {
            if (c.getPlayer().canUseGmCommands()) {
                help(c, parts.length == 2 ? parts[1] : "");
            }
            return true;
        }
        if (command.equals("/admin") || command.equals("!admin")) {
            if (c.getPlayer().canUseGmCommands()) {
                if (parts.length != 1) {
                    NPCScriptManager.speak(c, MapleAdminActions.NPC, ClassicGmCommands.ADMIN.usage());
                } else if (!NPCScriptManager.start(c, MapleAdminActions.NPC, "start", true)) {
                    NPCScriptManager.speak(c, MapleAdminActions.NPC, "The MapleAdmin script is missing.");
                }
            }
            return true;
        }
        if (command.equals("/gmoff") || command.equals("!gmoff")) {
            if (c.getPlayer().canUseGmCommands()) {
                if (parts.length == 1) {
                    disableGm(c);
                } else {
                    NPCScriptManager.speak(c, MapleAdminActions.NPC, ClassicGmCommands.GM_OFF.usage());
                }
            }
            return true;
        }
        if (command.equals("/maxskills") || command.equals("!maxskills")) {
            if (c.getPlayer().canUseGmCommands()) {
                if (parts.length == 1) {
                    maxSkills(c);
                } else {
                    NPCScriptManager.speak(c, MapleAdminActions.NPC, ClassicGmCommands.MAX_SKILLS.usage());
                }
            }
            return true;
        }
        if (command.equals("/m") || command.equals("/map") || command.equals("!map")) {
            if (!c.getPlayer().canUseGmCommands()) {
                return true;
            }
            if (parts.length != 2) {
                NPCScriptManager.speak(c, MapleAdminActions.NPC, ClassicGmCommands.MAP.usage());
                return true;
            }
            String target = parts[1].trim();
            if (!target.matches("[0-9]+")) {
                searchMaps(c, target);
                return true;
            }
            long map = Long.parseLong(target);
            ClassicMaps.load(map).portal(0);
            c.getPlayer().changeMap(map, 0);
            return true;
        }
        ClassicGmCommands questTest = ClassicGmTestCommands.named(command);
        if (questTest != null) {
            if (c.getPlayer().canUseGmCommands()) {
                ClassicGmTestCommands.run(c, questTest, parts.length == 2 ? parts[1] : "");
            }
            return true;
        }
        if (command.startsWith("/")) {
            ClassicGmCommands known = ClassicGmCommands.named(command);
            if (known != null && parts.length == 1 && c.getPlayer().canUseGmCommands()) {
                NPCScriptManager.speak(c, MapleAdminActions.NPC, known.usage());
            }
            return true;
        }
        return false;
    }

    /**
     * /m &lt;text&gt;: the matching maps (MapSearch).
     * - Exactly one match: the GM moves there, as with /m &lt;map ID&gt;.
     * - Otherwise the matches are listed as yellow lines in this GM's chat log.
     */
    private static void searchMaps(MapleClient c, String text) throws Exception {
        List<Long> ids = MapSearch.searchIds(text);
        if (ids.size() == 1) {
            long map = ids.get(0);
            try {
                ClassicMaps.load(map).portal(0);
            } catch (IOException missing) {
                c.getPlayer().dropMessage(StatPackets.CHAT_YELLOW, MapSearch.line(map) + " (not loadable: " + missing.getMessage() + ")");
                return;
            }
            c.getPlayer().changeMap(map, 0);
            return;
        }
        for (String line : mapSearchLines(text)) {
            c.getPlayer().dropMessage(StatPackets.CHAT_YELLOW, line);
        }
    }

    static List<String> mapSearchLines(String text) throws IOException {
        return formatSearchLines(MapSearch.search(text), "No map name contains \"" + text + "\".", MAP_SEARCH_LINES);
    }

    static List<String> formatSearchLines(List<String> found, String emptyMessage, int limit) {
        List<String> lines = new ArrayList<>();
        if (found.isEmpty()) {
            lines.add(emptyMessage);
            return lines;
        }
        lines.addAll(found.subList(0, Math.min(limit, found.size())));
        if (found.size() > limit) {
            lines.add((found.size() - limit) + " more, refine the search.");
        }
        return lines;
    }

    /**
     * /gmoff: the character plays as a non-GM until the connection ends (relog restores GM).
     * - Nothing is stored; accounts and characters keep their GM values.
     * - The character re-enters its map (SET_FIELD with the character data), so the field is rebuilt.
     */
    private static void disableGm(MapleClient c) throws Exception {
        c.getPlayer().disableGm();
        c.getGameSession().refreshField();
        c.getPlayer().dropMessage(StatPackets.CHAT_YELLOW, "GM mode disabled until you log out.");
    }

    private static void help(MapleClient c, String name) throws IOException {
        if (name.trim().isEmpty()) {
            if (!NPCScriptManager.start(c, MapleAdminActions.NPC, "commands", true)) {
                NPCScriptManager.speak(c, MapleAdminActions.NPC, "The MapleAdmin script is missing.");
            }
            return;
        }
        ClassicGmCommands command = ClassicGmCommands.named(name);
        NPCScriptManager.speak(c, MapleAdminActions.NPC, command == null ? "Unknown command. Use /gmcommand to open the list." : command.usage());
    }

    private static void maxSkills(MapleClient c) throws Exception {
        synchronized (c.getGameSession()) {
            Map<Integer, Integer> ranks = GameRuntimeStore.maxSkills(c.getPlayer().getRecord().accountId, c.getPlayer().getRecord().id);
            c.getPlayer().reloadRecord();
            c.announce(StatPackets.skillUpdates(ranks), "local_gm_max_skills");
            c.announce(StatPackets.skillPoints(c.getPlayer().getRecord().runtime), "local_skill_points");
            NPCScriptManager.speak(c, MapleAdminActions.NPC, "Set " + ranks.size() + " installed skills to their maximum ranks.");
        }
    }
}
