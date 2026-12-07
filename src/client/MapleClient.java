/*
This file is part of the OdinMS Maple Story Server
Copyright (C) 2008 Patrick Huy <patrick.huy@frz.cc>
Matthias Butz <matze@odinms.de>
Jan Christian Meyer <vimes@odinms.de>

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as
published by the Free Software Foundation version 3 as published by
the Free Software Foundation. You may not use, modify or distribute
this program under any other version of the GNU Affero General Public
License.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU Affero General Public License for more details.

You should have received a copy of the GNU Affero General Public License
along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
package client;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import net.PacketSender;
import net.server.channel.ClassicGameSession;
import scripting.AbstractScriptDialogue;
import tools.packets.LoginPackets;

/**
 * One connected client, as in MoopleDEV. Holds the account and login-flow state that the packet
 * handlers share; sockets, codec and IVs stay in net.server.Server.
 */
public class MapleClient {

    /** Diagnostic events for packet capture logs (never packet bodies or credentials). */
    @FunctionalInterface
    public interface Events {

        void record(String message) throws IOException;
    }

    private final PacketSender sender;
    private final Events events;
    private final int localSelectPort;
    private int world;
    private int channel;
    private long accId;
    private String accountName = "";
    private boolean loggedIn;
    private boolean packetHandled;
    // Classic login flow; MoopleDEV keeps the equivalent in its login state machine.
    private boolean startupComplete, worldChecked, creationOpen, redirectIssued;
    private String checkedName = "";
    // Channel server.
    private ClassicGameSession gameSession;
    private AbstractScriptDialogue cm;
    private int speakingNpc;
    private server.MapleStorage storage;
    private server.MapleShop shop;
    private boolean fieldEntryEnabled;
    private String remoteAddress = "";
    private boolean transitionPending;
    // Set by net.server.Server, which owns the socket; disconnect() runs it at most once.
    private volatile Runnable disconnector;
    private final java.util.concurrent.atomic.AtomicBoolean disconnected = new java.util.concurrent.atomic.AtomicBoolean();

    public MapleClient(PacketSender sender, Events events, int world, int channel, int localSelectPort) {
        this.sender = sender;
        this.events = events;
        this.world = world;
        this.channel = channel;
        this.localSelectPort = localSelectPort;
    }

