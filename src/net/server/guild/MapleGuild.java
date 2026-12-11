// Credits: NagasakiGG
package net.server.guild;

import client.CharacterStore;
import client.GuildStore;
import client.MapleCharacter;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import net.server.channel.ClassicGameSession;
import net.server.world.World;
import server.maps.MapleMap;
import tools.DatabaseConnection;
import tools.packets.FieldPackets;
import tools.packets.GuildPackets;
import tools.packets.SocialPackets;
import tools.packets.StatPackets;

/**
 * Guild flows (MoopleDEV MapleGuild / GuildOperationHandler): an NPC opens a contract, the client answers with
 * the guild request; the guild window sends invitations, rank and notice changes directly. Costs, levels and
 * capacities are Classic's (meowDB).
 */
public final class MapleGuild {

    /** MSCW 3.0 (meowDB): founding at Mariel, a custom or a random emblem at Inky. */
    public static final long CREATE_GUILD_COST = 500_000L, CHANGE_EMBLEM_COST = 1_000_000L, RANDOM_EMBLEM_COST = 250_000L;
    /** MSCW 3.0 (meowDB): Mariel founds guilds from level 25; invitations from level 10. */
    public static final int CREATE_GUILD_MIN_LEVEL = 25, JOIN_MIN_LEVEL = 10;
    /** MSCW 3.0 (meowDB): the guild tag runs 30 days; a guild without a level 25+ member online turns dormant. */
    public static final int TAG_DAYS = 30, ACTIVE_MIN_LEVEL = 25;

    /** C2S 0x0182 subtypes (0x142C4F440 .. 0x142C4FEB0). */
    public static final int REQUEST_CREATE = 0x00, REQUEST_DISSOLVE = 0x01, REQUEST_EXPAND = 0x02, REQUEST_INVITE = 0x04,
            REQUEST_ANSWER_INVITE = 0x05, REQUEST_LEAVE = 0x06, REQUEST_EXPEL = 0x07, REQUEST_RANK = 0x08,
            REQUEST_MASTER = 0x09, REQUEST_RANKS = 0x0A, REQUEST_NOTICES = 0x0B, REQUEST_EMBLEM = 0x0C,
            REQUEST_DELETE_EMBLEM = 0x0D, REQUEST_RANDOM_EMBLEM = 0x0E, REQUEST_TAG = 0x0F, REQUEST_DECLINE = 0x11,
            REQUEST_EMBLEM_SEEN = 0x12;

    /** UI.wz Guild.img/guildEmblem: backgrounds 1000..1030, mark categories, 16 colours each. */
    private static final int[][] MARKS = {{2000, 2020}, {3000, 3006}, {4000, 4021}, {5000, 5035}, {9000, 9026}};
    private static final int BACKGROUND_FIRST = 1000, BACKGROUND_LAST = 1030, COLORS = 16;

    private static final String NAME_PATTERN = "[A-Za-z0-9]{3,12}";
    /** Notice and description length of the guild window and the guilds table. */
    public static final int NOTICE_LIMIT = 150;

    /** The contract each character was offered by an NPC; one at a time. */
    private static final Map<Long, Contract> CONTRACTS = new ConcurrentHashMap<>();
    /** Open invitations by invited character. */
    private static final Map<Long, Invite> INVITES = new ConcurrentHashMap<>();

    private static final class Contract {

        final int kind, capacity;
        final long fee;

        Contract(int kind, long fee, int capacity) {
            this.kind = kind;
            this.fee = fee;
            this.capacity = capacity;
        }
    }

    private static final class Invite {

        final int guildId;
        final long inviterId;

        Invite(int guildId, long inviterId) {
            this.guildId = guildId;
            this.inviterId = inviterId;
        }
    }

    private interface Task {

        GuildStore.Change run(Connection c) throws SQLException;
    }

    private MapleGuild() {
    }

    /** meowDB: each 5 places cost 50,000 more, from 250,000 (20 -> 25) to 2,000,000 (195 -> 200). */
    public static long expansionCost(int capacity) {
        return 250_000L + steps(capacity) * 50_000L;
    }

