package net.server.channel;

import client.CashShopStore;
import client.CharacterStore;
import client.MapleCharacter;
import java.io.IOException;
import net.server.channel.handlers.BeautyAlbumHandler;
import net.server.world.World;
import scripting.event.EventScriptManager;
import scripting.npc.NPCScriptManager;
import server.CashShop;
import server.maps.ClassicMaps;
import server.maps.MapleMap;
import server.quest.ClassicQuests;
import server.quest.RecurringQuests;
import tools.packets.CashShopPackets;
import tools.packets.FieldEntryPackets;
import tools.packets.FieldPackets;
import tools.packets.NpcPackets;
import tools.packets.StatPackets;

/**
 * One character's presence on the channel server: which field, channel or Cash Shop the connection is in, and the
 * transitions between them (open, field load, map change, channel change, Cash Shop, close). Requests are handled in
 * net.server.channel.handlers, character changes in MapleCharacter, dialogues in scripting. The object is also the lock
 * that orders the connection's requests with events from other characters and the map.
 */
public final class ClassicGameSession implements AutoCloseable {

    public interface Send extends net.PacketSender {
    }

    private final Send send;
    private final FieldLife monsters;
    private volatile int channel;
    private final MapleCharacter player;
    private volatile boolean cashShop;
    private volatile boolean buddyHidden;

    public ClassicGameSession(MapleCharacter player, int channel, Send send) {
        this.player = player;
        this.channel = channel;
        this.send = send;
        this.monsters = new FieldLife(this, send);
    }

    public synchronized void open() throws Exception {
        if (World.getInstance(0).getPlayerStorage().addPlayerIfAbsent(player) != null) {
            throw new IOException("Character already has a channel connection");
        }
        fullField();
        player.sendKeymap();
        BeautyAlbumHandler.sendAlbum(player.getClient());
        client.BuddyList.loggedOn(this);
        net.server.world.MapleParty.loggedOn(this);
        net.server.guild.MapleGuild.loggedOn(this);
    }

    @Override
    public synchronized void close() {
        // MoopleDEV saves here (saveToDB); NagaClassic has already committed everything and only checks it.
        player.cancelAllBuffs();
        player.matchesPersistedState();
        leaveMap();
        monsters.leave();
        if (World.getInstance(0).getPlayerStorage().removePlayer(player)) {
            client.BuddyList.updatePresence(this);
            net.server.world.MapleParty.loggedOff(this);
            net.server.guild.MapleGuild.loggedOff(this);
            EventScriptManager.disconnected(this);
        }
    }

    private void fullField() throws Exception {
        leaveMap();
        monsters.leave();
        send.packet(FieldEntryPackets.encode(player.getRecord(), channel), "local_full_field");
        // CharacterData carried the recurring quest records of this day.
        player.setRecurringQuestDay(RecurringQuests.period(false, System.currentTimeMillis()));
        enterField();
        // CharacterData reset the client's temporary stats.
        player.setEffectsHidden(false);
        player.resendEffects();
        for (ClassicQuests.Progress quest : ClassicQuests.records(player.getRecord().id)) {
            send.packet(quest.packet(), "local_quest_record");
        }
    }

    private void enterField() throws Exception {
        if (player.getRecurringQuestDay() != RecurringQuests.period(false, System.currentTimeMillis())) {
            // A daily or weekly period began while playing: offer the group quests of the new period.
            RecurringQuests.sendRecords(player, 0);
        }
        spawnNpcs();
        monsters.enter();
        Channel.getInstance(channel).getMapFactory().getMap(player.getRecord().map).addPlayer(player);
    }

    private void spawnNpcs() throws Exception {
        NPCScriptManager.dispose(player.getClient());
        for (server.life.MapleNPC npc : Channel.getInstance(channel).getMapFactory().getMap(player.getRecord().map).getNPCs()) {
            send.packet(NpcPackets.npc(npc), "local_npc_spawn");
            send.packet(NpcPackets.npcController(npc.getMapObjectId()), "local_npc_controller");
        }
    }

    /** Whether the NPC stands on the session's current map (scripts and quests may only use those). */
    public boolean npcOnMap(int npc) throws IOException {
        MapleMap map = monsters.map();
        return map != null && map.containsNPC(npc);
    }

    public synchronized void warp(long map, int portal) throws Exception {
        ClassicMaps.load(map).portal(portal);
        CharacterStore.Stored moved = CharacterStore.move(player.getRecord().accountId, player.getRecord().id, map, portal);
        leaveMap();
        player.setRecord(moved);
        if (cashShop) {
            return;
        }
        monsters.leave();
        petTransition(FieldPackets.transition(player.getRecord(), channel, player.reloadHp()), "local_map_change");
        enterField();
        EventScriptManager.changedMap(this);
    }

