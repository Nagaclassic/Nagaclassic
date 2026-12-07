// Credits: NagasakiGG
package scripting.npc;

import client.MapleClient;
import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.server.channel.ClassicGameSession;
import scripting.AbstractScriptDialogue;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.NpcPackets;

/**
 * Starts NPC conversations, as MoopleDEV's NPCScriptManager: the NPC's script (scripts/npc/&lt;id&gt;.js). MapleClient.getCM
 * holds the open dialogue; the session lock orders dialogue changes with the connection's other requests.
 */
public final class NPCScriptManager {

    private static final Logger LOG = Logger.getLogger(NPCScriptManager.class.getName());

    private NPCScriptManager() {
    }

    /** Opener of a dialogue: returns whether it waits for a reply. */
    public interface DialogueOpener {
        boolean open() throws Exception;
    }

    /** Makes the dialogue the active one and opens it; a dialogue that does not wait is dropped again. */
    public static void begin(MapleClient c, AbstractScriptDialogue dialogue, DialogueOpener opener) throws Exception {
        synchronized (c.getGameSession()) {
            c.setSpeakingNpc(0);
            c.setCM(dialogue);
            if (!opener.open() && c.getCM() == dialogue) {
                c.setCM(null);
            }
        }
    }

    /** A single line of an NPC without a script; it replaces an open dialogue. */
    public static void speak(MapleClient c, int npc, String line) throws IOException {
        ClassicGameSession session = c.getGameSession();
        synchronized (session) {
            if (session.isInCashShop()) {
                return;
            }
            c.setCM(null);
            c.setSpeakingNpc(npc);
            c.announce(NpcPackets.say(npc, line, false, false), "local_npc_dialogue");
        }
    }

    /** MoopleDEV action(c, mode, type, selection): the client's answer to the open dialogue. */
    public static void action(MapleClient c, int type, int mode, SeekableLittleEndianAccessor slea) throws IOException {
        synchronized (c.getGameSession()) {
            AbstractScriptDialogue dialogue = c.getCM();
            if (dialogue != null) {
                try {
                    if (!dialogue.reply(type, mode, slea) && c.getCM() == dialogue) {
                        c.setCM(null);
                    }
                } catch (Exception failure) {
                    if (c.getCM() == dialogue) {
                        c.setCM(null);
                    }
                    LOG.log(Level.WARNING, "Dialogue callback failed", failure);
                }
                return;
            }
            if (slea.available() != 0) {
                throw new IOException("Unexpected packet size");
            }
            if (type != 1) {
                throw new IOException("Unexpected dialogue reply type");
            }
            if (mode != 0 && mode != 1 && mode != 255) {
                throw new IOException("Unsupported dialogue action");
            }
            c.setSpeakingNpc(0);
        }
    }

    /** MoopleDEV dispose(c): forgets the open dialogue, e.g. when the character leaves the field. */
    public static void dispose(MapleClient c) {
        c.setSpeakingNpc(0);
        c.setCM(null);
    }

    /** Whether a dialogue is open or waiting (automatic quest script requests must not replace it). */
    public static boolean isTalking(MapleClient c) {
        synchronized (c.getGameSession()) {
            return c.getSpeakingNpc() != 0 || (c.getCM() != null && c.getCM().pending());
        }
    }

    /** MoopleDEV start(c, npc): true when the NPC answered (its script or an error line), false without a script. */
    public static boolean start(MapleClient c, int npc, String entry, boolean remoteAdmin) throws IOException {
        try {
            NPCConversationManager cm = new NPCConversationManager(c.getGameSession(), npc, remoteAdmin);
            if (!cm.exists()) {
                // No script: the caller continues with the String.wz dialogue or the fallback line.
                return false;
            }
            begin(c, cm, () -> cm.open(entry));
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "NPC script failed: " + npc, failure);
            speak(c, npc, "This dialogue is temporarily unavailable.");
        }
        return true;
    }

    /** Starts an item script (scripts/item/&lt;scriptName&gt;.js) using the item's NPC dialogue portrait. */
    public static boolean startItemScript(MapleClient c, int npc, String scriptName) throws IOException {
        try {
            NPCConversationManager cm = new NPCConversationManager(
                    c.getGameSession(), npc, scripting.AbstractScriptManager.Kind.ITEM, scriptName, false);
            if (!cm.exists()) {
                return false;
            }
            begin(c, cm, () -> cm.open("start"));
            return true;
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Item script failed: " + scriptName, failure);
            speak(c, npc, "This item cannot be used right now.");
            return true;
        }
    }
}
