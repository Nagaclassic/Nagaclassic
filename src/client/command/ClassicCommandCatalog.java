// Credits: NagasakiGG
package client.command;

import client.MapleClient;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

    @FunctionalInterface
    interface ChatAction {
        void run(MapleClient client, String args) throws Exception;
    }

    public static final class Entry {

        final Level level;
        final String syntax;
        final String description;
        final String usageText;
        final ClassicGmCommands adminHelp;
        final ChatAction action;

        private Entry(Level level, String syntax, String description, String usageText,
                ClassicGmCommands adminHelp, ChatAction action) {
            this.level = level;
            this.syntax = syntax;
            this.description = description;
            this.usageText = usageText;
            this.adminHelp = adminHelp;
            this.action = action;
        }

        String usage() {
            if (adminHelp != null) {
                return adminHelp.usage();
            }
            return usageText;
        }
    }

    private static final List<Entry> ALL_ENTRIES = new ArrayList<>();
    private static final Map<String, Entry> BY_NAME = new LinkedHashMap<>();

    static {
        // Player slash commands handled by Localhost_v2.0.0.exe (Tier 6 / ChatParser) before GENERAL_CHAT.
        // Descriptions come verbatim from StringPool (SP[5958], SP[5956], SP[5957], SP[952]); empty when absent.
        registerPlayer("/p <message>", "/To Party(/p)", "p", "party");
        registerPlayer("/b|/f|/gr <message>", "/To Buddy(/b) / /To Group(/gr)", "b", "buddy", "f", "friend", "gr", "group");
        registerPlayer("/partyexpel <character>", "", "partyexpel");
        registerPlayer("/w <character> <message>", "", "w");
        registerPlayer("/find <character>", "", "find");
        registerPlayer("/pet <message>", "Ex) /Pet [what to say]", "pet");

        // Server GM chat commands forwarded over GENERAL_CHAT for GMs (Tier 0 @ 0x1418D1CE0).
        registerServerGm("/gmcmd", ClassicGmCommands.HELP.summary(), Commands::runGmCmd, "gmcmd");
        registerServerGm(ClassicGmCommands.HELP, Commands::runHelp, "gmcommand", "gmcommands");
        registerServerGm(ClassicGmCommands.ADMIN, Commands::runAdmin, "admin");
        registerServerGm(ClassicGmCommands.GM_OFF, Commands::runGmOff, "gmoff");
        registerServerGm(ClassicGmCommands.MAX_SKILLS, Commands::runMaxSkills, "maxskills");
        registerServerGm(ClassicGmCommands.MAP, Commands::runMap, "m", "map");
        registerServerGm(ClassicGmCommands.ITEM, (c, args) -> ClassicGmTestCommands.run(c, ClassicGmCommands.ITEM, args), "item");
        registerServerGm(ClassicGmCommands.MOB, (c, args) -> ClassicGmTestCommands.run(c, ClassicGmCommands.MOB, args), "mob");
        registerServerGm(ClassicGmCommands.KILL_MOB, (c, args) -> ClassicGmTestCommands.run(c, ClassicGmCommands.KILL_MOB, args), "killmob");
        registerServerGm(ClassicGmCommands.KILL_ALL, (c, args) -> ClassicGmTestCommands.run(c, ClassicGmCommands.KILL_ALL, args), "killall");

        // Native client-parsed GM subcommands (ADMIN_COMMAND -> AdminCommandHandler).
        // Descriptions use DevTable desc texts (0x142028DB0) or existing ClassicGmCommands summaries; empty when absent.
        registerClientAdmin("/apget <amount>", "", "", "apget");
        registerClientAdmin("/masterallskill", "", "", "masterallskill");
        registerClientAdmin("/skill <skill ID> <level>", "", "", "skill");
        registerClientAdmin("/restore", "", "", "restore");
        registerClientAdmin("/killMobAll", "Kill all mobs", "", "killmoball");
        registerClientAdmin("/setmaxhp <value>", "Set max HP", "", "setmaxhp");
        registerClientAdmin("/setmaxmp <value>", "Set max MP", "", "setmaxmp");
        registerClientAdmin("/forceddc", "Force disconnect, e.g., due to hacking suspicion", "", "forceddc");
        // Client usage literal @ 0x14346A978 (0x142060C90) and DevTable literal @ 0x1420431a4.
        registerClientAdmin("/block <character> <reason 1-16> <hours 1-24>",
                "Ban login; kicks only if online in this world",
                "Usage: /block <character name> <reason 1-16> <hours 1-24>", "block");
        registerClientAdmin(ClassicGmCommands.SEND, "Move a user on this channel to the field", "send");
        registerClientAdmin(ClassicGmCommands.CHASE, "Move to the specified user (changes channel and field if needed)", "chase");
        registerClientAdmin(ClassicGmCommands.JOB, ClassicGmCommands.JOB.summary(), "job");
        registerClientAdmin(ClassicGmCommands.LEVEL, ClassicGmCommands.LEVEL.summary(), "levelset");
        registerClientAdmin(ClassicGmCommands.EXP, ClassicGmCommands.EXP.summary(), "exp");
        registerClientAdmin(ClassicGmCommands.STR, ClassicGmCommands.STR.summary(), "str");
        registerClientAdmin(ClassicGmCommands.DEX, ClassicGmCommands.DEX.summary(), "dex");
        registerClientAdmin(ClassicGmCommands.INT, ClassicGmCommands.INT.summary(), "int");
        registerClientAdmin(ClassicGmCommands.LUK, ClassicGmCommands.LUK.summary(), "luk");
        registerClientAdmin(ClassicGmCommands.HP, ClassicGmCommands.HP.summary(), "hpset");
        registerClientAdmin(ClassicGmCommands.MP, ClassicGmCommands.MP.summary(), "mpset");
        registerClientAdmin(ClassicGmCommands.HAIR, "Change hair", "hair");
        registerClientAdmin(ClassicGmCommands.FACE, "Change face", "face");
        registerClientAdmin(ClassicGmCommands.SKIN, "Change skin", "skin");
        registerClientAdmin(ClassicGmCommands.CREATE, ClassicGmCommands.CREATE.summary(), "create");
        registerClientAdmin(ClassicGmCommands.COOLDOWN, ClassicGmCommands.COOLDOWN.summary(), "nocooltime");
    }

    private ClassicCommandCatalog() {
    }

    private static void registerPlayer(String syntax, String description, String... names) {
        add(new Entry(Level.PLAYER, syntax, description, "", null, null), names);
    }

    private static void registerServerGm(ClassicGmCommands help, ChatAction action, String... names) {
        registerServerGm(help.syntax(), help.summary(), action, help, names);
    }

    private static void registerServerGm(String syntax, String description, ChatAction action, String... names) {
        registerServerGm(syntax, description, action, null, names);
    }

    private static void registerServerGm(String syntax, String description, ChatAction action,
            ClassicGmCommands help, String... names) {
        add(new Entry(Level.GM, syntax, description, "", help, action), names);
    }

    private static void registerClientAdmin(ClassicGmCommands help, String description, String... names) {
        add(new Entry(Level.GM, help.syntax(), description, "", help, null), names);
    }

    private static void registerClientAdmin(String syntax, String description,
            String usageText, String... names) {
        add(new Entry(Level.GM, syntax, description, usageText, null, null), names);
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
            String usage = entry.usage();
            if (!usage.isEmpty()) {
                NPCScriptManager.speak(c, MapleAdminActions.NPC, usage);
            }
        }
        return true;
    }

    /** Formats registered PLAYER and GM commands for /gmcmd. */
    static String categorizedSummary() {
        StringBuilder out = new StringBuilder();
        appendSection(out, "PLAYER", Level.PLAYER);
        appendSection(out, "GM", Level.GM);
        return out.toString();
    }

    private static void appendSection(StringBuilder out, String heading, Level level) {
        if (out.length() > 0) {
            out.append("\r\n");
        }
        out.append("#e").append(heading).append("#n\r\n");
        for (Entry entry : ALL_ENTRIES) {
            if (entry.level == level) {
                out.append("#b").append(entry.syntax).append("#k");
                if (!entry.description.isEmpty()) {
                    out.append(" - ").append(entry.description);
                }
                out.append("\r\n");
            }
        }
    }
}
