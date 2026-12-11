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

import constants.ClassicJobs;
import client.inventory.ClassicEquipment;
import client.inventory.InventoryStore;
import client.inventory.Item;
import client.inventory.ItemFactory;
import client.inventory.MapleInventory;
import client.inventory.MapleInventoryType;
import client.autoban.AutobanManager;
import java.awt.Point;
import java.io.IOException;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import server.maps.MapleMap;
import server.maps.MapleMapObject;
import server.maps.MapleMapObjectType;
import server.maps.MaplePortal;
import tools.Pair;

/**
 * The logged-in character, as in MoopleDEV. NagaClassic: the stores commit every change in its own
 * transaction, so this object holds the latest committed record (CharacterStore.Stored) instead of
 * unsaved state, and there is no batch saveToDB (see matchesPersistedState). setRecord replaces the record after each change.
 */
public class MapleCharacter implements MapleMapObject {

    private static final Logger LOG = Logger.getLogger(MapleCharacter.class.getName());

    private final MapleClient client;
    private volatile CharacterStore.Stored record;
    private volatile GuildStore.NameTag guildNameTag = GuildStore.NameTag.NONE;
    private volatile long expActivityNanos = server.life.MapleMonster.PartyExperience.NO_ACTIVITY;

    /** Accepted attack, damage taken or skill use; walking and automatic buff/DoT ticks do not count. */
    public void recordExpActivity() {
        expActivityNanos = System.nanoTime();
    }

    public boolean isExpActive(long now) {
        return server.life.MapleMonster.PartyExperience.isActive(expActivityNanos, now);
    }
    private volatile Map<MapleInventoryType, MapleInventory> inventory;
    // Field presence; guarded by the MapleMap lock, like MoopleDEV's visible map objects.
    private volatile MapleMap map;
    private Point position = new Point(0, 0);
    /** System.nanoTime() of the last setPosition (field entry or accepted movement). */
    private volatile long positionNanos = System.nanoTime();
    private int foothold, stance;
    private final Set<MapleCharacter> visiblePlayers = new HashSet<>();

    private client.inventory.MaplePet pet;
    private net.server.channel.handlers.CraftingHandler.Job craftingJob;
    /** Profession kit end times (epoch ms) by profession index; kept for the session like MoopleDEV buffs. */
    private final long[] craftingKitUntil = new long[6];
    private int recurringQuestDay = -1;
    private final AutobanManager autobanManager = new AutobanManager(this);

    public MapleCharacter(MapleClient client, CharacterStore.Stored record) {
        if (record == null) {
            throw new IllegalArgumentException("No character record");
        }
        this.client = client;
        this.record = record;
    }

    /**
     * MoopleDEV loadCharFromDB. The character must belong to the client's account; returns null
     * when it does not exist or belongs to another account.
     */
    public static MapleCharacter loadCharFromDB(long charid, MapleClient client, boolean channelserver) throws Exception {
        CharacterStore.Stored stored = CharacterStore.find(client.getAccID(), charid);
        if (stored != null && channelserver) {
            InventoryStore.bindAllWorn(stored.id);
            // MoopleDEV saveToDB stores the forced return map instead of e.g. a job test or party quest map. The map is
            // committed at every change here, so it counts at the login; that also covers a lost connection or server stop.
            long back = server.maps.ClassicMaps.load(stored.map).forcedReturn;
            if (back != stored.map) {
                stored = CharacterStore.move(stored.accountId, stored.id, back, server.maps.ClassicMaps.load(back).returnPortal());
            }
        }
        return stored == null ? null : new MapleCharacter(client, stored);
    }

    /**
     * Whether the committed record equals the record held in memory. NagaClassic has no MoopleDEV saveToDB:
     * every store commits its change in its own transaction when it happens, and nothing ever writes this
     * object's record back, so an older record cannot overwrite newer committed changes. This check never
     * writes, never replaces the record and never throws; a mismatch is logged as a sign that a change
     * missed setRecord/reloadRecord.
     *
     * @return true when the database holds exactly the state this object holds
     */
    public boolean matchesPersistedState() {
        CharacterStore.Stored held = record;
        try {
            CharacterStore.Stored committed = CharacterStore.find(held.accountId, held.id);
            if (committed == null) {
                LOG.log(Level.FINE, "matchesPersistedState: character {0} is no longer stored", held.id);
                return false;
            }
            boolean same = sameState(held, committed);
            if (!same) {
                LOG.log(Level.FINE, "matchesPersistedState: character {0} changed in the database since it was loaded", held.id);
            }
            return same;
        } catch (Exception unavailable) {
            LOG.log(Level.FINE, "matchesPersistedState: cannot confirm character " + held.id, unavailable);
            return false;
        }
    }

