// Credits: NagasakiGG
package server;

import constants.ItemConstants;
import client.CashBalanceStore;
import client.CashShopStore;
import client.CharacterStore;
import client.MapleClient;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import provider.MapleData;
import provider.MapleDataTool;
import net.PacketSender;
import net.SendOpcode;
import tools.data.input.SeekableLittleEndianAccessor;
import tools.data.output.PacketWriter;
import tools.packets.CashShopPackets;

/**
 * The Cash Shop, as MoopleDEV's CashShop: purchases, gifts and packages against the Commodity.img offers
 * of CashItemFactory, locker moves, and the WZ rules of cash pet items (life, locker, name). Every change is
 * one CashShopStore transaction.
 */
public final class CashShop {

    private static final int BUY = 2, GIFT = 3, WITHDRAW = 10, DEPOSIT = 11, BUY_PACKAGE = 31, QUERY_LIMIT = 43;
    private static final int BOUGHT = 0x0c, BUY_FAILED = 0x0d, SENT_GIFT = 0x13, GIFT_FAILED = 0x14, WITHDRAW_FAILED = 0x1a, DEPOSIT_FAILED = 0x1c, PACKAGE_BOUGHT = 0x3e, PACKAGE_FAILED = 0x3f, PURCHASE_COUNT = 0x57;
    private static final int CHECKOUT_REJECTED = 0x3f;
    private static final DateTimeFormatter TERM = DateTimeFormatter.ofPattern("uuuuMMddHH").withZone(ZoneOffset.UTC);
    private static final Logger LOG = Logger.getLogger(CashShop.class.getName());
    private static Catalog catalog;
    private static final long FILETIME_EPOCH = constants.ClassicFormulas.FILETIME_EPOCH_OFFSET;
    private static final long UNLIMITED = constants.ClassicFormulas.PERMANENT_FILETIME;
    private static final DateTimeFormatter PET_EXPIRATION = DateTimeFormatter.ofPattern("uuuuMMddHHmm").withResolverStyle(ResolverStyle.STRICT);

    private CashShop() {
    }

    /** MoopleDEV showCash: the account's NX balance. */
    public static void showCash(MapleClient c) throws Exception {
        c.announce(CashShopPackets.cashBalances(CashBalanceStore.nx(c.getPlayer().getRecord().accountId)), "local_cash_shop_balance");
    }