    /** meowDB: 500,000 for 20 places, 50,000 more per 5 places, 2,300,000 for 200. */
    public static long tagCost(int capacity) {
        return 500_000L + steps(capacity) * 50_000L;
    }

    private static int steps(int capacity) {
        return Math.max(0, capacity - GuildStore.DEFAULT_CAPACITY) / GuildStore.CAPACITY_STEP;
    }

    // ---- NPC contracts -------------------------------------------------------------------------------------

    /** Mariel: opens the founding contract; the player writes the guild name into it. */
    public static void offerCreation(ClassicGameSession session) throws IOException {
        offer(session, new Contract(GuildPackets.CONTRACT_CREATE, CREATE_GUILD_COST, 0),
                GuildPackets.contract(GuildPackets.CONTRACT_CREATE, "", CREATE_GUILD_COST));
    }

    /** Mariel: dissolve contract (the master of a guild without other members). */
    public static void offerDissolve(ClassicGameSession session) throws Exception {
        GuildStore.Guild guild = ownGuild(session);
        if (guild != null) {
            offer(session, new Contract(GuildPackets.CONTRACT_DISSOLVE, 0, guild.capacity),
                    GuildPackets.contract(GuildPackets.CONTRACT_DISSOLVE, guild.name, 0));
        }
    }

    /** Mariel: five more places for the current price. */
    public static void offerExpansion(ClassicGameSession session) throws Exception {
        GuildStore.Guild guild = ownGuild(session);
        if (guild != null && guild.capacity < GuildStore.MAX_CAPACITY) {
            long fee = expansionCost(guild.capacity);
            int to = Math.min(GuildStore.MAX_CAPACITY, guild.capacity + GuildStore.CAPACITY_STEP);
            offer(session, new Contract(GuildPackets.CONTRACT_EXPAND, fee, guild.capacity),
                    GuildPackets.expansionContract(guild.name, fee, guild.capacity, to));
        }
    }

    /** Inky: opens the emblem editor; the change is charged when the player confirms it. */
    public static void offerEmblem(ClassicGameSession session) throws Exception {
        offerEmblemContract(session, GuildPackets.CONTRACT_EMBLEM, CHANGE_EMBLEM_COST);
    }

    public static void offerRandomEmblem(ClassicGameSession session) throws Exception {
        offerEmblemContract(session, GuildPackets.CONTRACT_RANDOM_EMBLEM, RANDOM_EMBLEM_COST);
    }

    public static void offerDeleteEmblem(ClassicGameSession session) throws Exception {
        offerEmblemContract(session, GuildPackets.CONTRACT_DELETE_EMBLEM, 0);
    }

    private static void offerEmblemContract(ClassicGameSession session, int kind, long fee) throws Exception {
        GuildStore.Guild guild = GuildStore.load(guildId(session.currentCharacter().id));
        if (guild != null) {
            offer(session, new Contract(kind, fee, guild.capacity), GuildPackets.contract(kind, guild.name, fee));
        }
    }

    /** Inky: guild tag for 30 days, priced by the guild's capacity. */
    public static void offerTag(ClassicGameSession session) throws Exception {
        GuildStore.Guild guild = ownGuild(session);
        if (guild != null) {
            long fee = tagCost(guild.capacity);
            offer(session, new Contract(GuildPackets.CONTRACT_TAG, fee, guild.capacity),
                    GuildPackets.tagContract(guild.name, fee, TAG_DAYS));
        }
    }

    /** The guild the character leads, or null. */
    private static GuildStore.Guild ownGuild(ClassicGameSession session) throws Exception {
        long id = session.currentCharacter().id;
        GuildStore.Guild guild = GuildStore.load(guildId(id));
        return guild != null && guild.leader == id ? guild : null;
    }

    private static void offer(ClassicGameSession session, Contract contract, byte[] packet) throws IOException {
        CONTRACTS.put(session.currentCharacter().id, contract);
        session.sendSocial(packet, "local_guild_contract");
    }

