// Credits: NagasakiGG
package net.server.guild;

import client.GuildStore;
import client.MapleCharacter;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.server.channel.ClassicGameSession;
import net.server.world.World;
import tools.DatabaseConnection;
import tools.packets.GuildPackets;
import tools.packets.StatPackets;

/**
 * Guild flows (MoopleDEV MapleGuild / GuildOperationHandler): the NPC opens a contract, the client answers with
 * the guild request; members get the guild record on login. Costs are MoopleDEV's, the level is Classic's.
 */
public final class MapleGuild {

    /** MoopleDEV MapleGuild.CREATE_GUILD_COST / CHANGE_EMBLEM_COST. */
    public static final long CREATE_GUILD_COST = 1_500_000L, CHANGE_EMBLEM_COST = 5_000_000L;
    /** MSCW 3.0 preview: Mariel founds guilds from level 25. */
    public static final int CREATE_GUILD_MIN_LEVEL = 25;
    /** C2S 0x0182 subtypes that answer a contract. */
    public static final int REQUEST_CREATE = 0x00, REQUEST_EMBLEM = 0x0C, REQUEST_DECLINE = 0x11;

    private static final String NAME_PATTERN = "[A-Za-z0-9]{3,12}";

    /** The contract each character was offered by an NPC (kind and fee); one at a time. */
    private static final Map<Long, Contract> CONTRACTS = new ConcurrentHashMap<>();

    private static final class Contract {

        final int kind;
        final long fee;

        Contract(int kind, long fee) {
            this.kind = kind;
            this.fee = fee;
        }
    }

    private MapleGuild() {
    }

    /** Mariel: opens the founding contract; the player writes the guild name into it. */
    public static void offerCreation(ClassicGameSession session) throws IOException {
        offer(session, GuildPackets.CONTRACT_CREATE, CREATE_GUILD_COST);
    }

    /** Inky: opens the emblem editor; the change is charged when the player confirms it. */
    public static void offerEmblem(ClassicGameSession session) throws IOException {
        offer(session, GuildPackets.CONTRACT_EMBLEM, CHANGE_EMBLEM_COST);
    }

    private static void offer(ClassicGameSession session, int kind, long fee) throws IOException {
        CONTRACTS.put(session.currentCharacter().id, new Contract(kind, fee));
        session.sendSocial(GuildPackets.contract(kind, "", fee), "local_guild_contract");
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
        GuildStore.Change change;
        synchronized (session) {
            if (!name.matches(NAME_PATTERN)) {
                change = null;
            } else {
                GuildStore.Change[] result = new GuildStore.Change[1];
                DatabaseConnection.inOptionalTransaction(c -> {
                    result[0] = GuildStore.create(c, founder, name, contract.fee, CREATE_GUILD_MIN_LEVEL);
                    return result[0].ok() ? result[0] : null;
                });
                change = result[0];
            }
        }
        if (change == null || !change.ok()) {
            int code = change == null ? GuildStore.NAME_INVALID : change.failure;
            session.sendSocial(GuildPackets.requestFailed(REQUEST_CREATE, code), "local_guild_failed");
            return true;
        }
        session.getSend().packet(StatPackets.meso(change.meso, false), "local_meso");
        GuildStore.Guild guild = GuildStore.load(change.guildId);
        session.sendSocial(GuildPackets.guildInfo(guild, MapleGuild::isOnline), "local_guild_created");
        return true;
    }

    /** C2S 0x0C: the emblem editor was confirmed. */
    public static boolean changeEmblem(ClassicGameSession session, int logoBG, int logoBGColor, int logo, int logoColor)
            throws Exception {
        Contract contract = take(session, GuildPackets.CONTRACT_EMBLEM);
        if (contract == null) {
            return false;
        }
        MapleCharacter player = session.getPlayer();
        GuildStore.Change[] result = new GuildStore.Change[1];
        synchronized (session) {
            DatabaseConnection.inOptionalTransaction(c -> {
                result[0] = GuildStore.changeEmblem(c, player.getId(), logoBG, logoBGColor, logo, logoColor, contract.fee);
                return result[0].ok() ? result[0] : null;
            });
        }
        GuildStore.Change change = result[0];
        if (!change.ok()) {
            session.sendSocial(GuildPackets.requestFailed(REQUEST_EMBLEM, change.failure), "local_guild_failed");
            return true;
        }
        session.getSend().packet(StatPackets.meso(change.meso, false), "local_meso");
        GuildStore.Guild guild = GuildStore.load(change.guildId);
        session.sendSocial(GuildPackets.emblemChanged(guild, ""), "local_guild_emblem");
        broadcast(guild, player.getId(), GuildPackets.emblemChanged(guild, player.getName()), "local_guild_emblem");
        return true;
    }

    /** Channel login: the guild record, and the other members see the character come online. */
    public static void loggedOn(ClassicGameSession session) throws Exception {
        long id = session.currentCharacter().id;
        GuildStore.Guild guild = GuildStore.load(GuildStore.guildId(id));
        if (guild == null) {
            return;
        }
        session.sendSocial(GuildPackets.guildInfo(guild, MapleGuild::isOnline), "local_guild_info");
        broadcast(guild, id, GuildPackets.memberOnline(id), "local_guild_member_online");
    }

    public static void loggedOff(ClassicGameSession session) {
        long id = session.currentCharacter().id;
        CONTRACTS.remove(id);
        try {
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

    private static boolean isOnline(long characterId) {
        return World.getInstance(0).getGameSession(characterId) != null;
    }

    private static void broadcast(GuildStore.Guild guild, long except, byte[] packet, String reason) {
        for (GuildStore.Member member : guild.members) {
            if (member.id == except) {
                continue;
            }
            ClassicGameSession peer = World.getInstance(0).getGameSession(member.id);
            if (peer == null) {
                continue;
            }
            try {
                peer.sendSocial(packet, reason);
            } catch (IOException unavailable) {
                /* A closing member cannot interrupt the others. */
            }
        }
    }
}