    public static void action(CharacterStore.Stored buyer, SeekableLittleEndianAccessor slea, PacketSender send) throws Exception {
        if (slea.available() == 0) {
            return;
        }
        int type = slea.readByte() & 255;
        if (type == CashCrates.SHOP_OPEN) {
            CashCrates.openFromShop(buyer, slea, send);
            return;
        }
        if (type == WITHDRAW || type == DEPOSIT) {
            transfer(buyer, slea, send, type == DEPOSIT);
            return;
        }
        if (type == QUERY_LIMIT) {
            if (slea.available() == 4) {
                int serial = slea.readInt();
                int purchased = CashShopStore.purchasedCount(buyer.accountId, serial);
                send.packet(result(PURCHASE_COUNT).u32(serial).u32(purchased).bytes(), "local_cash_shop_purchase_count");
            }
            return;
        }
        if (type != BUY && type != GIFT && type != BUY_PACKAGE) {
            LOG.log(Level.WARNING, "Unhandled CASHSHOP_OPERATION type={0} remaining={1}", new Object[] { type, slea.available() });
            return;
        }
        boolean gift = type == GIFT;
        boolean bundle = type == BUY_PACKAGE;
        Commodity offer;
        CashShopStore.Receipt receipt;
        try {
            int serial;
            String recipient = null, message = "";
            if (gift) {
                if (slea.available() < 8) {
                    throw new InvalidOffer("gift payload too short (" + slea.available() + ")");
                }
                serial = slea.readInt();
                recipient = text(slea, 12);
                message = text(slea, 73);
                if (slea.available() > 0 || !recipient.matches("[A-Za-z0-9]{3,12}")) {
                    throw new InvalidOffer("invalid gift fields");
                }
            } else {
                int expected = bundle ? 13 : 15;
                if (slea.available() != expected) {
                    throw new InvalidOffer("unexpected BUY length " + slea.available() + " (expected " + expected + ")");
                }
                int payType = slea.readByte() & 255;
                int marker = slea.readInt();
                if (payType != 0 || marker != 1) {
                    throw new InvalidOffer("unexpected BUY header payType=" + payType + " marker=" + marker);
                }
                if (!bundle) {
                    int f1 = slea.readByte() & 255;
                    int f2 = slea.readByte() & 255;
                    if (f1 != 0 || f2 != 0) {
                        throw new InvalidOffer("unexpected BUY flags " + f1 + "," + f2);
                    }
                }
                serial = slea.readInt();
                int tail = slea.readInt();
                if (tail != 0) {
                    throw new InvalidOffer("unexpected BUY tail=" + tail + " for serial=" + serial);
                }
            }
            long now = System.currentTimeMillis();
            Catalog assets = catalog();
            offer = assets.offers.get(serial);
            if (offer == null || !offer.available(buyer, now) || gift && !offer.giftable || offer.bundle() != bundle) {
                String termInfo = offer == null ? "missing" : ("onSale=" + offer.onSale + ",termStart=" + offer.start + ",termEnd=" + offer.end);
                throw new InvalidOffer("offer unavailable serial=" + serial + " (" + termInfo + ")");
            }
            List<CashShopStore.Product> products = new ArrayList<>();
            if (bundle) {
                List<Integer> components = assets.bundles.get(offer.itemId);
                if (components == null || components.isEmpty()) {
                    throw new InvalidOffer("empty bundle serial=" + serial);
                }
                for (int component : components) {
                    Commodity part = assets.offers.get(component);
                    if (part == null || part.bundle()) {
                        throw new InvalidOffer("invalid bundle component=" + component);
                    }
                    products.add(part.product(now));
                }
            } else {
                products.add(offer.product(now));
            }
            receipt = CashShopStore.purchase(buyer, recipient, message, serial, offer.price, offer.limit, products);
        } catch (InvalidOffer | CashShopStore.Rejected rejected) {
            LOG.log(Level.WARNING, "Cash Shop operation type={0} rejected: {1}", new Object[] { type, rejected.getMessage() });
            reject(send, buyer.accountId, gift, bundle);
            return;
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Cash Shop transaction could not be completed", failure);
            reject(send, buyer.accountId, gift, bundle);
            return;
        }
        if (gift) {
            send.packet(result(SENT_GIFT).text(receipt.recipient).u32(offer.itemId).u16(offer.quantity).bytes(), "local_cash_shop_gift_success");
        } else if (bundle) {
            PacketWriter packet = result(PACKAGE_BOUGHT).u8(receipt.items.size());
            for (CashShopStore.Item item : receipt.items) {
                CashShopPackets.addCashItemInfo(packet, item);
            }
            send.packet(packet.u16(0).u32(0).u8(0).bytes(), "local_cash_shop_package_success");
        } else {
            PacketWriter packet = result(BOUGHT);
            CashShopPackets.addCashItemInfo(packet, receipt.items.get(0));
            send.packet(packet.u32(0).u8(0).bytes(), "local_cash_shop_purchase_success");
        }
        send.packet(CashShopPackets.cashBalances(receipt.remainingNx), "local_cash_shop_balance");
    }