    private static Contract take(ClassicGameSession session, int kind) {
        long id = session.currentCharacter().id;
        Contract contract = CONTRACTS.get(id);
        if (contract == null || contract.kind != kind) {
            return null;
        }
        CONTRACTS.remove(id, contract);
        return contract;
    }

    /** C2S 0x11: the contract of this kind was declined or closed. */
    public static boolean decline(ClassicGameSession session, int kind) {
        return take(session, kind) != null;
    }

    /** C2S 0x00: the founding contract was signed with this name. */
    public static boolean create(ClassicGameSession session, String name) throws Exception {
        Contract contract = take(session, GuildPackets.CONTRACT_CREATE);
        if (contract == null) {
            return false;
        }
        long founder = session.currentCharacter().id;
        if (!name.matches(NAME_PATTERN) || name.matches(GuildStore.DORMANT_NAME)) {
            fail(session, REQUEST_CREATE, GuildStore.NAME_INVALID);
            return true;
        }
        GuildStore.Change change = change(session, REQUEST_CREATE,
                c -> GuildStore.create(c, founder, name, contract.fee, CREATE_GUILD_MIN_LEVEL));
        if (change != null) {
            GuildStore.Guild guild = GuildStore.load(change.guildId);
            session.sendSocial(GuildPackets.guildInfo(guild, MapleGuild::isOnline, System.currentTimeMillis()),
                    "local_guild_created");
            refreshNameTags(guild);
        }
        return true;
    }

    /** C2S 0x01: the dissolve contract was accepted. */
    public static boolean dissolve(ClassicGameSession session) throws Exception {
        if (take(session, GuildPackets.CONTRACT_DISSOLVE) == null) {
            return false;
        }
        long id = session.currentCharacter().id;
        GuildStore.Guild before = GuildStore.load(GuildStore.guildId(id));
        if (change(session, REQUEST_DISSOLVE, c -> GuildStore.dissolve(c, id)) != null) {
            session.sendSocial(GuildPackets.dissolved(), "local_guild_dissolved");
            if (before != null) {
                for (GuildStore.Member member : before.members) {
                    refreshNameTag(member.id, null);
                }
            }
        }
        return true;
    }

    /** C2S 0x02: the expansion contract was accepted. */
    public static boolean expand(ClassicGameSession session) throws Exception {
        Contract contract = take(session, GuildPackets.CONTRACT_EXPAND);
        if (contract == null) {
            return false;
        }
        long id = session.currentCharacter().id;
        GuildStore.Change change = change(session, REQUEST_EXPAND, c -> GuildStore.expand(c, id, contract.capacity, contract.fee));
        if (change != null) {
            GuildStore.Guild guild = GuildStore.load(change.guildId);
            broadcast(guild, 0, GuildPackets.capacityChanged(guild.capacity), "local_guild_capacity");
        }
        return true;
    }

    /** C2S 0x0F: the guild tag contract was accepted. */
    public static boolean buyTag(ClassicGameSession session) throws Exception {
        Contract contract = take(session, GuildPackets.CONTRACT_TAG);
        if (contract == null) {
            return false;
        }
        long id = session.currentCharacter().id;
        GuildStore.Change change = change(session, REQUEST_TAG,
                c -> GuildStore.buyTag(c, id, contract.capacity, contract.fee, TAG_DAYS));
        if (change != null) {
            GuildStore.Guild guild = GuildStore.load(change.guildId);
            broadcast(guild, 0, GuildPackets.tagChanged(guild, System.currentTimeMillis()), "local_guild_tag");
            refreshNameTags(guild);
        }
        return true;
    }

    /** C2S 0x0C: the emblem editor was confirmed. */
    public static boolean changeEmblem(ClassicGameSession session, int logoBG, int logoBGColor, int logo, int logoColor)
            throws Exception {
        Contract contract = take(session, GuildPackets.CONTRACT_EMBLEM);
        if (contract == null) {
            return false;
        }
        if (!validEmblem(logoBG, logoBGColor, logo, logoColor)) {
            fail(session, REQUEST_EMBLEM, GuildStore.CANNOT_PROCESS);
            return true;
        }
        setEmblem(session, REQUEST_EMBLEM, contract.fee, new int[]{logoBG, logoBGColor, logo, logoColor});
        return true;
    }