    /** MoopleDEV announce; prefer announce(packet, reason), whose reason appears in the capture logs. */
    public void announce(final byte[] packet) {
        try {
            announce(packet, "announce");
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    public void announce(byte[] packet, String reason) throws IOException {
        sender.packet(packet, reason);
    }

    public PacketSender getSender() {
        return sender;
    }

    public void record(String message) throws IOException {
        events.record(message);
    }

    public boolean isLoggedIn() {
        return loggedIn;
    }

    public void setLoggedIn(boolean loggedIn) {
        this.loggedIn = loggedIn;
    }

    public long getAccID() {
        return accId;
    }

    public void setAccID(long id) {
        this.accId = id;
    }

    public String getAccountName() {
        return accountName;
    }

    public void setAccountName(String a) {
        this.accountName = a;
    }

    public int getWorld() {
        return world;
    }

    public void setWorld(int world) {
        this.world = world;
    }

    /** Login server: the selected channel (-1 before CHARLIST_REQUEST). Channel server: the bound channel. */
    public int getChannel() {
        return channel;
    }

    public void setChannel(int channel) {
        this.channel = channel;
    }

    /** MoopleDEV sendCharList, with the Classic world/channel pair and a capture-log reason. */
    public void sendCharList(int world, int channel, String reason) throws Exception {
        List<byte[]> records = new ArrayList<>();
        for (CharacterStore.Stored character : CharacterStore.list(accId, world)) {
            records.add(character.record());
        }
        announce(LoginPackets.characters(world, channel, records, AccountStore.characterSlots(accId)), reason);
    }

    /** The client's address as the socket reports it (MoopleDEV: getSession().getRemoteAddress()). */
    public String getRemoteAddress() {
        return remoteAddress;
    }

    public void setRemoteAddress(String remoteAddress) {
        this.remoteAddress = remoteAddress == null ? "" : remoteAddress;
    }

    /** The world list was re-sent after logout; CHARLIST_REQUEST type 1 with the token may follow. */
    public boolean isTransitionPending() {
        return transitionPending;
    }

    public void setTransitionPending(boolean transitionPending) {
        this.transitionPending = transitionPending;
    }

    public int getLocalSelectPort() {
        return localSelectPort;
    }

    public boolean isStartupComplete() {
        return startupComplete;
    }

    public void setStartupComplete(boolean startupComplete) {
        this.startupComplete = startupComplete;
    }

    public boolean isWorldChecked() {
        return worldChecked;
    }

    public void setWorldChecked(boolean worldChecked) {
        this.worldChecked = worldChecked;
    }

    public boolean isCreationOpen() {
        return creationOpen;
    }

    public void setCreationOpen(boolean creationOpen) {
        this.creationOpen = creationOpen;
    }

    public boolean isRedirectIssued() {
        return redirectIssued;
    }

    public void setRedirectIssued(boolean redirectIssued) {
        this.redirectIssued = redirectIssued;
    }

    public String getCheckedName() {
        return checkedName;
    }

    public void setCheckedName(String checkedName) {
        this.checkedName = checkedName;
    }

    /** Channel server: whether PLAYER_LOGGEDIN opens a field session (classic.channel.field.response). */
    public boolean isFieldEntryEnabled() {
        return fieldEntryEnabled;
    }

    public void setFieldEntryEnabled(boolean enabled) {
        this.fieldEntryEnabled = enabled;
    }

    /** Channel server: the field session of the logged-in character, or null. */
    public ClassicGameSession getGameSession() {
        return gameSession;
    }

    public void setGameSession(ClassicGameSession gameSession) {
        this.gameSession = gameSession;
    }

    /** The open NPC or quest dialogue (MoopleDEV getCM), or null; guarded by the session lock. */
    public AbstractScriptDialogue getCM() {
        return cm;
    }

    public void setCM(AbstractScriptDialogue cm) {
        this.cm = cm;
    }

    /** The NPC whose single line (NPCScriptManager.speak) is open, or 0; guarded by the session lock. */
    public int getSpeakingNpc() {
        return speakingNpc;
    }

    public void setSpeakingNpc(int npc) {
        this.speakingNpc = npc;
    }

    /** The storage window opened last and not closed by the client, or null; guarded by the session lock. */
    public server.MapleStorage getStorage() {
        return storage;
    }

    public void setStorage(server.MapleStorage storage) {
        this.storage = storage;
    }

    /** The NPC shop window opened last and not closed by the client, or null; guarded by the session lock. */
    public server.MapleShop getShop() {
        return shop;
    }

    public void setShop(server.MapleShop shop) {
        this.shop = shop;
    }

    /** Session monitor shared across channel handlers. */
    public Object getSessionLock() {
        return gameSession != null ? gameSession : this;
    }

    /** The logged-in character on the channel server, or null. */
    public MapleCharacter getPlayer() {
        return gameSession == null ? null : gameSession.getPlayer();
    }

    /** The server loop's way to close this client's socket (MoopleDEV: getSession().close()). */
    public void setDisconnector(Runnable disconnector) {
        this.disconnector = disconnector;
    }

    /**
     * MoopleDEV disconnect: closes the socket; the server loop then leaves and cleans up the game session
     * (ClassicGameSession.close) on its own thread. Safe to call again and from another connection's thread.
     *
     * @return true for the call that closed it
     */
    public boolean disconnect() {
        if (!disconnected.compareAndSet(false, true)) return false;
        setShop(null);
        setStorage(null);
        Runnable close = disconnector;
        if (close != null) close.run();
        return true;
    }

    public boolean isDisconnected() {
        return disconnected.get();
    }

    /** Set by MapleServerHandler before each dispatch; a handler clears it when it declines the request. */
    public void setPacketHandled(boolean handled) {
        this.packetHandled = handled;
    }

    public boolean isPacketHandled() {
        return packetHandled;
    }
}
