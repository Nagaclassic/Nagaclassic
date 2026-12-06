// Credits: NagasakiGG
package server;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Classic World Mystery Hair and Mystery Face Coupons: one of six styles per gender, each 1/6, used at the town hair
 * salon or plastic surgery NPC. IDs are the colour-0 variants from String.wz/Eqp.img; the character keeps its current
 * hair colour (last digit) or eye colour (hundreds digit), as MoopleDEV's salon coupons do.
 */
public final class BeautyCouponFactory {

    public static final int MYSTERY_HAIR_COUPON = 5150000;
    public static final int MYSTERY_FACE_COUPON = 5152000;
    public static final int MALE = 0, FEMALE = 1;

    /** One style a coupon can give; {@code baseId} is its colour-0 hair or face ID. */
    public static final class Style {

        public final int baseId;
        public final String name;

        private Style(int baseId, String name) {
            this.baseId = baseId;
            this.name = name;
        }
    }

    private static final List<Style> MALE_HAIR = styles(
            new Style(30390, "Sweet Flip Hair"),
            new Style(30500, "Cute Boy Hair"),
            new Style(30460, "Tornade Hair"),
            new Style(30490, "Messy Spikes"),
            new Style(30050, "Metro"),
            new Style(30440, "Fury"));

    private static final List<Style> FEMALE_HAIR = styles(
            new Style(31390, "Wavy Pigtails Hair"),
            new Style(31370, "Aria Hair"),
            new Style(31610, "Darling Diva"),
            new Style(31360, "Swooshy Ponytail Hair"),
            new Style(31110, "Monica Hair"),
            new Style(31450, "Fluffy Dolly Hair"));

    private static final List<Style> MALE_FACE = styles(
            new Style(20040, "Noblesse Face"),
            new Style(20039, "Sulky Look"),
            new Style(20036, "Piercing Gaze"),
            new Style(20037, "Glamor Look"),
            new Style(20038, "Intelligent Eyes"),
            new Style(20025, "Edge of Emotion"));

    private static final List<Style> FEMALE_FACE = styles(
            new Style(21040, "Noblesse Face"),
            new Style(21038, "Timid Face"),
            new Style(21006, "Pucker Up Face"),
            new Style(21039, "Arrogant Face"),
            new Style(21010, "Wisdom Glance"),
            new Style(21011, "Hypnotized Look"));

    private BeautyCouponFactory() {
    }

    private static List<Style> styles(Style... styles) {
        return Collections.unmodifiableList(Arrays.asList(styles));
    }

    public static boolean isCoupon(int itemId) {
        return itemId == MYSTERY_HAIR_COUPON || itemId == MYSTERY_FACE_COUPON;
    }

    public static boolean isHairCoupon(int itemId) {
        return itemId == MYSTERY_HAIR_COUPON;
    }

    /** The styles {@code couponId} can give a character of {@code gender}; empty for anything else. */
    public static List<Style> styles(int couponId, int gender) {
        if (gender != MALE && gender != FEMALE) {
            return Collections.emptyList();
        }
        switch (couponId) {
            case MYSTERY_HAIR_COUPON:
                return gender == MALE ? MALE_HAIR : FEMALE_HAIR;
            case MYSTERY_FACE_COUPON:
                return gender == MALE ? MALE_FACE : FEMALE_FACE;
            default:
                return Collections.emptyList();
        }
    }

    public static Style roll(int couponId, int gender) {
        return roll(couponId, gender, ThreadLocalRandom.current().nextDouble());
    }

    /** Deterministic equal-chance roll for {@code random01} in {@code [0.0, 1.0)}. */
    public static Style roll(int couponId, int gender, double random01) {
        List<Style> pool = styles(couponId, gender);
        if (pool.isEmpty()) {
            throw new IllegalArgumentException("Unsupported beauty coupon: " + couponId + " gender " + gender);
        }
        double clamped = Math.max(0.0, Math.min(0.999999999999, random01));
        return pool.get((int) (clamped * pool.size()));
    }

    /** {@code style} in the colour of {@code current}: hair colour is the last digit, eye colour the hundreds digit. */
    public static int colored(int couponId, Style style, int current) {
        if (isHairCoupon(couponId)) {
            return style.baseId / 10 * 10 + Math.floorMod(current, 10);
        }
        int color = Math.floorMod(current / 100, 10);
        return style.baseId - style.baseId / 100 % 10 * 100 + color * 100;
    }
}