    private static boolean sameState(CharacterStore.Stored a, CharacterStore.Stored b) {
        StatStore.Snapshot x = a.runtime, y = b.runtime;
        return a.id == b.id && a.accountId == b.accountId && a.name.equals(b.name) && a.map == b.map && a.portal == b.portal
                && a.gender == b.gender && a.skin == b.skin && a.face == b.face && a.hair == b.hair && a.gameMaster == b.gameMaster
                && a.equipment.equals(b.equipment) && a.cashEquipment.equals(b.cashEquipment)
                && x.level == y.level && x.job == y.job && x.experience == y.experience && x.strength == y.strength
                && x.dexterity == y.dexterity && x.intelligence == y.intelligence && x.luck == y.luck && x.hp == y.hp
                && x.mp == y.mp && x.maxHp == y.maxHp && x.maxMp == y.maxMp && x.abilityPoints == y.abilityPoints;
    }

    /**
     * The latest committed character record, for the stores that take it. After /gmoff it carries no GM flag,
     * so every check that reads Stored.gameMaster (quest requirements, chat) sees a player.
     */
    /** The guild other players see in the enter packet; set by MapleGuild on login and on every guild change. */
    public GuildStore.NameTag getGuildNameTag() {
        return guildNameTag;
    }

    public void setGuildNameTag(GuildStore.NameTag guildNameTag) {
        this.guildNameTag = guildNameTag;
    }

    public CharacterStore.Stored getRecord() {
        return gmDisabled ? record.withoutGameMaster() : record;
    }

    /** Replaces the record after a committed change; cached inventories are reloaded on next use. */
    public void setRecord(CharacterStore.Stored record) {
        if (record == null) {
            throw new IllegalArgumentException("No character record");
        }
        this.record = record;
        this.inventory = null;
    }

    /**
     * MoopleDEV gainMeso: commits at once and updates the client's meso stat. Returns false, without a
     * change, when the result would be negative or exceed the maximum.
     */
    public boolean gainMeso(long gain, boolean exclusive) throws Exception {
        Long total = tools.DatabaseConnection.inOptionalTransaction(c -> {
            long updated = MesoStore.gainMeso(c, record.id, gain);
            return updated < 0 ? null : updated;
        });
        if (total == null) {
            return false;
        }
        client.announce(tools.packets.StatPackets.meso(total, exclusive), "local_meso");
        if (gain != 0) {
            client.announce(tools.packets.StatPackets.mesoReward(gain), "local_meso_notice");
        }
        return true;
    }

    /** Grants EXP atomically and sends STAT_CHANGED + EXP chat notice. */
    public void gainExp(long amount) throws Exception {
        if (amount <= 0) {
            return;
        }
        int prevLevel = record.level;
        StatStore.Snapshot after = tools.DatabaseConnection.inOptionalTransaction(c -> {
            ProgressionStore.addExperience(c, record.id, amount);
            return StatStore.read(c, record.id);
        });
        if (after != null) {
            reloadRecord();
            announce(tools.packets.StatPackets.experienceProgress(after, after.level > prevLevel), "local_exp_gain");
            announce(tools.packets.StatPackets.experienceGained(amount), "local_exp_notice");
        }
    }

    /** Sets one stat to a value (MoopleDEV setLevel, setStr, ... + updateSingleStat): commits, then tells the client. */
    public void updateStat(StatStore.Column column, long value) throws Exception {
        net.server.channel.ClassicGameSession session = client.getGameSession();
        synchronized (session) {
            StatStore.Snapshot state = StatStore.mutate(record.accountId, record.id, column, value);
            reloadRecord();
            if (!session.isInCashShop()) {
                announce(tools.packets.StatPackets.runtimeStats(state, column), "local_runtime_stats");
                if (column == StatStore.Column.JOB) {
                    announce(tools.packets.StatPackets.runtimeStats(state, StatStore.Column.HP), "local_runtime_vitals");
                    announce(tools.packets.StatPackets.runtimeStats(state, StatStore.Column.MP), "local_runtime_vitals");
                }
            }
        }
    }

    /** The character's HP after reloading its record. */
    public int reloadHp() throws Exception {
        reloadRecord();
        return record.runtime.hp;
    }

    /** MoopleDEV dropMessage: a coloured line (StatPackets.CHAT_*) in this player's chat log only. */
    public void dropMessage(int type, String message) throws IOException {
        announce(tools.packets.StatPackets.chatMessage(type, message), "local_drop_message");
    }

    /** MoopleDEV getSkillLevel: the committed level of a skill, 0 when not learned. */
    public int getSkillLevel(int skillId) throws Exception {
        try (java.sql.Connection c = tools.DatabaseConnection.getConnection()) {
            return SkillStore.skillValue(c, record.id, skillId);
        }
    }

    /**
     * The level a cast or attack of this character uses: the learned level. A GM may use a level of Skill.wz
     * without learning the skill (the level the client sent). 0 when the client asks for more than that.
     */
    public int getUsableSkillLevel(Skill skill, int requested) throws Exception {
        int learned = getSkillLevel(skill.getLearnedSkillId());
        if (learned == 0 && isGM()) learned = requested;
        return requested < 1 || requested > learned || skill.getEffect(learned) == null ? 0 : learned;
    }

