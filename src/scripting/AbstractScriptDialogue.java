// Credits: NagasakiGG
package scripting;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.server.channel.ClassicGameSession;
import net.server.channel.MapleAdminActions;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.packets.NpcPackets;

/**
 * Shared native prompt validation for NPC scripts, quest scripts and WZ conversations.
 */
public abstract class AbstractScriptDialogue {

    private static final Pattern CHOICE = Pattern.compile("#L(-?\\d+)#");
    protected final ClassicGameSession session;
    protected final int npc;
    private int pending = -1;
    private int pendingContract = -1;
    private boolean yesNo;
    private Set<Integer> choices;
    private long minimum, maximum;

    protected AbstractScriptDialogue(ClassicGameSession session, int npc) {
        this.session = session;
        this.npc = npc;
    }

    public final boolean pending() {
        return pending >= 0;
    }

    public final void dispose() {
        pending = -1;
        pendingContract = -1;
    }

    protected final AbstractScriptManager.Api bindPrompts(AbstractScriptManager.Api api) {
        api.method("sendOk", args -> say(AbstractScriptManager.text(args, 0), false, false));
        api.method("sendNext", args -> say(AbstractScriptManager.text(args, 0), false, true));
        api.method("sendPrev", args -> say(AbstractScriptManager.text(args, 0), true, false));
        api.method("sendNextPrev", args -> say(AbstractScriptManager.text(args, 0), true, true));
        api.method("sendSimple", args -> menu(AbstractScriptManager.text(args, 0)));
        api.method("sendYesNo", args -> yesNo(AbstractScriptManager.text(args, 0)));
        api.method("sendAcceptDecline", args -> acceptDecline(AbstractScriptManager.text(args, 0), NpcPackets.QUEST_START));
        api.method("sendGetNumber", this::number);
        api.method("dispose", args -> {
            dispose();
            return null;
        });
        return api;
    }

    public final boolean reply(int type, int mode, SeekableLittleEndianAccessor slea) throws Exception {
        if (type != pending) {
            throw new IOException("Unexpected dialogue reply type");
        }
        if (type == NpcPackets.ACCEPT_DECLINE) {
            if (slea.available() > 0 || (mode != 0 && mode != 1 && mode != 255)) {
                throw new IOException("Invalid accept/decline reply");
            }
            dispose();
            action(mode == 255 ? -1 : mode, type, 0);
            return pending();
        }
        if (type == NpcPackets.CITIZENSHIP_CONTRACT_RESULT) {
            if (slea.available() > 0 || mode != pendingContract) {
                throw new IOException("Invalid citizenship contract acknowledgement");
            }
            dispose();
            action(1, type, mode);
            return pending();
        }
        if ((mode == 0 || mode == 255) && slea.available() == 0 && type != 1) {
            dispose();
            action(-1, type, 0);
            return pending();
        }
        int bytes = type == 5 ? 8 : type == 6 ? 4 : 0;
        if (slea.available() != bytes || (type == 1 ? mode != 0 && mode != 1 && mode != 255 : mode != 1)) {
            throw new IOException("Invalid dialogue reply");
        }
        Number selection = 0;
        if (type == 5) {
            long value = slea.readLong();
            if (value < minimum || value > maximum) {
                throw new IOException("Number outside prompt bounds");
            }
            selection = value;
        } else if (type == 6) {
            int value = slea.readInt();
            if (!choices.contains(value)) {
                throw new IOException("Unknown dialogue selection");
            }
            selection = value;
        }
        boolean translateYesNo = yesNo;
        dispose();
        yesNo = false;
        if (translateYesNo) {
            action(selection.intValue(), 0, 0);
        } else {
            action(mode == 255 ? -1 : mode, type, selection);
        }
        return pending();
    }

    private void send(byte[] packet) throws IOException {
        session.getSend().packet(packet, npc == MapleAdminActions.NPC ? "local_maple_admin" : "local_npc_script");
    }

    protected abstract void action(int mode, int type, Number selection) throws Exception;

    protected final Object say(String text, boolean previous, boolean next) throws IOException {
        pending = 1;
        yesNo = false;
        send(NpcPackets.say(npc, text, previous, next));
        return null;
    }

    protected final Object menu(String text) throws IOException {
        choices = new HashSet<>();
        Matcher matcher = CHOICE.matcher(text);
        while (matcher.find()) {
            choices.add(Integer.parseInt(matcher.group(1)));
        }
        if (choices.isEmpty()) {
            throw new IllegalArgumentException("Dialogue menu has no choices");
        }
        pending = 6;
        yesNo = false;
        send(NpcPackets.menu(npc, text));
        return null;
    }

    protected final Object yesNo(String text) throws IOException {
        // Use the verified Classic menu wire format; expose Moople's mode=1/0 callback semantics.
        menu(text + "\r\n#L1#Yes#l\r\n#L0#No#l");
        yesNo = true;
        return null;
    }

    /** The client's Accept/Decline dialogue; action(1) accepts, action(0) declines, action(-1) closes. */
    protected final Object acceptDecline(String text, int flags) throws IOException {
        pending = NpcPackets.ACCEPT_DECLINE;
        yesNo = false;
        send(NpcPackets.acceptDecline(npc, text, flags));
        return null;
    }

    protected final Object contract(int contractType, byte[] packet) throws IOException {
        if (!NpcPackets.isCitizenshipContract(contractType)) {
            throw new IllegalArgumentException("Unsupported citizenship contract type: " + contractType);
        }
        pending = contractType;
        pendingContract = contractType;
        yesNo = false;
        send(packet);
        return null;
    }

    protected final Object contractResult(int contractType, boolean accepted) throws IOException {
        if (!NpcPackets.isCitizenshipContract(contractType)) {
            throw new IllegalArgumentException("Unsupported citizenship contract type: " + contractType);
        }
        pending = NpcPackets.CITIZENSHIP_CONTRACT_RESULT;
        pendingContract = contractType;
        yesNo = false;
        send(NpcPackets.citizenshipContractResult(npc, accepted));
        return null;
    }

    private Object number(Object[] args) throws IOException {
        minimum = AbstractScriptManager.number(args, 2, Integer.MIN_VALUE, Integer.MAX_VALUE);
        maximum = AbstractScriptManager.number(args, 3, minimum, Integer.MAX_VALUE);
        long value = AbstractScriptManager.number(args, 1, minimum, maximum);
        pending = 5;
        yesNo = false;
        send(NpcPackets.number(npc, AbstractScriptManager.text(args, 0), value, minimum, maximum));
        return null;
    }
}