    private static void transfer(CharacterStore.Stored buyer, SeekableLittleEndianAccessor slea, PacketSender send, boolean deposit) throws IOException {
        int failureReply = deposit ? DEPOSIT_FAILED : WITHDRAW_FAILED;
        byte[] reply;
        try {
            boolean wideSlot = deposit && slea.available() == 17;
            if (!wideSlot && slea.available() != 15) {
                throw new InvalidOffer();
            }
            long serial = slea.readLong();
            int templateId = slea.readInt();
            int type = slea.readByte() & 255;
            int slot = wideSlot ? slea.readInt() : Short.toUnsignedInt(slea.readShort());
            if (serial <= 0) {
                throw new InvalidOffer();
            }
            if (deposit) {
                if (!canMoveToLocker(templateId)) {
                    throw new InvalidOffer();
                }
                reply = CashShopPackets.depositResult(CashShopStore.deposit(buyer, serial, templateId, type, slot));
            } else {
                reply = CashShopPackets.withdrawalResult(CashShopStore.withdraw(buyer, serial, templateId, type, slot));
            }
        } catch (InvalidOffer | CashShopStore.Rejected rejection) {
            send.packet(result(failureReply).u8(CHECKOUT_REJECTED).bytes(), "local_cash_shop_transfer_rejected");
            return;
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Cash Shop transfer could not be completed", failure);
            send.packet(result(failureReply).u8(CHECKOUT_REJECTED).bytes(), "local_cash_shop_transfer_rejected");
            return;
        }
        send.packet(reply, deposit ? "local_cash_shop_deposited" : "local_cash_shop_withdrawn");
    }

    private static void reject(PacketSender send, long accountId, boolean gift, boolean bundle) throws IOException {
        int reply = gift ? GIFT_FAILED : bundle ? PACKAGE_FAILED : BUY_FAILED;
        send.packet(result(reply).u8(CHECKOUT_REJECTED).bytes(), "local_cash_shop_transaction_rejected");
        int nx;
        try {
            nx = CashBalanceStore.nx(accountId);
        } catch (Exception failure) {
            LOG.log(Level.WARNING, "Cash Shop balance could not be refreshed", failure);
            return;
        }
        send.packet(CashShopPackets.cashBalances(nx), "local_cash_shop_balance");
    }

    private static PacketWriter result(int type) {
        return new PacketWriter().opcode(SendOpcode.CASH_SHOP_RESULT).u8(type);
    }

    private static String text(SeekableLittleEndianAccessor slea, int maxLength) throws InvalidOffer {
        if (slea.available() < 2) {
            throw new InvalidOffer();
        }
        int length = slea.readShort() & 65535;
        if (length > maxLength || length > slea.available()) {
            throw new InvalidOffer();
        }
        return new String(slea.read(length), StandardCharsets.UTF_8);
    }

    private static synchronized Catalog catalog() throws IOException {
        if (catalog == null) {
            catalog = new Catalog();
        }
        return catalog;
    }

    private static final class InvalidOffer extends Exception {

        InvalidOffer() {
        }

        InvalidOffer(String reason) {
            super(reason);
        }
    }

    private static final class Catalog {

        final Map<Integer, Commodity> offers = new HashMap<>();
        final Map<Integer, List<Integer>> bundles = new HashMap<>();

        Catalog() throws IOException {
            for (CashItemFactory.CashItem item : CashItemFactory.getItems().values()) {
                offers.put(item.serial, new Commodity(item));
            }
            for (Map.Entry<Integer, List<Integer>> bundle : CashItemFactory.getPackages().entrySet()) {
                bundles.put(bundle.getKey(), new ArrayList<>(bundle.getValue()));
            }
        }
    }

    private static final class Commodity {

        final int serial, itemId, quantity, price, days, limit, gender, minLevel;
        final String start, end;
        final boolean onSale, giftable;

        Commodity(CashItemFactory.CashItem item) {
            serial = item.serial;
            itemId = item.itemId;
            quantity = item.quantity;
            price = item.price;
            days = item.days;
            limit = item.limit;
            gender = item.gender;
            minLevel = item.minLevel;
            start = item.start;
            end = item.end;
            onSale = item.onSale;
            giftable = item.giftable;
        }