    public AutobanManager getAutobanManager() {
        return autobanManager;
    }

    /**
     * MoopleDEV autoban: bans the account and ends the connection. NagaClassic sets accounts.banned (the login
     * answers status 3 and the channel refuses the migration), not MoopleDEV's one-month tempban, which the
     * Classic login does not evaluate. Throws when the ban cannot be stored; the caller logs that.
     */
    public void autoban(String reason, int greason) throws java.sql.SQLException {
        autoban(reason, AccountStore.DEFAULT_BAN_MESSAGE, greason);
    }

    /** autoban with the text the player reads at the next login (accounts.banmessage). */
    public void autoban(String reason, String publicMessage, int greason) throws java.sql.SQLException {
        AccountStore.ban(getAccountID(), reason, publicMessage, greason);
        client.disconnect();
    }

    /** The started craft waiting for its completion request, or null. */
    public net.server.channel.handlers.CraftingHandler.Job getCraftingJob() {
        return craftingJob;
    }

    public void setCraftingJob(net.server.channel.handlers.CraftingHandler.Job job) {
        craftingJob = job;
    }

    /** Starts (or renews) a profession kit for KIT_MILLIS. */
    public void useCraftingKit(int profession, long now) {
        craftingKitUntil[profession] = now + server.CraftingFactory.KIT_MILLIS;
    }

    /** Crafting EXP percent of a profession at the time: 110 while its kit runs, else 100. */
    public int craftingExpPercent(int profession, long now) {
        return profession >= 0 && profession < craftingKitUntil.length && now < craftingKitUntil[profession] ? server.CraftingFactory.KIT_EXP_PERCENT : 100;
    }

    /** The summoned pet (MoopleDEV getPet(0)); NagaClassic supports one. */
    public client.inventory.MaplePet getPet() {
        return pet;
    }

    public void setPet(client.inventory.MaplePet pet) {
        this.pet = pet;
    }

    /** MoopleDEV unequipPet: hides the summoned pet, if any. */
    public void unequipPet() throws IOException {
        if (pet == null) {
            return;
        }
        announce(tools.packets.PetPackets.hide(record.id), "local_pet_dismiss");
        pet = null;
    }

    /** Day period (RecurringQuests) of the last recurring quest records sent; -1 before the first field. */
    public int getRecurringQuestDay() {
        return recurringQuestDay;
    }

    public void setRecurringQuestDay(int day) {
        recurringQuestDay = day;
    }

    /** Drops the cached inventories after a committed item change; they are reloaded on next use. */
    public void invalidateInventory() {
        this.inventory = null;
    }

    public MapleClient getClient() {
        return client;
    }

    /** MoopleDEV sendKeymap: the stored function keys and pet auto potions, sent once per login. */
    public void sendKeymap() throws Exception {
        announce(tools.packets.KeymapPackets.getKeymap(KeymapStore.load(record.id), KeymapStore.loadQuickslots(record.id)), "local_keymap");
        int[] autoPotions = KeymapStore.loadAutoPotions(record.id);
        announce(tools.packets.KeymapPackets.petAutoHp(autoPotions[0]), "local_pet_auto_hp");
        announce(tools.packets.KeymapPackets.petAutoMp(autoPotions[1]), "local_pet_auto_mp");
    }

    /** MoopleDEV changeKeybinding for one preset; NagaClassic commits the keys at once. */
    public void changeKeybindings(int preset, Map<Integer, MapleKeyBinding> changes) throws Exception {
        KeymapStore.change(record.id, preset, changes);
    }

    /** NagaClassic: the quick slot bar (32 keys), committed at once. */
    public void changeQuickslots(int[] keys) throws Exception {
        KeymapStore.changeQuickslots(record.id, keys);
    }

    /** Persists one Pet Auto Potion slot (HP or MP). */
    public void changeAutoPotion(boolean mp, int itemId) throws Exception {
        KeymapStore.changeAutoPotion(record.id, mp, itemId);
    }

    public void announce(byte[] packet) {
        client.announce(packet);
    }

    public void announce(byte[] packet, String reason) throws IOException {
        client.announce(packet, reason);
    }

    public long getId() {
        return record.id;
    }

    public long getAccountID() {
        return record.accountId;
    }

    public String getName() {
        return record.name;
    }

    public int getLevel() {
        return record.level;
    }

    public int getJob() {
        return record.runtime.job;
    }

    public long getExp() {
        return record.runtime.experience;
    }

    public int getStr() {
        return record.strength;
    }

    public int getDex() {
        return record.dexterity;
    }

    public int getInt() {
        return record.intelligence;
    }

    public int getLuk() {
        return record.luck;
    }

    public int getHp() {
        return record.runtime.hp;
    }

