// Credits: NagasakiGG
package scripting;

import constants.ItemConstants;
import client.CashShopStore;
import client.CharacterStore;
import client.MesoStore;
import client.ProgressionStore;
import client.StatStore;
import client.MapleCharacter;
import client.MapleClient;
import client.inventory.MapleInventoryType;
import java.util.ArrayList;
import java.util.List;
import jdk.nashorn.api.scripting.JSObject;
import net.server.channel.ClassicGameSession;
import scripting.event.EventScriptManager;
import server.BeautyCouponFactory;
import server.MapleInventoryManipulator;
import server.MapleItemInformationProvider;
import server.MapleStorage;
import server.quest.ClassicQuests;
import tools.packets.InventoryPackets;
import tools.packets.StatPackets;

/**
 * Player operations shared by NPC, quest and portal interactions.
 */
public final class PlayerScriptApi {

    private final ClassicGameSession session;
    private final Runnable afterWarp;

    private PlayerScriptApi(ClassicGameSession session, Runnable afterWarp) {
        this.session = session;
        this.afterWarp = afterWarp;
    }

    public static AbstractScriptManager.Api create(ClassicGameSession session, Runnable afterWarp) {
        return new PlayerScriptApi(session, afterWarp).createApi();
    }

    public static AbstractScriptManager.Api create(MapleClient client, Runnable afterWarp) {
        return new PlayerScriptApi(client.getGameSession(), afterWarp).createApi();
    }

    private AbstractScriptManager.Api createApi() {
        AbstractScriptManager.Api api = new AbstractScriptManager.Api();
        api.method("getPlayerId", args -> session.getPlayer().getId());
        api.method("getPlayerName", args -> session.getPlayer().getName());
        api.method("getLevel", args -> session.getPlayer().getLevel());
        api.method("getMaxLevel", args -> constants.ExpTable.MAX_LEVEL);
        api.method("getJob", args -> session.getPlayer().getJob());
        api.method("getJobId", args -> session.getPlayer().getJob());
        api.method("changeJobById", this::changeJobById);
        api.method("isQuestStarted", args -> questStatus(args) == 1);
        api.method("isQuestCompleted", args -> questStatus(args) == 2);
        api.method("getMapId", args -> session.getPlayer().getMapId());
        api.method("getChannel", args -> session.currentChannel() + 1);
        api.method("getMeso", args -> MesoStore.meso(session.getPlayer().getId()));
        api.method("gainMeso", this::gainMeso);
        api.method("getAbilityPoints", args -> session.getPlayer().getRemainingAp());
        api.method("getSkillPoints", this::getSkillPoints);
        api.method("warp", this::warp);
        api.method("getPlayer", args -> player());
        api.method("haveItem", this::haveItem);
        api.method("gainItem", this::gainItem);
        api.method("canHold", this::canHold);
        api.method("canExchange", args -> exchange(args, false));
        api.method("exchange", args -> exchange(args, true));
        api.method("startEvent", this::startEvent);
        api.method("startPartyQuest", this::startEvent);
        api.method("eventAction", this::eventAction);
        api.method("isEventActive", args -> EventScriptManager.isEventActive(session.currentChannel(), AbstractScriptManager.text(args, 0)));
        api.method("getEventInstance", args -> {
            scripting.event.EventInstanceManager inst = EventScriptManager.getActiveInstance(session);
            return inst == null ? null : inst.getEventApi();
        });
        api.method("isLeader", args -> net.server.world.MapleParty.isLeader(session.getPlayer().getId()));
        api.method("getPartySize", args -> net.server.world.MapleParty.sizeOf(session.getPlayer().getId()));
        api.method("checkParty", args -> net.server.world.MapleParty.checkParty(
                session,
                (int) AbstractScriptManager.number(args, 0, 1, 6),
                (int) AbstractScriptManager.number(args, 1, 1, 6),
                (int) AbstractScriptManager.number(args, 2, 1, 200),
                (int) AbstractScriptManager.number(args, 3, 1, 200)));
        api.method("isPartyDailyLimitReached", this::isPartyDailyLimitReached);
        api.method("removeAll", args -> MapleInventoryManipulator.removeAll(session.getPlayer().getClient(), itemId(args)));
        api.method("sendNotice", args -> {
            int type = args.length > 1 ? (int) AbstractScriptManager.number(args, 0, 1, 40) : StatPackets.CHAT_SYSTEM;
            String text = AbstractScriptManager.text(args, args.length > 1 ? 1 : 0);
            session.sendSocial(StatPackets.chatMessage(type, text), "script_notice");
            return null;
        });
        api.method("useBeautyCoupon", this::useBeautyCoupon);
        return api;
    }