        boolean available(CharacterStore.Stored buyer, long now) {
            String term = TERM.format(Instant.ofEpochMilli(now));
            return onSale && price >= 0 && buyer.level >= minLevel && (gender == 2 || gender == buyer.gender) && (start.isEmpty() || term.compareTo(start) >= 0) && (end.isEmpty() || term.compareTo(end) < 0);
        }

        boolean bundle() {
            return itemId >= 9100000 && itemId < 9110000;
        }

        CashShopStore.Product product(long now) throws IOException {
            long expiration = days > 0 ? now + days * constants.ClassicFormulas.MILLIS_PER_DAY : 0;
            return new CashShopStore.Product(serial, itemId, quantity, expiration, petLifetime(itemId, now));
        }
    }

    /** FILETIME of a cash item expiry; 0 (no expiry) is the client's permanent sentinel. */
    public static long expiry(long expiresMs) {
        return expiresMs == 0 ? UNLIMITED : constants.ClassicFormulas.toFileTime(expiresMs);
    }

    public static long petLifetime(int itemId, long acquiredMs) throws IOException {
        if (!ItemConstants.isPet(itemId)) {
            return 0;
        }
        MapleData info = MapleItemInformationProvider.getInstance().getPetInfo(itemId);
        MapleData life = MapleDataTool.child(info, "life");
        MapleData fixedDate = MapleDataTool.child(info, "dateExpire");
        if (life == null && fixedDate == null) {
            throw new IOException("Pet WZ data has neither life nor dateExpire: " + itemId);
        }
        long expiration = Long.MAX_VALUE;
        try {
            if (acquiredMs < 0) throw new IllegalArgumentException("Negative acquisition time");
            if (life != null) {
                int days = Integer.parseInt(MapleDataTool.valueText(life));
                if (days <= 0) throw new IllegalArgumentException("Pet life must be positive");
                expiration = Math.addExact(acquiredMs, Math.multiplyExact((long) days, constants.ClassicFormulas.MILLIS_PER_DAY));
            }
            if (fixedDate != null) {
                long date = LocalDateTime.parse(MapleDataTool.valueText(fixedDate), PET_EXPIRATION)
                        .toInstant(ZoneOffset.UTC).toEpochMilli();
                expiration = Math.min(expiration, date);
            }
        } catch (IllegalArgumentException | ArithmeticException | DateTimeParseException malformed) {
            throw new IOException("Invalid pet lifetime in WZ data: " + itemId, malformed);
        }
        long maximum = (UNLIMITED - FILETIME_EPOCH) / 10000L;
        if (expiration <= acquiredMs || expiration >= maximum) {
            throw new IOException("Pet expiry is past or outside the supported client time range: " + itemId);
        }
        // Reviving is not an implemented Cash Shop action. Validate its WZ flag rather than
        // accepting malformed metadata; no revival operation is confirmed for any pet.
        petFlag(info, "noRevive", itemId);
        petFlag(info, "noMoveToLocker", itemId);
        petName(itemId); // Validate the client label before the purchase can commit.
        return expiration;
    }

    public static boolean canMoveToLocker(int itemId) throws IOException {
        return !ItemConstants.isPet(itemId) || !petFlag(MapleItemInformationProvider.getInstance().getPetInfo(itemId), "noMoveToLocker", itemId);
    }

    private static boolean petFlag(MapleData info, String name, int itemId) throws IOException {
        MapleData property = MapleDataTool.child(info, name);
        if (property == null || MapleDataTool.valueText(property).equals("0")) return false;
        if (MapleDataTool.valueText(property).equals("1")) return true;
        throw new IOException("Invalid pet WZ flag " + name + ": " + itemId);
    }

    public static String petName(int itemId) throws IOException {
        return MapleItemInformationProvider.getInstance().getPetName(itemId);
    }
}