    public int getMaxHp() {
        return record.runtime.maxHp;
    }

    public int getMp() {
        return record.runtime.mp;
    }

    public int getMaxMp() {
        return record.runtime.maxMp;
    }

    public int getRemainingAp() {
        return record.runtime.abilityPoints;
    }

    /** Classic keeps skill points per skill book (job advancement). */
    public int getRemainingSp(int book) {
        return record.runtime.skillPoints(book);
    }

    public long getMapId() {
        return record.map;
    }

    /** The portal the character spawns at in its map (characters.spawnpoint). */
    public int getInitialSpawnpoint() {
        return record.portal;
    }

    public int getGender() {
        return record.gender;
    }

    public int getSkinColor() {
        return record.skin;
    }

    public int getFace() {
        return record.face;
    }

    public int getHair() {
        return record.hair;
    }

    public boolean isGM() {
        return record.gameMaster && !gmDisabled;
    }

    /** The stored GM flag (characters.gm), also while /gmoff is active. */
    public boolean isGameMasterCharacter() {
        return record.gameMaster;
    }

    /** /gmoff: GM rights are off until this connection ends; nothing is stored. */
    private volatile boolean gmDisabled;

    public void disableGm() {
        gmDisabled = true;
    }

    public boolean isGmDisabled() {
        return gmDisabled;
    }

    /** Whether GM commands are allowed: the account's GM right (accounts.gm), unless /gmoff is active. */
    public boolean canUseGmCommands() throws Exception {
        return GameMasters.enabled(record.accountId) && !gmDisabled;
    }

    /** Items by inventory tab, loaded from the database on first use after each change. */
    public MapleInventory getInventory(MapleInventoryType type) throws Exception {
        Map<MapleInventoryType, MapleInventory> loaded = inventory;
        if (loaded == null) {
            loaded = new EnumMap<>(MapleInventoryType.class);
            for (MapleInventoryType t : MapleInventoryType.values()) {
                loaded.put(t, new MapleInventory(t, t == MapleInventoryType.EQUIPPED ? (short) 31 : ItemFactory.EQUIP_SLOTS));
            }
            for (Pair<Item, MapleInventoryType> entry : ItemFactory.INVENTORY.loadItems(record)) {
                loaded.get(entry.getRight()).addFromDB(entry.getLeft());
            }
            inventory = loaded;
        }
        return loaded.get(type);
    }

    /**
     * MoopleDEV getItemQuantity: how many of the item the character has in its bags, with checkEquipped also worn.
     * Reads the committed items, so a script sees a change made in the same conversation.
     */
    public int getItemQuantity(int itemid, boolean checkEquipped) throws Exception {
        invalidateInventory();
        int quantity = 0;
        for (MapleInventoryType type : MapleInventoryType.values()) {
            if (type != MapleInventoryType.EQUIPPED || checkEquipped) {
                quantity += getInventory(type).countById(itemid);
            }
        }
        return quantity;
    }

    /** MoopleDEV changeMap: warps to the portal of the target map (same path as a portal or script warp). */
    public void changeMap(MapleMap to, MaplePortal pto) throws Exception {
        changeMap(to.getId(), pto.getId());
    }

    public void changeMap(long mapid, int portal) throws Exception {
        if (client != null) {
            client.setShop(null);
            client.setStorage(null);
        }
        client.getGameSession().warp(mapid, portal);
    }

    /** Opens an NPC shop by shop ID and binds it to this client. */
    public boolean openShop(int shopId) throws IOException {
        server.MapleShop shop = server.MapleShopFactory.getInstance().getShop(shopId);
        if (shop == null || client == null) {
            return false;
        }
        shop.sendShop(client);
        return true;
    }

    /** The map the character is on, or null while changing maps or in the Cash Shop. */
    public MapleMap getMap() {
        return map;
    }

    public void setMap(MapleMap map) {
        if (this.map != null && this.map != map && client != null) {
            client.setShop(null);
            client.setStorage(null);
        }
        this.map = map;
    }

    @Override
    public int getObjectId() {
        return (int) record.id;
    }

    @Override
    public void setObjectId(int id) {
        // A character's object ID is its character ID.
    }

    @Override
    public MapleMapObjectType getType() {
        return MapleMapObjectType.PLAYER;
    }

    @Override
    public Point getPosition() {
        return new Point(position);
    }

    @Override
    public void setPosition(Point position) {
        this.position = new Point(position);
        this.positionNanos = System.nanoTime();
    }

    /** Milliseconds since the position was last set (field entry or accepted movement). */
    public long getPositionAgeMillis() {
        return (System.nanoTime() - positionNanos) / 1_000_000L;
    }

    public int getFoothold() {
        return foothold;
    }

    public void setFoothold(int foothold) {
        this.foothold = foothold;
    }

    public int getStance() {
        return stance;
    }

    public void setStance(int stance) {
        this.stance = stance;
    }

