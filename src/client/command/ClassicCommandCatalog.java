// Credits: NagasakiGG
package client.command;

import client.MapleClient;
import constants.GmCommandId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.RecvOpcode;
import net.server.channel.MapleAdminActions;
import scripting.npc.NPCScriptManager;

/**
 * Unified command registry separating player (client-handled Tier 6 / chat parser) and GM commands.
 */
public final class ClassicCommandCatalog {

    public enum Level {
        PLAYER,
        GM
    }

    public enum Origin {
        CLIENT_CHAT("Client"),
        CLIENT_ADMIN("Client 0x0189"),
        SERVER_CHAT("Server 0x00E9");

        final String label;

        Origin(String label) {
            this.label = label;
        }
    }

    @FunctionalInterface
    interface ChatAction {
        void run(MapleClient client, String args) throws Exception;
    }

    public static final class Entry {

        final Level level;
        final Origin origin;
        final String syntax;
        final String description;
        final int subtype;
        final ClassicGmCommands adminHelp;
        final ChatAction action;

        private Entry(Level level, Origin origin, String syntax, String description, int subtype,
                ClassicGmCommands adminHelp, ChatAction action) {
            this.level = level;
            this.origin = origin;
            this.syntax = syntax;
            this.description = description;
            this.subtype = subtype;
            this.adminHelp = adminHelp;
            this.action = action;
        }

        String usage() {
            if (adminHelp != null) {
                return adminHelp.usage();
            }
            String protocol = subtype < 0
                    ? "Server chat command."
                    : String.format(Locale.ROOT, "Native C2S 0x%04X, command ID 0x%X.", RecvOpcode.ADMIN_COMMAND.getValue(), subtype);
            return "#b" + syntax + "#k\r\n" + description + "\r\n" + protocol;
        }
    }

    private static final List<Entry> ALL_ENTRIES = new ArrayList<>();
    private static final Map<String, Entry> BY_NAME = new LinkedHashMap<>();

    static {
        // Player slash commands handled by Localhost_v2.0.0.exe (Tier 6 / ChatParser) before 0x00E9.
        registerPlayer("/p <message>", "Party chat via GROUP_CHAT (0x017B -> 0x01B7)", "p", "party");
        registerPlayer("/b|/f|/gr <message>", "Buddy/group chat via GROUP_CHAT (0x017B -> 0x01B7)", "b", "buddy", "f", "friend", "gr", "group");
        registerPlayer("/partyexpel <character>", "Expel party member as leader via PARTY_OPERATION (0x0184)", "partyexpel");
        registerPlayer("/w <character> <message>", "Send private whisper via BUDDY_LOCATION_REQUEST (0x017D mode 0x06)", "w");
        registerPlayer("/find <character>", "Locate character map/channel via BUDDY_LOCATION_REQUEST (0x017D mode 0x05)", "find");
        registerPlayer("/pet <message>", "Local pet speech bubble (requires pet closeness >= 15, no packet)", "pet");

        // Server GM chat commands forwarded over GENERAL_CHAT (0x00E9) for GMs (Tier 0 @ 0x1418D1CE0).
        registerServerGm("/gmcmd", "Show categorized SPIELER and GM commands (Client + Server)", Commands::runGmCmd, "gmcmd");
        registerServerGm(ClassicGmCommands.HELP, Commands::runHelp, "gmcommand", "gmcommands");
        registerServerGm(ClassicGmCommands.ADMIN, Commands::runAdmin, "admin");
        registerServerGm(ClassicGmCommands.GM_OFF, Commands::runGmOff, "gmoff");
        registerServerGm(ClassicGmCommands.MAX_SKILLS, Commands::runMaxSkills, "maxskills");
        registerServerGm(ClassicGmCommands.MAP, Commands::runMap, "m", "map");
        registerServerGm(ClassicGmCommands.ITEM, (c, args) -> ClassicGmTestCommands.run(c, ClassicGmCommands.ITEM, args), "item");
        registerServerGm(ClassicGmCommands.MOB, (c, args) -> ClassicGmTestCommands.run(c, ClassicGmCommands.MOB, args), "mob");
        registerServerGm(ClassicGmCommands.KILL_MOB, (c, args) -> ClassicGmTestCommands.run(c, ClassicGmCommands.KILL_MOB, args), "killmob");
        registerServerGm(ClassicGmCommands.KILL_ALL, (c, args) -> ClassicGmTestCommands.run(c, ClassicGmCommands.KILL_ALL, args), "killall");

        // Native client-parsed GM subcommands (C2S ADMIN_COMMAND 0x0189 -> AdminCommandHandler).
        registerClientAdmin("/apget <amount>", GmCommandId.GRANT_AP, "Grant Ability Points", null, "apget");
        registerClientAdmin("/masterallskill", GmCommandId.MASTER_ALL_SKILLS, "Learn all visible skills at max rank", null, "masterallskill");
        registerClientAdmin("/skill <skill ID> <level>", GmCommandId.SET_SKILL, "Set a skill level", null, "skill");
        registerClientAdmin("/restore", GmCommandId.RESTORE, "Restore current HP and MP to maximum", null, "restore");
        registerClientAdmin("/killMobAll", GmCommandId.KILL_ALL_MOBS, "Kill all monsters on current map", null, "killmoball");
        registerClientAdmin("/setmaxhp <value>", GmCommandId.SET_MAX_HP, "Set MaxHP", null, "setmaxhp");
        registerClientAdmin("/setmaxmp <value>", GmCommandId.SET_MAX_MP, "Set MaxMP", null, "setmaxmp");
        registerClientAdmin("/forceddc", GmCommandId.FORCE_DISCONNECT, "Force-disconnect with Police popup (0x027D type 10)", null, "forceddc");
        registerClientAdmin("/block <character> <reason 1-16> <hours 1-24>", GmCommandId.BLOCK_CHARACTER, "Temporarily block an account and kick target", null, "block");
        registerClientAdmin(ClassicGmCommands.SEND, "send");
        registerClientAdmin(ClassicGmCommands.CHASE, "chase");
        registerClientAdmin(ClassicGmCommands.JOB, "job");
        registerClientAdmin(ClassicGmCommands.LEVEL, "levelset");
        registerClientAdmin(ClassicGmCommands.EXP, "exp");
        registerClientAdmin(ClassicGmCommands.STR, "str");
        registerClientAdmin(ClassicGmCommands.DEX, "dex");
        registerClientAdmin(ClassicGmCommands.INT, "int");
        registerClientAdmin(ClassicGmCommands.LUK, "luk");
        registerClientAdmin(ClassicGmCommands.HP, "hpset");
        registerClientAdmin(ClassicGmCommands.MP, "mpset");
        registerClientAdmin(ClassicGmCommands.HAIR, "hair");
        registerClientAdmin(ClassicGmCommands.FACE, "face");
        registerClientAdmin(ClassicGmCommands.SKIN, "skin");
        registerClientAdmin(ClassicGmCommands.CREATE, "create");
        registerClientAdmin(ClassicGmCommands.COOLDOWN, "nocooltime");
    }