    /**
     * MoopleDEV getPlayer(): the MapleCharacter methods a script may use. Scripts run without Java access, so this
     * is an object with those methods, not the MapleCharacter; getJob is the job ID.
     */
    private AbstractScriptManager.Api player() {
        MapleCharacter chr = session.getPlayer();
        AbstractScriptManager.Api api = new AbstractScriptManager.Api();
        api.method("getId", args -> chr.getId());
        api.method("getName", args -> chr.getName());
        api.method("getLevel", args -> chr.getLevel());
        api.method("getJob", args -> chr.getJob());
        api.method("getExp", args -> chr.getExp());
        api.method("getStr", args -> chr.getStr());
        api.method("getDex", args -> chr.getDex());
        api.method("getInt", args -> chr.getInt());
        api.method("getLuk", args -> chr.getLuk());
        api.method("getHp", args -> chr.getHp());
        api.method("getMaxHp", args -> chr.getMaxHp());
        api.method("getMp", args -> chr.getMp());
        api.method("getMaxMp", args -> chr.getMaxMp());
        api.method("getRemainingAp", args -> chr.getRemainingAp());
        api.method("getRemainingSp", this::getSkillPoints);
        api.method("getMapId", args -> chr.getMapId());
        api.method("getGender", args -> chr.getGender());
        api.method("getSkinColor", args -> chr.getSkinColor());
        api.method("getFace", args -> chr.getFace());
        api.method("getHair", args -> chr.getHair());
        api.method("isGM", args -> chr.isGM());
        api.method("getItemQuantity", args -> chr.getItemQuantity(itemId(args), args.length > 1 && Boolean.TRUE.equals(args[1])));
        api.method("getMeso", args -> MesoStore.meso(chr.getId()));
        api.method("getGuildId", args -> net.server.guild.MapleGuild.guildId(chr.getId()));
        api.method("getGuildRank", args -> net.server.guild.MapleGuild.guildRank(chr.getId()));
        api.method("getStorage", args -> storage());
        api.method("changeMap", this::warp);
        api.method("message", args -> {
            chr.dropMessage(StatPackets.CHAT_SYSTEM, AbstractScriptManager.text(args, 0));
            return null;
        });
        return api;
    }

    /** MoopleDEV getPlayer().getStorage(): sendStorage(npcId) opens the account's storage at an NPC on this map. */
    private AbstractScriptManager.Api storage() {
        return new AbstractScriptManager.Api().method("sendStorage", args -> {
            MapleStorage.sendStorage(session.getPlayer().getClient(), (int) AbstractScriptManager.number(args, 0, 1, 9999999));
            return null;
        });
    }

    /**
     * MoopleDEV gainMeso(gain): gives mesos, or takes them when negative; each call is committed at once.
     *
     * @return whether the mesos were given or taken (MoopleDEV returns nothing); false changes nothing
     */
    private Object gainMeso(Object[] args) throws Exception {
        return session.getPlayer().gainMeso(AbstractScriptManager.number(args, 0, -Integer.MAX_VALUE, Integer.MAX_VALUE), false);
    }

    private static int itemId(Object[] args) {
        return (int) AbstractScriptManager.number(args, 0, 1000000, 5999999);
    }