    /** Other characters this one currently sees; guarded by the map lock. */
    public Set<MapleCharacter> getVisiblePlayers() {
        return visiblePlayers;
    }

    @Override
    public String toString() {
        return record.name;
    }

    // ---- Temporary stats and cooldowns (MoopleDEV registerEffect / cancelEffect / cancelAllBuffs, addCooldown) ----

    /** One active buff (MoopleDEV MapleBuffStatValueHolder): its effect, start and end. */
    public static final class BuffHolder {
        public final server.MapleStatEffect effect;
        public final long startTime, endsAt;
        java.util.concurrent.ScheduledFuture<?> schedule;

        BuffHolder(server.MapleStatEffect effect, long startTime) {
            this.effect = effect;
            this.startTime = startTime;
            this.endsAt = effect.isToggle() ? Long.MAX_VALUE : startTime + effect.getDuration();
        }

        public boolean isActive(long now) {
            return endsAt > now;
        }

        /** Milliseconds left at the given time, at least 0; 0 for a toggle, which has no end. */
        public int remaining(long now) {
            return effect.isToggle() ? 0 : (int) Math.max(0, Math.min(Integer.MAX_VALUE, endsAt - now));
        }
    }

    /**
     * Guards effects, cooldowns and effectsClosed. Packets are collected under it and sent after it is
     * released, so it is never held together with a map lock (observers read getForeignBuffs under the map lock).
     */
    private final Object effectLock = new Object();
    private final Map<Integer, BuffHolder> effects = new java.util.LinkedHashMap<>();
    private final Map<Integer, Long> cooldowns = new java.util.HashMap<>();
    private boolean effectsClosed, effectsHidden;
    private volatile long lastWhisperSenderId;

    /** Records the last whisper sender ID so an immediate client block bounce (0x22 @ 0x14184AFD0 case 2) can reply. */
    public void noteWhisperFrom(long senderId) {
        lastWhisperSenderId = senderId;
    }

    /** Consumes the last whisper sender ID for client-side block reply verification. */
    public boolean consumeWhisperFrom(long senderId) {
        if (lastWhisperSenderId == senderId) {
            lastWhisperSenderId = 0;
            return true;
        }
        return false;
    }

    /** One packet for the local client (foreign false) or for the others on the map. */
    private static final class Outgoing {
        final byte[] packet;
        final String reason;
        final boolean foreign;

        Outgoing(byte[] packet, String reason, boolean foreign) {
            this.packet = packet;
            this.reason = reason;
            this.foreign = foreign;
        }
    }

    /**
     * MoopleDEV registerEffect: gives a timed buff. A second cast of the same source replaces it. Another buff
     * with one of its standard stats ends first, because a standard stat holds one value; indie stats add up
     * per source. The local client gets TEMPORARY_STAT_SET, the others on the map GIVE_FOREIGN_BUFF.
     */
    public void registerEffect(server.MapleStatEffect effect) throws IOException {
        if (!effect.isBuff()) return;
        java.util.List<Outgoing> out = new java.util.ArrayList<>();
        synchronized (effectLock) {
            if (effectsClosed) return;
            removeEffect(effect.getSourceId(), false, out);
            for (Integer other : new java.util.ArrayList<>(effects.keySet())) {
                for (TemporaryStat stat : effects.get(other).effect.getStatups().keySet()) {
                    if (!stat.indie && effect.getStatups().containsKey(stat)) {
                        removeEffect(other, true, out);
                        break;
                    }
                }
            }
            BuffHolder holder = new BuffHolder(effect, System.currentTimeMillis());
            effects.put(effect.getSourceId(), holder);
            out.add(new Outgoing(localBuff(holder), "local_buff", false));
            out.add(new Outgoing(tools.packets.BuffPackets.giveForeignBuff(record.id, effect.getStatups(), indieEntries()), null, true));
            if (!effect.isToggle()) holder.schedule = server.TimerManager.getInstance().schedule(() -> expire(holder), effect.getDuration());
            if (effect.getStatups().containsKey(TemporaryStat.REGEN)) scheduleRegeneration(holder, effect.getDuration() / REGEN_INTERVAL_MS);
        }
        send(out);
    }

    /** MoopleDEV cancelEffect: ends the buff of this source (skill ID or -item ID) and tells the clients. */
    public void cancelEffect(int sourceId) throws IOException {
        java.util.List<Outgoing> out = new java.util.ArrayList<>();
        synchronized (effectLock) {
            removeEffect(sourceId, true, out);
        }
        send(out);
    }

    /** MoopleDEV cancelEffectFromBuffStat: ends every buff that gives this stat. */
    public void cancelEffects(TemporaryStat stat) throws IOException {
        java.util.List<Outgoing> out = new java.util.ArrayList<>();
        synchronized (effectLock) {
            for (BuffHolder holder : new java.util.ArrayList<>(effects.values())) {
                if (holder.effect.getStatups().containsKey(stat)) removeEffect(holder.effect.getSourceId(), true, out);
            }
        }
        send(out);
    }