    /** C2S 0x0D: the delete emblem contract was accepted. */
    public static boolean deleteEmblem(ClassicGameSession session) throws Exception {
        Contract contract = take(session, GuildPackets.CONTRACT_DELETE_EMBLEM);
        if (contract == null) {
            return false;
        }
        setEmblem(session, REQUEST_DELETE_EMBLEM, contract.fee, new int[4]);
        return true;
    }

    /** C2S 0x0E: the random emblem contract was accepted; the client shows old and new emblem (0x18). */
    public static boolean randomEmblem(ClassicGameSession session) throws Exception {
        Contract contract = take(session, GuildPackets.CONTRACT_RANDOM_EMBLEM);
        if (contract == null) {
            return false;
        }
        GuildStore.Guild before = GuildStore.load(guildId(session.currentCharacter().id));
        if (before == null) {
            fail(session, REQUEST_RANDOM_EMBLEM, GuildStore.NOT_IN_GUILD);
            return true;
        }
        GuildStore.Guild guild = setEmblem(session, REQUEST_RANDOM_EMBLEM, contract.fee, randomEmblem());
        if (guild != null) {
            int[] old = {before.logoBG, before.logoBGColor, before.logo, before.logoColor};
            session.sendSocial(GuildPackets.emblemCompare(old, guild), "local_guild_emblem_random");
        }
        return true;
    }

    private static GuildStore.Guild setEmblem(ClassicGameSession session, int request, long fee, int[] emblem) throws Exception {
        long id = session.currentCharacter().id;
        GuildStore.Change change = change(session, request,
                c -> GuildStore.changeEmblem(c, id, emblem[0], emblem[1], emblem[2], emblem[3], fee));
        if (change == null) {
            return null;
        }
        GuildStore.Guild guild = GuildStore.load(change.guildId);
        session.sendSocial(GuildPackets.emblemChanged(guild, ""), "local_guild_emblem");
        broadcast(guild, id, GuildPackets.emblemChanged(guild, session.currentCharacter().name), "local_guild_emblem");
        refreshNameTags(guild);
        return guild;
    }

    static boolean validEmblem(int logoBG, int logoBGColor, int logo, int logoColor) {
        boolean background = logoBG == 0 && logoBGColor == 0
                || logoBG >= BACKGROUND_FIRST && logoBG <= BACKGROUND_LAST && logoBGColor >= 1 && logoBGColor <= COLORS;
        if (!background || logoColor < 1 || logoColor > COLORS) {
            return false;
        }
        for (int[] range : MARKS) {
            if (logo >= range[0] && logo <= range[1]) {
                return true;
            }
        }
        return false;
    }