    /** MoopleDEV haveItem(itemid[, quantity]): in the bags; worn equipment does not count. */
    private boolean haveItem(Object[] args) throws Exception {
        long quantity = args.length > 1 ? AbstractScriptManager.number(args, 1, 0, Integer.MAX_VALUE) : 1;
        return session.getPlayer().getItemQuantity(itemId(args), false) >= quantity;
    }

    /**
     * MoopleDEV gainItem(id[, quantity][, show]) and gainItem(id, quantity, randomStats, show): gives the items, or
     * takes them when the quantity is negative; each call is committed at once. Equipment comes one piece per call with its
     * WZ base stats: Classic equipment has no rolled stats yet, so randomStats has no effect.
     *
     * @return whether the items were given or taken (MoopleDEV returns nothing); false changes nothing
     */
    private Object gainItem(Object[] args) throws Exception {
        int id = itemId(args);
        boolean counted = args.length > 1 && !(args[1] instanceof Boolean);
        int quantity = counted ? (int) AbstractScriptManager.number(args, 1, Short.MIN_VALUE, Short.MAX_VALUE) : 1;
        // show is the last argument of every form that has it.
        boolean show = Boolean.TRUE.equals(args[args.length - 1]);
        if (ItemConstants.isCash(id)) {
            throw new IllegalArgumentException("Scripts cannot give or take cash items: " + id);
        }
        if (quantity == 0) {
            return true;
        }
        MapleClient c = session.getPlayer().getClient();
        if (quantity < 0) {
            if (!MapleInventoryManipulator.removeById(c, id, -quantity)) {
                return false;
            }
        } else {
            if (ItemConstants.isEquip(id)) {
                quantity = 1;
            }
            if (!MapleInventoryManipulator.addById(c, id, (short) quantity)) {
                c.getPlayer().dropMessage(StatPackets.CHAT_SYSTEM, "Your inventory is full. Please remove an item from your "
                        + MapleInventoryType.getByType((byte) ItemConstants.inventoryTypeId(id)).name() + " inventory.");
                return false;
            }
        }
        if (show) {
            c.announce(StatPackets.itemGained(id, quantity), "local_script_item_notice");
        }
        return true;
    }

    /**
     * exchange([[id, count], [id, count, days], ...]): takes (negative count) and gives several items at once, all or none,
     * unlike one gainItem after the other. Also gives cash items and pets; days limits a cash item. canExchange only
     * tells whether it is possible now (materials and free slots).
     */
    private Object exchange(Object[] args, boolean commit) throws Exception {
        if (args.length != 1 || !(args[0] instanceof JSObject) || !((JSObject) args[0]).isArray()) {
            throw new IllegalArgumentException("Expected a list of items");
        }
        List<MapleInventoryManipulator.Exchange> entries = new ArrayList<>();
        for (Object line : ((JSObject) args[0]).values()) {
            if (!(line instanceof JSObject) || !((JSObject) line).isArray()) {
                throw new IllegalArgumentException("Expected [id, count]");
            }
            Object[] entry = ((JSObject) line).values().toArray();
            entries.add(new MapleInventoryManipulator.Exchange(itemId(entry), (int) AbstractScriptManager.number(entry, 1, Short.MIN_VALUE, Short.MAX_VALUE),
                    entry.length > 2 ? (int) AbstractScriptManager.number(entry, 2, 0, 3650) : 0));
        }
        return MapleInventoryManipulator.exchange(session.getPlayer().getClient(), entries, commit);
    }

    /** MoopleDEV canHold(itemid[, quantity]): whether the bag has room. */
    private Object canHold(Object[] args) throws Exception {
        int quantity = args.length > 1 ? (int) AbstractScriptManager.number(args, 1, 1, Short.MAX_VALUE) : 1;
        return MapleInventoryManipulator.checkSpace(session.getPlayer().getClient(), itemId(args), quantity);
    }

    private int questStatus(Object[] args) throws Exception {
        return ClassicQuests.status(session.getPlayer().getId(), AbstractScriptManager.number(args, 0, 1, 0xffffffffL));
    }