    /**
     * MoopleDEV cancelAllBuffs(true) when the character leaves the server: timers stop, nothing is sent, and no
     * later buff (a delayed party buff) is accepted.
     */
    public void cancelAllBuffs() {
        if (client != null) {
            client.setShop(null);
            client.setStorage(null);
        }
        synchronized (effectLock) {
            effectsClosed = true;
            for (BuffHolder holder : effects.values()) {
                if (holder.schedule != null) holder.schedule.cancel(false);
            }
            effects.clear();
        }
    }

    /** MoopleDEV getBuffedValue: the value of an active standard stat, or null. */
    public Integer getBuffedValue(TemporaryStat stat) {
        synchronized (effectLock) {
            for (BuffHolder holder : effects.values()) {
                Integer value = holder.effect.getStatups().get(stat);
                if (value != null) return value;
            }
            return null;
        }
    }

    private int equipStatSum(String stat) throws IOException {
        int sum = 0;
        for (int itemId : record.equipment.values()) {
            sum += ClassicEquipment.getStat(itemId, stat);
        }
        return sum;
    }

    public int getTotalStr() throws IOException {
        return getStr() + equipStatSum("incSTR");
    }

    public int getTotalDex() throws IOException {
        return getDex() + equipStatSum("incDEX");
    }

    public int getTotalInt() throws IOException {
        return getInt() + equipStatSum("incINT");
    }

    public int getTotalLuk() throws IOException {
        return getLuk() + equipStatSum("incLUK");
    }

    public int getTotalWatk() throws IOException {
        return equipStatSum("incPAD");
    }

    /** Attack Power from active buffs (PAD / INDIE_PAD). */
    public int getAttackPower() {
        int power = 0;
        synchronized (effectLock) {
            for (BuffHolder holder : effects.values()) {
                power += holder.effect.getStatups().getOrDefault(TemporaryStat.PAD, 0)
                        + holder.effect.getStatups().getOrDefault(TemporaryStat.INDIE_PAD, 0);
            }
        }
        return power;
    }

    /**
     * Classic MagicTotal (MeowDB Dealing Damage): floor(TotalINT / 2) + EquipmentMATK + BuffMATK.
     */
    public int getTotalMagic() throws IOException {
        int totalInt = getTotalInt();
        int equipMatk = equipStatSum("incMAD");
        int buffMatk = 0;
        synchronized (effectLock) {
            for (BuffHolder holder : effects.values()) {
                buffMatk += holder.effect.getStatups().getOrDefault(TemporaryStat.MAD, 0)
                        + holder.effect.getStatups().getOrDefault(TemporaryStat.INDIE_MAD, 0);
            }
        }
        return constants.ClassicFormulas.magicTotal(totalInt, equipMatk, buffMatk);
    }

    public static final int SKILL_IMPROVED_HP_RECOVERY = 1000000;
    public static final int SKILL_IMPROVED_MP_RECOVERY = 2000000;

    /** Passive item HP/MP recovery percentage bonus (Improved HP/MP Recovery y). */
    public int getItemRecoveryBonus(boolean mp) throws Exception {
        int skillId = mp ? SKILL_IMPROVED_MP_RECOVERY : SKILL_IMPROVED_HP_RECOVERY;
        if (!constants.ClassicJobs.matchesSkillLineage(getJob(), ClassicJobs.skillBook(skillId))) {
            return 0;
        }
        int level = getSkillLevel(skillId);
        if (level <= 0) return 0;
        Skill skill = SkillFactory.getSkill(skillId);
        server.MapleStatEffect effect = skill == null ? null : skill.getEffect(level);
        return effect == null ? 0 : effect.getY();
    }

    /** Percentage that an active Bless adds to the healing this character receives (its WZ x; String.wz 2301003). */
    public int getHealBonus() {
        synchronized (effectLock) {
            for (BuffHolder holder : effects.values()) {
                if (holder.effect.getStatups().containsKey(TemporaryStat.BLESS)) return holder.effect.getX();
            }
            return 0;
        }
    }

    private long healPaidUntil;
    private int healUndeadTargets;

    /**
     * One Heal cast sends MAGIC_ATTACK and then SPECIAL_MOVE (client 2983BB0). The attack pays; this lets the following
     * SPECIAL_MOVE pass once without a second payment. Session lock.
     */
    public void setHealPaid() {
        setHealPaid(0);
    }

    public void setHealPaid(int undeadTargets) {
        healPaidUntil = System.currentTimeMillis() + 3000;
        healUndeadTargets = Math.max(0, undeadTargets);
    }

    /** Uses up the payment of the attack; false when there is none, then the cast pays itself. Session lock. */
    public boolean takeHealPayment() {
        boolean paid = healPaidUntil > System.currentTimeMillis();
        healPaidUntil = 0;
        if (!paid) healUndeadTargets = 0;
        return paid;
    }