    private static int[] randomEmblem() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        int marks = 0;
        for (int[] range : MARKS) {
            marks += range[1] - range[0] + 1;
        }
        int pick = random.nextInt(marks), logo = 0;
        for (int[] range : MARKS) {
            int size = range[1] - range[0] + 1;
            if (pick < size) {
                logo = range[0] + pick;
                break;
            }
            pick -= size;
        }
        return new int[]{random.nextInt(BACKGROUND_FIRST, BACKGROUND_LAST + 1), random.nextInt(1, COLORS + 1),
                logo, random.nextInt(1, COLORS + 1)};
    }

    // ---- Guild window --------------------------------------------------------------------------------------

    /** C2S 0x04: invite by name; the invited character must be online, level 10+ and without a guild. */
    public static boolean invite(ClassicGameSession session, String name) throws Exception {
        CharacterStore.Stored inviter = session.currentCharacter();
        CharacterStore.Stored target = name.matches(NAME_PATTERN) ? CharacterStore.findByName(name) : null;
        ClassicGameSession peer = target == null ? null : World.getInstance(0).getGameSession(target.id);
        if (peer == null || peer.isInCashShop()) {
            fail(session, REQUEST_INVITE, GuildStore.NOT_ONLINE);
            return true;
        }
        if (target.id == inviter.id) {
            fail(session, REQUEST_INVITE, GuildStore.NOT_TO_MEMBER);
            return true;
        }
        GuildStore.Change[] check = new GuildStore.Change[1];
        DatabaseConnection.inOptionalTransaction(c -> {
            check[0] = GuildStore.checkInvite(c, inviter.id);
            return null;
        });
        if (!check[0].ok()) {
            fail(session, REQUEST_INVITE, check[0].failure);
            return true;
        }
        if (GuildStore.guildId(target.id) != 0) {
            fail(session, REQUEST_INVITE, GuildStore.ALREADY_IN_GUILD);
            return true;
        }
        if (peer.getPlayer().getLevel() < JOIN_MIN_LEVEL) {
            fail(session, REQUEST_INVITE, GuildStore.LEVEL_TOO_LOW);
            return true;
        }
        GuildStore.Guild guild = GuildStore.load(check[0].guildId);
        INVITES.put(target.id, new Invite(guild.id, inviter.id));
        peer.sendSocial(GuildPackets.invite(guild.id, guild.name, inviter.name), "local_guild_invite");
        session.sendSocial(GuildPackets.invited(target.name), "local_guild_invited");
        return true;
    }

    /** C2S 0x05: answer to an invitation of this guild. */
    public static boolean answerInvite(ClassicGameSession session, int guildId, boolean accept) throws Exception {
        CharacterStore.Stored self = session.currentCharacter();
        Invite invite = INVITES.get(self.id);
        if (invite == null || invite.guildId != guildId || !INVITES.remove(self.id, invite)) {
            return false;
        }
        if (!accept) {
            ClassicGameSession inviter = World.getInstance(0).getGameSession(invite.inviterId);
            if (inviter != null) {
                inviter.sendSocial(GuildPackets.inviteDeclined(self.name), "local_guild_invite_declined");
            }
            return true;
        }
        if (change(session, REQUEST_ANSWER_INVITE, c -> GuildStore.join(c, self.id, guildId, JOIN_MIN_LEVEL)) == null) {
            return true;
        }
        GuildStore.Guild guild = GuildStore.load(guildId);
        session.sendSocial(GuildPackets.guildInfo(guild, MapleGuild::isOnline, System.currentTimeMillis()), "local_guild_joined");
        broadcast(guild, self.id, GuildPackets.memberJoined(guild.member(self.id), true), "local_guild_member_joined");
        refreshNameTag(self.id, guild);
        GuildStore.touch(self.id, ACTIVE_MIN_LEVEL);
        return true;
    }

    /** C2S 0x06: leave the guild (the client offers it to everyone but the master). */
    public static boolean leave(ClassicGameSession session) throws Exception {
        long id = session.currentCharacter().id;
        GuildStore.Change change = change(session, REQUEST_LEAVE, c -> GuildStore.leave(c, id));
        if (change != null) {
            byte[] packet = GuildPackets.memberLeft(id, false);
            session.sendSocial(packet, "local_guild_left");
            broadcast(GuildStore.load(change.guildId), id, packet, "local_guild_member_left");
            refreshNameTag(id, null);
        }
        return true;
    }

    /** C2S 0x07: expel a lower rank. */
    public static boolean expel(ClassicGameSession session, long targetId) throws Exception {
        long id = session.currentCharacter().id;
        GuildStore.Change change = change(session, REQUEST_EXPEL, c -> GuildStore.expel(c, id, targetId));
        if (change != null) {
            byte[] packet = GuildPackets.memberLeft(targetId, true);
            ClassicGameSession target = World.getInstance(0).getGameSession(targetId);
            if (target != null) {
                sendPeer(target, packet, "local_guild_expelled");
            }
            broadcast(GuildStore.load(change.guildId), 0, packet, "local_guild_member_expelled");
            refreshNameTag(targetId, null);
        }
        return true;
    }

    /** C2S 0x08: promote or demote a member by one rank. */
    public static boolean changeRank(ClassicGameSession session, long targetId, int rank) throws Exception {
        long id = session.currentCharacter().id;
        GuildStore.Change change = change(session, REQUEST_RANK, c -> GuildStore.changeRank(c, id, targetId, rank));
        if (change != null) {
            broadcast(GuildStore.load(change.guildId), 0, GuildPackets.rankChanged(targetId, rank), "local_guild_rank");
        }
        return true;
    }

    /** C2S 0x09: the master hands the guild over. */
    public static boolean transferMaster(ClassicGameSession session, long targetId) throws Exception {
        long id = session.currentCharacter().id;
        GuildStore.Change change = change(session, REQUEST_MASTER, c -> GuildStore.transferMaster(c, id, targetId));
        if (change != null) {
            broadcast(GuildStore.load(change.guildId), 0, GuildPackets.masterChanged(id, 2, targetId), "local_guild_master");
        }
        return true;
    }

    /** C2S 0x0A: rank titles and permissions. */
    public static boolean setRanks(ClassicGameSession session, String[] titles, int[] perms) throws Exception {
        long id = session.currentCharacter().id;
        for (String title : titles) {
            if (!title.isEmpty() && !title.matches("[A-Za-z0-9 ]{1,12}")) {
                fail(session, REQUEST_RANKS, GuildStore.TEXT_INVALID);
                return true;
            }
        }
        GuildStore.Change change = change(session, REQUEST_RANKS, c -> GuildStore.setRanks(c, id, titles, perms));
        if (change != null) {
            GuildStore.Guild guild = GuildStore.load(change.guildId);
            broadcast(guild, 0, GuildPackets.ranksChanged(guild), "local_guild_ranks");
        }
        return true;
    }

    /** C2S 0x0B: notices and description. */
    public static boolean setNotices(ClassicGameSession session, String[] notices, String description) throws Exception {
        long id = session.currentCharacter().id;
        for (String text : new String[]{notices[0], notices[1], notices[2], description}) {
            if (text.length() > NOTICE_LIMIT || text.indexOf('\0') >= 0) {
                fail(session, REQUEST_NOTICES, GuildStore.TEXT_INVALID);
                return true;
            }
        }
        GuildStore.Change change = change(session, REQUEST_NOTICES, c -> GuildStore.setNotices(c, id, notices, description));
        if (change != null) {
            GuildStore.Guild guild = GuildStore.load(change.guildId);
            broadcast(guild, 0, GuildPackets.noticesChanged(guild), "local_guild_notices");
        }
        return true;
    }

    /** Guild chat (C2S 0x017B kind 2): every online member, the sender included. */
    public static boolean broadcastChat(ClassicGameSession session, String message) throws Exception {
        CharacterStore.Stored sender = session.currentCharacter();
        GuildStore.Guild guild = GuildStore.load(guildId(sender.id));
        if (guild == null) {
            // /g without a guild: the client sends it anyway; nothing to deliver.
            return true;
        }
        byte[] packet = SocialPackets.groupChat(SocialPackets.GROUP_CHAT_GUILD, sender.accountId, sender.id, sender.name, message);
        session.sendSocial(packet, "local_guild_chat");
        for (GuildStore.Member member : guild.members) {
            ClassicGameSession peer = member.id == sender.id ? null : World.getInstance(0).getGameSession(member.id);
            if (peer != null && !peer.isInCashShop()) {
                sendPeer(peer, packet, "local_guild_chat");
            }
        }
        return true;
    }

    // ---- Presence ------------------------------------------------------------------------------------------

    /** Channel login: dormant check, the guild record, and the other members see the character come online. */
    public static void loggedOn(ClassicGameSession session) throws Exception {
        long id = session.currentCharacter().id;
        int guildId = GuildStore.guildId(id);
        if (guildId == 0) {
            return;
        }
        long now = System.currentTimeMillis();
        DatabaseConnection.inOptionalTransaction(c -> GuildStore.renameIfDormant(c, guildId, now) ? Boolean.TRUE : null);
        GuildStore.touch(id, ACTIVE_MIN_LEVEL);
        GuildStore.Guild guild = GuildStore.load(guildId);
        if (guild == null) {
            return;
        }
        session.sendSocial(GuildPackets.guildInfo(guild, MapleGuild::isOnline, now), "local_guild_info");
        broadcast(guild, id, GuildPackets.memberOnline(id), "local_guild_member_online");
        refreshNameTag(id, guild);
    }

    public static void loggedOff(ClassicGameSession session) {
        long id = session.currentCharacter().id;
        CONTRACTS.remove(id);
        INVITES.remove(id);
        try {
            GuildStore.touch(id, ACTIVE_MIN_LEVEL);
            GuildStore.Guild guild = GuildStore.load(GuildStore.guildId(id));
            if (guild != null) {
                broadcast(guild, id, GuildPackets.memberOffline(id, System.currentTimeMillis()), "local_guild_member_offline");
            }
        } catch (Exception unavailable) {
            /* The presence notice is optional; the closing connection must not fail on it. */
        }
    }

    public static int guildId(long characterId) throws Exception {
        return GuildStore.guildId(characterId);
    }

    public static int guildRank(long characterId) throws Exception {
        return GuildStore.guildRank(characterId);
    }

    /** The character's guild for NPC scripts, or null. */
    public static GuildStore.Guild guild(long characterId) throws Exception {
        return GuildStore.load(GuildStore.guildId(characterId));
    }

    // ---- Helpers -------------------------------------------------------------------------------------------

    /** Runs one change in a transaction; a refusal is sent as the request's failure code and returns null. */
    private static GuildStore.Change change(ClassicGameSession session, int request, Task task) throws Exception {
        GuildStore.Change[] result = new GuildStore.Change[1];
        try {
            synchronized (session) {
                DatabaseConnection.inOptionalTransaction(c -> {
                    result[0] = task.run(c);
                    return result[0].ok() ? result[0] : null;
                });
            }
        } catch (SQLException failure) {
            // The open contract or window waits for an answer; without one the client stays locked.
            fail(session, request, GuildStore.TRY_AGAIN);
            throw failure;
        }
        GuildStore.Change change = result[0];
        if (!change.ok()) {
            fail(session, request, change.failure);
            return null;
        }
        if (change.meso >= 0) {
            session.getSend().packet(StatPackets.meso(change.meso, false), "local_meso");
        }
        session.sendSocial(GuildPackets.requestDone(request), "local_guild_done");
        return change;
    }

    private static void fail(ClassicGameSession session, int request, int code) throws IOException {
        session.sendSocial(GuildPackets.requestFailed(request, code), "local_guild_failed");
    }

    private static void refreshNameTags(GuildStore.Guild guild) {
        for (GuildStore.Member member : guild.members) {
            refreshNameTag(member.id, guild);
        }
    }

    /** Stores what other players see of an online character's guild (null = none) and redraws it on its map. */
    private static void refreshNameTag(long characterId, GuildStore.Guild guild) {
        ClassicGameSession peer = World.getInstance(0).getGameSession(characterId);
        MapleCharacter player = peer == null ? null : peer.getPlayer();
        if (player == null) {
            return;
        }
        GuildStore.NameTag tag = GuildStore.NameTag.of(guild);
        player.setGuildNameTag(tag);
        MapleMap map = player.getMap();
        if (map != null) {
            map.broadcastMessage(player, FieldPackets.guildNameTag(characterId, tag, System.currentTimeMillis()), false);
        }
    }

    private static boolean isOnline(long characterId) {
        return World.getInstance(0).getGameSession(characterId) != null;
    }

    /** Sends to every online member of the guild except one (0 = nobody excluded). */
    private static void broadcast(GuildStore.Guild guild, long except, byte[] packet, String reason) {
        if (guild == null) {
            return;
        }
        for (GuildStore.Member member : guild.members) {
            if (member.id == except) {
                continue;
            }
            ClassicGameSession peer = World.getInstance(0).getGameSession(member.id);
            if (peer != null) {
                sendPeer(peer, packet, reason);
            }
        }
    }

    private static void sendPeer(ClassicGameSession peer, byte[] packet, String reason) {
        try {
            peer.sendSocial(packet, reason);
        } catch (IOException unavailable) {
            /* A closing member cannot interrupt the others. */
        }
    }
}
