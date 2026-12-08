// Credits: NagasakiGG
package client.command;

import constants.GmCommandId;
import java.util.Locale;
import net.RecvOpcode;

/**
 * Help for commands with a corresponding local implementation.
 */
public enum ClassicGmCommands {

    HELP("/gmcommand", "[command]", -1, "Show this list or the help of one command",
            "Open this list or show the usage of one command. /gmcommands is an alias for this command."),
    ADMIN("/admin", "", -1, "Maple Administrator: job, level, items, maps, drops",
            "Open the Maple Administrator of The Manager's Room from anywhere."),
    GM_OFF("/gmoff", "", -1, "Play as a normal player until you log out",
            "Play as a normal player until you log out (trade and drop tests); log in again to be a GM."),
    MAX_SKILLS("/maxskills", "", -1, "Learn all skills at the maximum level",
            "Learn visible skills at the maximum ranks in the installed Classic job books."),
    MAP("/m", "<map ID | name>", -1, "Go to a map or search maps by name",
            "Move to a local map. With a name: move there if exactly one map name contains the text, otherwise list the matching maps (map ID ascending, first 30). /map is an alias for this command. The Manager's Room (GM map with the Maple Administrator) is 900000000."),
    SEND("/send", "<character> <map ID>", GmCommandId.SEND_CHARACTER, "Send a character to a map",
            "Send the named local character to a map."),
    CHASE("/chase", "<character>", GmCommandId.CHASE_CHARACTER, "Go to a character",
            "Move to the map and portal of the named local character."),
    JOB("/job", "<job ID>", GmCommandId.SET_JOB, "Set your job",
            "Set your job. Advancements grant class MaxHP/MaxMP and SP bonuses."),
    LEVEL("/levelset", "<level>", GmCommandId.SET_LEVEL, "Set your level",
            "Set your level from 1 to 200."),
    EXP("/exp", "<amount>", GmCommandId.GRANT_EXP, "Add EXP",
            "Add that amount to your current EXP."),
    STR("/str", "<value>", GmCommandId.SET_STR, "Set STR",
            "Set your base STR."),
    DEX("/dex", "<value>", GmCommandId.SET_DEX, "Set DEX",
            "Set your base DEX."),
    INT("/int", "<value>", GmCommandId.SET_INT, "Set INT",
            "Set your base INT."),
    LUK("/luk", "<value>", GmCommandId.SET_LUK, "Set LUK",
            "Set your base LUK."),
    HP("/hpset", "<value>", GmCommandId.SET_HP, "Set HP and maximum HP",
            "Set your current and maximum HP to this value."),
    MP("/mpset", "<value>", GmCommandId.SET_MP, "Set MP and maximum MP",
            "Set your current and maximum MP to this value."),
    HAIR("/hair", "<hair ID>", GmCommandId.SET_APPEARANCE, "Change your hair",
            "Choose an installed hairstyle."),
    FACE("/face", "<face ID>", GmCommandId.SET_APPEARANCE, "Change your face",
            "Choose an installed face."),
    SKIN("/skin", "<skin ID>", GmCommandId.SET_APPEARANCE, "Change your skin tone",
            "Choose an installed skin tone."),
    CREATE("/create", "<equipment ID> [1]", GmCommandId.CREATE_EQUIPMENT, "Get a piece of equipment",
            "Add one supported equipment item to your inventory."),
    ITEM("/item", "<item ID> [count] | <name>", -1, "Get an item or search items by name",
            "Give yourself an item (count defaults to 1), or list the items whose String.wz name contains the text (item ID ascending, first 30)."),
    MOB("/mob", "<name>", -1, "Search monsters by name",
            "List the monsters whose String.wz name contains the text (monster ID ascending, first 30)."),
    KILL_MOB("/killmob", "<monster ID> [count]", -1, "Count kills for EXP and quests",
            "Count kills of that monster as if you had killed it (count defaults to 1, up to 999): EXP, level-ups and the kill counters of your started quests."),
    KILL_ALL("/killall", "", -1, "Kill all monsters on your map",
            "Kill every monster on your map as if you had killed it: EXP, quest kill counters and drops. The monsters respawn as usual."),
    COOLDOWN("/nocooltime", "", GmCommandId.TOGGLE_COOLDOWN, "Turn skill cooldowns off or on",
            "Toggle the stored local cooldown override.");

    private final String name;
    private final String arguments;
    private final int subtype;
    /** The command in a few words, for the list. */
    private final String summary;
    private final String explanation;

    ClassicGmCommands(String name, String arguments, int subtype, String summary, String explanation) {
        this.name = name;
        this.arguments = arguments;
        this.subtype = subtype;
        this.summary = summary;
        this.explanation = explanation;
    }

    static ClassicGmCommands named(String input) {
        String name = input.trim().toLowerCase(Locale.ROOT);
        if (name.startsWith("/") || name.startsWith("!")) {
            name = name.substring(1);
        }
        if (name.equals("map")) {
            return MAP;
        }
        if (name.equals("gmcommands")) {
            return HELP;
        }
        for (ClassicGmCommands command : values()) {
            if (command.name.substring(1).equals(name)) {
                return command;
            }
        }
        return null;
    }

    /** The /gmcommand list: every command with its arguments and summary; a click shows usage(). */
    public static String menu() {
        StringBuilder text = new StringBuilder("GM commands. Choose one for details.\r\n#b");
        for (ClassicGmCommands command : values()) {
            text.append("#L").append(command.ordinal()).append('#').append(command.syntax()).append(" - ").append(command.summary).append("#l\r\n");
        }
        return text.append("#k").toString();
    }

    public String usage() {
        String protocol = subtype < 0 ? "Local chat command." : String.format(Locale.ROOT, "Native C2S 0x%04X, command ID 0x%X.", RecvOpcode.ADMIN_COMMAND.getValue(), subtype);
        return "#b" + syntax() + "#k\r\n" + explanation + "\r\n" + protocol;
    }

    String summary() {
        return summary;
    }

    int subtype() {
        return subtype;
    }

    String syntax() {
        return arguments.isEmpty() ? name : name + " " + arguments;
    }
}