    /** Consumes the undead target count recorded by the preceding Heal MAGIC_ATTACK. Session lock. */
    public int takeHealUndeadTargets() {
        int count = healUndeadTargets;
        healUndeadTargets = 0;
        return count;
    }

    /** MoopleDEV skillisCooling: whether the skill's WZ cooltime from an earlier cast is still running. */
    public boolean skillIsCooling(int skillId) {
        synchronized (effectLock) {
            Long until = cooldowns.get(skillId);
            return until != null && until > System.currentTimeMillis();
        }
    }

    /** MoopleDEV addCooldown: starts the cooltime (seconds, from Skill.wz) of a cast and shows it in the client. */
    public void addCooldown(int skillId, int seconds) throws IOException {
        if (seconds <= 0 || record.runtime.noCooldown) return;
        synchronized (effectLock) {
            cooldowns.put(skillId, System.currentTimeMillis() + seconds * 1000L);
        }
        announce(tools.packets.BuffPackets.skillCooldown(skillId, seconds), "local_skill_cooldown");
    }

    /** Recovery 1001 heals x every 5 s: String.wz gives 24 HP in 30 s for x = 4. */
    private static final int REGEN_INTERVAL_MS = 5000;

    private void scheduleRegeneration(BuffHolder holder, int ticks) {
        if (ticks <= 0) return;
        server.TimerManager.getInstance().schedule(() -> {
            synchronized (effectLock) {
                if (effectsClosed || effects.get(holder.effect.getSourceId()) != holder) return;
            }
            try {
                heal(holder.effect.getStatups().get(TemporaryStat.REGEN), 0);
            } catch (Exception failure) {
                LOG.log(Level.WARNING, "Recovery could not be applied to character " + record.id, failure);
            }
            scheduleRegeneration(holder, ticks - 1);
        }, REGEN_INTERVAL_MS);
    }

    /**
     * MoopleDEV TakeDamageHandler: HP falls by the damage, to 0 at the lowest. With Magic Guard the value's percentage
     * of the damage comes from MP, at most the current MP (the client computes the same share, 28BFB68..28BFBB6). At 0 HP
     * all buffs end, Classic death EXP loss applies (unless protected by a Safety Charm), and the client opens its revive dialog.
     */
    public void takeDamage(int damage) throws Exception {
        Integer guard = getBuffedValue(TemporaryStat.MAGIC_GUARD);
        VitalsStore.HurtResult hurt = tools.DatabaseConnection.inOptionalTransaction(
                c -> VitalsStore.hurt(c, record.accountId, record.id, damage, guard == null ? 0 : guard, System.currentTimeMillis()));
        if (hurt == null) return;
        StatStore.Snapshot state = hurt.state;
        recordExpActivity();
        reloadRecord();
        announce(tools.packets.StatPackets.recovery(state), "local_damage");
        if (state.hp == 0) {
            if (hurt.safetyCharm != null) {
                announce(tools.packets.InventoryPackets.quantityChanged(hurt.safetyCharm), "local_safety_charm");
            } else {
                if (hurt.expLost > 0) {
                    announce(tools.packets.StatPackets.runtimeStats(state, StatStore.Column.EXPERIENCE), "local_death_exp");
                }
            }
            java.util.List<Outgoing> out = new java.util.ArrayList<>();
            synchronized (effectLock) {
                for (Integer source : new java.util.ArrayList<>(effects.keySet())) removeEffect(source, true, out);
            }
            send(out);
        }
    }

    /** MoopleDEV addMPHP for a recovery: commits, capped at the current maxima, and tells the client. A dead character stays dead. */
    public void heal(long hp, long mp) throws Exception {
        net.server.channel.ClassicGameSession session = client.getGameSession();
        if (session == null) return;
        synchronized (session) {
            StatStore.Snapshot state = tools.DatabaseConnection.inOptionalTransaction(c -> {
                StatStore.Snapshot before = StatStore.read(c, record.id);
                if (before == null || before.hp <= 0) {
                    return null;
                }
                return VitalsStore.heal(c, record.id, hp, mp);
            });
            if (state == null) return;
            reloadRecord();
            announce(tools.packets.StatPackets.recovery(state), "local_recovery");
        }
    }

    private void expire(BuffHolder holder) {
        java.util.List<Outgoing> out = new java.util.ArrayList<>();
        synchronized (effectLock) {
            if (effectsClosed || effects.get(holder.effect.getSourceId()) != holder) return;
            removeEffect(holder.effect.getSourceId(), true, out);
        }
        try {
            send(out);
        } catch (IOException failure) {
            LOG.log(Level.FINE, "Buff expiry could not be sent", failure);
        }
    }