    public synchronized void warpInEvent(long map, int portal) throws Exception {
        if (inField()) {
            warp(map, portal);
        }
    }

    /** Both logical channels are hosted on this authenticated listener, so the character stays connected. */
    public synchronized void changeChannel(int target) throws Exception {
        // MoopleDEV saves here (saveToDB); NagaClassic has already committed everything and only checks it.
        player.matchesPersistedState();
        // SetField carries the new channel and clears the native request latch.
        leaveMap();
        monsters.leave();
        petTransition(FieldPackets.transition(player.getRecord(), target, player.reloadHp()), "local_channel_change");
        channel = target;
        EventScriptManager.left(this);
        enterField();
        client.BuddyList.updatePresence(this);
    }

    public synchronized void enterCashShop() throws Exception {
        if (cashShop) {
            throw new IOException("Already in the Cash Shop");
        }
        // MoopleDEV saves here (saveToDB); NagaClassic has already committed everything and only checks it.
        player.matchesPersistedState();
        byte[] entry = CashShopPackets.cashEntry(player.getRecord());
        leaveMap();
        monsters.leave();
        player.unequipPet();
        player.setEffectsHidden(true);
        cashShop = true;
        NPCScriptManager.dispose(player.getClient());
        EventScriptManager.left(this);
        send.packet(entry, "local_cash_shop_enter");
        CashShop.showCash(player.getClient());
        send.packet(CashShopPackets.showCashInventory(CashShopStore.locker(player.getRecord().accountId)), "local_cash_shop_locker");
    }

    /** Leaving the Cash Shop returns to the field the character entered it from. */
    public synchronized void leaveCashShop() throws Exception {
        if (!cashShop) {
            throw new IOException("Not in the Cash Shop");
        }
        cashShop = false;
        fullField();
    }

    /** A field change: the pet is hidden, the new field sent, then a living pet is shown again. */
    private void petTransition(byte[] field, String reason) throws IOException {
        client.inventory.MaplePet pet = player.getPet();
        byte[] summon = pet != null && pet.isAlive() ? pet.spawnPacket(player.getRecord(), true) : null;
        player.unequipPet();
        send.packet(field, reason);
        if (summon != null) {
            send.packet(summon, "local_pet_restore");
            player.setPet(pet);
        }
    }

    /** The session's membership in its map's monsters and drops. */
    public FieldLife fieldLife() {
        return monsters;
    }

    /** EXP, level and quest progress of a kill (MoopleDEV giveExpToCharacter). Callers hold the session lock. */
    public void monsterReward(server.life.MapleMonster.ExpReward reward) throws Exception {
        player.reloadRecord();
        send.packet(StatPackets.experienceProgress(player.getRecord().runtime, reward.levelsGained > 0), "monster_experience");
        if (reward.experience > 0) {
            send.packet(StatPackets.experienceGained(reward.experience), "monster_experience_notice");
        }
        for (ClassicQuests.Progress quest : reward.quests) send.packet(quest.packet(), "monster_quest_progress");
    }

    /** Outgoing packets of this connection. */
    public Send getSend() {
        return send;
    }

    /** Whether the character is in the Cash Shop instead of a field. */
    public boolean isInCashShop() {
        return cashShop;
    }

    /** Takes the character off its current map, if any. */
    private void leaveMap() {
        // MoopleDEV changeMap / disconnect: an open trading room closes for the partner.
        server.MapleTrade.cancelTrade(this);
        MapleMap map = player.getMap();
        if (map != null) {
            map.removePlayer(player);
        }
    }

    /** The logged-in character. */
    public MapleCharacter getPlayer() {
        return player;
    }

    public CharacterStore.Stored currentCharacter() {
        return player.getRecord();
    }

    public int currentChannel() {
        return channel;
    }

    public boolean buddyHidden() {
        return buddyHidden;
    }

    public void setBuddyHidden(boolean hidden) {
        buddyHidden = hidden;
    }

    public void sendSocial(byte[] packet, String reason) throws IOException {
        send.packet(packet, reason);
    }

    public boolean inField() {
        return !cashShop && World.getInstance(0).getGameSession(player.getRecord().id) == this;
    }

    public synchronized void refreshField() throws Exception {
        player.reloadRecord();
        if (!cashShop) {
            fullField();
        }
    }
}