    private ClassicCommandCatalog() {
    }

    private static void registerPlayer(String syntax, String description, String... names) {
        add(new Entry(Level.PLAYER, Origin.CLIENT_CHAT, syntax, description, -1, null, null), names);
    }

    private static void registerServerGm(ClassicGmCommands help, ChatAction action, String... names) {
        registerServerGm(help.syntax(), help.summary(), action, help, names);
    }

    private static void registerServerGm(String syntax, String description, ChatAction action, String... names) {
        registerServerGm(syntax, description, action, null, names);
    }

    private static void registerServerGm(String syntax, String description, ChatAction action,
            ClassicGmCommands help, String... names) {
        add(new Entry(Level.GM, Origin.SERVER_CHAT, syntax, description, -1, help, action), names);
    }

    private static void registerClientAdmin(ClassicGmCommands help, String... names) {
        add(new Entry(Level.GM, Origin.CLIENT_ADMIN, help.syntax(), help.summary(), help.subtype(), help, null), names);
    }

    private static void registerClientAdmin(String syntax, int subtype, String description, ClassicGmCommands help, String... names) {
        add(new Entry(Level.GM, Origin.CLIENT_ADMIN, syntax, description, subtype, help, null), names);
    }

    private static void add(Entry entry, String... names) {
        ALL_ENTRIES.add(entry);
        for (String alias : Arrays.asList(names)) {
            BY_NAME.put(alias.toLowerCase(Locale.ROOT), entry);
        }
    }

    /** Executes a registered chat command; slash-prefixed lines are never broadcast as ordinary chat. */
    static boolean dispatch(MapleClient c, String text) throws Exception {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        boolean slash = trimmed.startsWith("/");
        boolean bang = trimmed.startsWith("!");
        if (!slash && !bang) {
            return false;
        }
        String[] parts = trimmed.split("\\s+", 2);
        String verb = parts[0].substring(1).toLowerCase(Locale.ROOT);
        String args = parts.length == 2 ? parts[1] : "";
        Entry entry = BY_NAME.get(verb);
        if (entry == null || entry.level == Level.PLAYER) {
            return slash;
        }
        if (!c.getPlayer().canUseGmCommands()) {
            return slash;
        }
        if (entry.action != null) {
            entry.action.run(c, args);
            return true;
        }
        if (slash && args.isEmpty()) {
            NPCScriptManager.speak(c, MapleAdminActions.NPC, entry.usage());
        }
        return true;
    }

    /** Formats registered SPIELER and GM commands for /gmcmd. */
    static String categorizedSummary() {
        StringBuilder out = new StringBuilder("#eCommand Overview (Client + Server)#n\r\n");
        appendSection(out, "[SPIELER]", Level.PLAYER);
        appendSection(out, "[GM]", Level.GM);
        return out.toString();
    }

    private static void appendSection(StringBuilder out, String heading, Level level) {
        out.append("\r\n#e").append(heading).append("#n\r\n");
        for (Entry entry : ALL_ENTRIES) {
            if (entry.level == level) {
                out.append("#b").append(entry.syntax).append("#k - ").append(entry.origin.label)
                   .append(": ").append(entry.description).append("\r\n");
            }
        }
    }
}