    /** Ends one buff; with announce, the clients are told; the local reset carries the indie entries that stay. */
    private void removeEffect(int sourceId, boolean announce, java.util.List<Outgoing> out) {
        BuffHolder holder = effects.remove(sourceId);
        if (holder == null) return;
        if (holder.schedule != null) holder.schedule.cancel(false);
        if (!announce || effectsClosed) return;
        java.util.Set<TemporaryStat> stats = java.util.EnumSet.copyOf(holder.effect.getStatups().keySet());
        out.add(new Outgoing(tools.packets.BuffPackets.cancelBuff(stats, indieEntries()), "local_buff_end", false));
        out.add(new Outgoing(tools.packets.BuffPackets.cancelForeignBuff(record.id, stats), null, true));
        // The remote reset drops the whole stat; buffs that share an indie stat with the ended one are set again.
        long now = System.currentTimeMillis();
        for (BuffHolder other : effects.values()) {
            if (other.isActive(now) && !java.util.Collections.disjoint(other.effect.getStatups().keySet(), stats)) {
                out.add(new Outgoing(tools.packets.BuffPackets.giveForeignBuff(record.id, other.effect.getStatups(), indieEntries()), null, true));
            }
        }
    }

    /** Every active entry of an indie stat; each buff packet carries all entries of its stats. Under effectLock. */
    private java.util.List<tools.packets.BuffPackets.Indie> indieEntries() {
        long now = System.currentTimeMillis();
        java.util.List<tools.packets.BuffPackets.Indie> entries = new java.util.ArrayList<>();
        for (BuffHolder holder : effects.values()) {
            if (!holder.isActive(now)) continue;
            holder.effect.getStatups().forEach((stat, value) -> {
                if (stat.indie) {
                    entries.add(new tools.packets.BuffPackets.Indie(stat, holder.effect.getSourceId(), value,
                            (int) Math.max(0, now - holder.startTime), holder.effect.getDuration()));
                }
            });
        }
        return entries;
    }

    /** The local TEMPORARY_STAT_SET of an active buff with its remaining time. Under effectLock. */
    private byte[] localBuff(BuffHolder holder) {
        server.MapleStatEffect effect = holder.effect;
        return tools.packets.BuffPackets.giveBuff(effect.getStatups(), effect.getSourceId(), holder.remaining(System.currentTimeMillis()), indieEntries(),
                effect.has("speed") ? effect.getValue("speed") : 0);
    }

    /** GIVE_FOREIGN_BUFF of every active buff, for a player who starts to see this character. */
    public java.util.List<byte[]> getForeignBuffs() {
        synchronized (effectLock) {
            long now = System.currentTimeMillis();
            java.util.List<byte[]> packets = new java.util.ArrayList<>();
            for (BuffHolder holder : effects.values()) {
                if (holder.isActive(now)) packets.add(tools.packets.BuffPackets.giveForeignBuff(record.id, holder.effect.getStatups(), indieEntries()));
            }
            return packets;
        }
    }

    /**
     * While the character is in the Cash Shop its buffs keep running (MoopleDEV keeps their start time) but no
     * buff packet is sent: the Cash Shop client has no field. resendEffects restores them after the field load.
     */
    public void setEffectsHidden(boolean hidden) {
        synchronized (effectLock) {
            effectsHidden = hidden;
        }
    }

    /**
     * After a full field load (CharacterData resets the client's temporary stats, e.g. leaving the Cash Shop):
     * every active buff again with its remaining time. Others see them through MapleMap when it shows this
     * character.
     */
    public void resendEffects() throws IOException {
        java.util.List<Outgoing> out = new java.util.ArrayList<>();
        synchronized (effectLock) {
            long now = System.currentTimeMillis();
            for (BuffHolder holder : effects.values()) {
                if (holder.isActive(now)) {
                    out.add(new Outgoing(localBuff(holder), "local_buff_restore", false));
                }
            }
            cooldowns.values().removeIf(until -> until <= now);
            cooldowns.forEach((skill, until) -> out.add(new Outgoing(
                    tools.packets.BuffPackets.skillCooldown(skill, (int) ((until - now + 999) / 1000)), "local_skill_cooldown_restore", false)));
        }
        send(out);
    }

    /** Sends collected packets outside effectLock: local ones to this client, foreign ones to the map. */
    private void send(java.util.List<Outgoing> out) throws IOException {
        synchronized (effectLock) {
            if (effectsHidden) return;
        }
        for (Outgoing packet : out) {
            if (!packet.foreign) {
                announce(packet.packet, packet.reason);
            } else {
                MapleMap current = map;
                if (current != null) current.broadcastMessage(this, packet.packet, false);
            }
        }
    }

    /** Reloads the committed record after a change committed by a store (MoopleDEV keeps it in memory). */
    public void reloadRecord() throws Exception {
        CharacterStore.Stored fresh = CharacterStore.find(record.accountId, record.id);
        if (fresh == null) throw new IOException("Character no longer exists");
        setRecord(fresh);
    }
}