    private boolean isPartyDailyLimitReached(Object[] args) throws Exception {
        long recordId = AbstractScriptManager.number(args, 0, 1, 0xffffffffL);
        int maxPerDay = (int) AbstractScriptManager.number(args, 1, 1, 100);
        long nowMs = System.currentTimeMillis();
        for (long memberId : net.server.world.MapleParty.memberIds(session.getPlayer().getId())) {
            if (ClassicQuests.dailyCount(memberId, recordId, nowMs) >= maxPerDay) {
                return true;
            }
        }
        return false;
    }

    /**
     * MoopleDEV changeJobById(job), limited to the character's next job advancement (ProgressionStore.advanceJob).
     *
     * @return whether the job changed (MoopleDEV returns nothing)
     */
    private Object changeJobById(Object[] args) throws Exception {
        MapleCharacter chr = session.getPlayer();
        int job = (int) AbstractScriptManager.number(args, 0, 1, 65535);
        synchronized (session) {
            StatStore.Snapshot state = ProgressionStore.advanceJob(chr.getAccountID(), chr.getId(), job);
            if (state == null) {
                return false;
            }
            chr.reloadRecord();
            chr.announce(StatPackets.runtimeStats(state, StatStore.Column.JOB), "local_runtime_stats");
            chr.announce(StatPackets.runtimeStats(state, StatStore.Column.HP), "local_runtime_vitals");
            chr.announce(StatPackets.runtimeStats(state, StatStore.Column.MP), "local_runtime_vitals");
            return true;
        }
    }

    private Object getSkillPoints(Object[] args) {
        int book = (int) AbstractScriptManager.number(args, 0, 0, 3);
        return session.getPlayer().getRemainingSp(book);
    }

    private Object warp(Object[] args) throws Exception {
        long map = AbstractScriptManager.mapId(args, 0);
        int portal = 0;
        if (args.length > 1) {
            portal = (int) AbstractScriptManager.number(args, 1, 0, 255);
        }
        session.getPlayer().changeMap(map, portal);
        afterWarp.run();
        return null;
    }

    /**
     * Mystery Hair or Face Coupon at a salon NPC: spends one coupon from the Cash tab and gives a random style of the
     * character's gender in its current colour. Ends the conversation and reloads the field on success.
     *
     * @return whether a coupon was used; false changes nothing (no coupon, unknown coupon or missing style asset)
     */
    private Object useBeautyCoupon(Object[] args) throws Exception {
        int couponId = itemId(args);
        MapleCharacter chr = session.getPlayer();
        if (!BeautyCouponFactory.isCoupon(couponId) || BeautyCouponFactory.styles(couponId, chr.getGender()).isEmpty()) {
            return false;
        }
        boolean hair = BeautyCouponFactory.isHairCoupon(couponId);
        String group = hair ? "Hair" : "Face";
        BeautyCouponFactory.Style style = BeautyCouponFactory.roll(couponId, chr.getGender());
        int look = BeautyCouponFactory.colored(couponId, style, hair ? chr.getHair() : chr.getFace());
        MapleItemInformationProvider assets = MapleItemInformationProvider.getInstance();
        if (!assets.hasCharacterAsset(group, look)) {
            look = style.baseId;
            if (!assets.hasCharacterAsset(group, look)) {
                return false;
            }
        }
        CharacterStore.Stored record = chr.getRecord();
        CashShopStore.BagItem coupon = CharacterStore.useBeautyCoupon(record.accountId, record.id, couponId,
                hair ? CharacterStore.Appearance.HAIR : CharacterStore.Appearance.FACE, look);
        if (coupon == null) {
            return false;
        }
        session.getSend().packet(InventoryPackets.quantityChanged(coupon), "local_beauty_coupon_consumed");
        session.refreshField();
        afterWarp.run();
        return true;
    }

    private Object startEvent(Object[] args) {
        String name = AbstractScriptManager.text(args, 0);
        return EventScriptManager.start(session, name);
    }

    private Object eventAction(Object[] args) {
        String action = AbstractScriptManager.text(args, 0);
        return EventScriptManager.action(session, action);
    }
}
