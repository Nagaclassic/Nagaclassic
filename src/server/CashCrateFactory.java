// Credits: NagasakiGG
package server;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Official MapleStory Classic World surprise crate reward tables and probabilities
 * from Nexon Random Box Rates (https://www.nexon.com/maplestory/game/random-box-rates#classicWorld).
 * Probabilities are stored in basis points (100 = 1.00%, 10,000 = 100.00%).
 */
public final class CashCrateFactory {

    public static final int BASIS_TOTAL = 10_000;

    public static final int MYSTERY_FASHION_CRATE = 5222000;
    public static final int FOUNDERS_MYSTERY_FASHION_CRATE = 5222001;
    public static final int HALLOWEEN_MYSTERY_FASHION_CRATE = 5222002;
    public static final int BLACK_FRIDAY_MYSTERY_FASHION_CRATE = 5222003;
    public static final int AURORA_MYSTERY_FASHION_CRATE = 5222100;
    public static final int SIGNATURE_STYLE_COLLECTION = 5222200;

    /** One possible reward inside a surprise crate (a cash equip, or a cash item for 5222200). */
    public static final class Entry {

        public final int itemId;
        public final int basisPoints;
        public final String name;

        private Entry(int itemId, int basisPoints, String name) {
            this.itemId = itemId;
            this.basisPoints = basisPoints;
            this.name = name;
        }
    }

    private static final class Pool {

        final List<Entry> entries;
        final int totalWeight;

        Pool(Entry... items) {
            this.entries = Collections.unmodifiableList(Arrays.asList(items));
            int sum = 0;
            for (Entry item : items) {
                sum += item.basisPoints;
            }
            this.totalWeight = sum;
        }
    }

    private static final Map<Integer, Pool> POOLS = buildPools();

    private CashCrateFactory() {
    }

    /** Whether {@code crateItemId} has a verified Classic World reward table. */
    public static boolean isCrate(int crateItemId) {
        return POOLS.containsKey(crateItemId);
    }

    /** Unmodifiable reward table for {@code crateItemId}, or empty when unsupported. */
    public static List<Entry> entries(int crateItemId) {
        Pool pool = POOLS.get(crateItemId);
        return pool == null ? Collections.emptyList() : pool.entries;
    }

    /** Total weight in basis points for {@code crateItemId} (0 when unsupported). */
    public static int totalWeight(int crateItemId) {
        Pool pool = POOLS.get(crateItemId);
        return pool == null ? 0 : pool.totalWeight;
    }

    /** Draws one random reward entry using Nexon's published probability weights. */
    public static Entry roll(int crateItemId) {
        return roll(crateItemId, ThreadLocalRandom.current().nextDouble());
    }

    /** Deterministic weighted roll for {@code random01} in {@code [0.0, 1.0)}. */
    public static Entry roll(int crateItemId, double random01) {
        Pool pool = POOLS.get(crateItemId);
        if (pool == null || pool.totalWeight <= 0) {
            throw new IllegalArgumentException("Unsupported crate: " + crateItemId);
        }
        double clamped = Math.max(0.0, Math.min(0.999999999999, random01));
        int target = (int) (clamped * pool.totalWeight);
        int cumulative = 0;
        for (Entry entry : pool.entries) {
            cumulative += entry.basisPoints;
            if (target < cumulative) {
                return entry;
            }
        }
        return pool.entries.get(pool.entries.size() - 1);
    }

    private static Map<Integer, Pool> buildPools() {
        Map<Integer, Pool> map = new HashMap<>();
        map.put(MYSTERY_FASHION_CRATE, mysteryFashionCrate());
        map.put(FOUNDERS_MYSTERY_FASHION_CRATE, foundersFashionCrate());
        map.put(HALLOWEEN_MYSTERY_FASHION_CRATE, halloweenFashionCrate());
        map.put(BLACK_FRIDAY_MYSTERY_FASHION_CRATE, blackFridayFashionCrate());
        map.put(AURORA_MYSTERY_FASHION_CRATE, auroraFashionCrate());
        map.put(SIGNATURE_STYLE_COLLECTION, signatureStyleCollection());
        return Collections.unmodifiableMap(map);
    }

    // Nexon general-post/46331
    private static Pool mysteryFashionCrate() {
        return new Pool(
            new Entry(1007205, 200, "Gothic Mini Hat"),
            new Entry(1007206, 200, "Gothic Headband"),
            new Entry(1057200, 200, "Gothic Overall"),
            new Entry(1077086, 200, "Gothic Boots"),
            new Entry(1007045, 100, "Khaki Goggled Beanie"),
            new Entry(1007328, 100, "Black Snowboard Helmet"),
            new Entry(1057295, 200, "Black Snowboard Overall"),
            new Entry(1047011, 200, "Yellow Snowboard Top"),
            new Entry(1067010, 200, "Yellow Snowboard Pants"),
            new Entry(1077114, 200, "Snowboard Boots"),
            new Entry(1007627, 250, "Bat Costume Hood"),
            new Entry(1047271, 250, "Bat Costume Sweater"),
            new Entry(1067164, 250, "Dark Purple Jeans"),
            new Entry(1077151, 250, "Black High Tops"),
            new Entry(1017056, 100, "Eye Scar"),
            new Entry(1007337, 200, "Angora Hat"),
            new Entry(1007355, 100, "Paper Boat Hat"),
            new Entry(1107043, 150, "Newspaper Cape"),
            new Entry(1007718, 200, "Ramling Hair Pin"),
            new Entry(1057435, 200, "Ramling PJs"),
            new Entry(1077234, 200, "Ramling Slippers"),
            new Entry(1087075, 200, "Ramling Fur Glove"),
            new Entry(1047138, 250, "Pink Wool Jacket"),
            new Entry(1047236, 250, "Vintage Hoodie Jacket"),
            new Entry(1047145, 250, "Red Turtleneck Sweater"),
            new Entry(1047136, 250, "Blue Down Parka"),
            new Entry(1067100, 250, "Denim Skirt & Striped Sox"),
            new Entry(1067055, 250, "Rolled-Up Jeans"),
            new Entry(1067026, 250, "Hip Hop Jeans"),
            new Entry(1017092, 100, "Apple Bubble Gum"),
            new Entry(1007211, 250, "Pink Angel Wing Cap"),
            new Entry(1057228, 250, "Pink Angel Uniform"),
            new Entry(1702260, 100, "Pink Angel Syringe"),
            new Entry(1077089, 250, "Pink Angel Wing Shoes"),
            new Entry(1107030, 100, "Pink Ribbon"),
            new Entry(1047255, 200, "Black Rider Jacket"),
            new Entry(1047217, 200, "Bohemian Hooded Jacket"),
            new Entry(1067043, 250, "Red Wild Pants"),
            new Entry(1067023, 200, "Cargo Pants"),
            new Entry(1702089, 200, "Frog Claw"),
            new Entry(1057277, 200, "Big Kimono"),
            new Entry(1057348, 200, "Coastal Winter Wear"),
            new Entry(1057192, 200, "Navy Blue Au Luxe"),
            new Entry(1057335, 200, "Sky Blue Padded Coat"),
            new Entry(1057392, 200, "Japanesque Dress"),
            new Entry(1077061, 200, "Kimono Shoes"),
            new Entry(1047118, 200, "Angora Mustang"),
            new Entry(1047186, 200, "Orange Pea Coat"),
            new Entry(1067119, 200, "White Faded Jeans"),
            new Entry(1087043, 200, "Snowflake Gloves")
        );
    }

    // Nexon general-post/45538
    private static Pool foundersFashionCrate() {
        return new Pool(
            new Entry(1007077, 100, "Angel Halo"),
            new Entry(1057020, 100, "Toga"),
            new Entry(1107011, 100, "Baby Angel Wings"),
            new Entry(1702004, 100, "Angel Wand"),
            new Entry(1702022, 100, "Cherub's Bow"),
            new Entry(1007046, 200, "Blue Cap"),
            new Entry(1047043, 250, "Orange Baseball Jacket"),
            new Entry(1047082, 250, "Rainbow Knit"),
            new Entry(1067009, 250, "Ripped Jeans"),
            new Entry(1702010, 100, "Orange Toy Hammer"),
            new Entry(1007061, 250, "Blue Bucket Hat"),
            new Entry(1047093, 250, "Tourist T"),
            new Entry(1067027, 250, "White Jeans"),
            new Entry(1027004, 100, "Black Sunglasses"),
            new Entry(1007003, 250, "Cat Hat"),
            new Entry(1057049, 250, "Cat Suit"),
            new Entry(1077017, 250, "Gold Kitty Slippers"),
            new Entry(1112215, 250, "Kitty Chat Ring"),
            new Entry(1007091, 250, "Meshcap"),
            new Entry(1047035, 250, "Pink Allstar"),
            new Entry(1067015, 250, "Jean Shorts"),
            new Entry(1007116, 250, "Beret"),
            new Entry(1047072, 250, "Red Sailor Shirt"),
            new Entry(1067056, 250, "Red Sailor Skirt"),
            new Entry(1077056, 250, "Black Enamel Shoes"),
            new Entry(1007096, 300, "Patissier Hat"),
            new Entry(1057022, 300, "Patissier Uniform"),
            new Entry(1702012, 100, "Yellow Spatula"),
            new Entry(1007142, 100, "Bunny Ears"),
            new Entry(1007136, 100, "Bunny Earmuffs"),
            new Entry(1107015, 100, "Orange Mushroom Balloon"),
            new Entry(1087020, 250, "Blue Watch"),
            new Entry(1047076, 250, "Red Trainer Jacket"),
            new Entry(1067060, 250, "Red Trainer Pants"),
            new Entry(1077057, 250, "Yellow Rainbow Sneaks"),
            new Entry(1017022, 100, "Dollish Pink"),
            new Entry(1057097, 250, "Purple Dorothy Dress"),
            new Entry(1007139, 200, "Sailor Hat"),
            new Entry(1057091, 200, "Sailor Outfit"),
            new Entry(1057093, 200, "White Ribboned Sailor Dress"),
            new Entry(1047025, 100, "Slime T-Shirt"),
            new Entry(1077029, 100, "Slime Slippers"),
            new Entry(1037003, 100, "Slime Earrings"),
            new Entry(1007134, 250, "Reggae Hat"),
            new Entry(1047090, 250, "Orange Hooded Shirt"),
            new Entry(1047037, 250, "White Hooded Vest"),
            new Entry(1067076, 250, "Butterfly Skirt"),
            new Entry(1047027, 250, "Beetle Long Sleeve"),
            new Entry(1067001, 250, "Lined Hip-Hop Pants"),
            new Entry(1112100, 100, "White Label Ring")
        );
    }

    // Nexon general-post/46524
    private static Pool halloweenFashionCrate() {
        return new Pool(
            new Entry(1007033, 200, "Tiger Mask"),
            new Entry(1047023, 200, "Prisoner Top"),
            new Entry(1067020, 200, "Prisoner Pants"),
            new Entry(1087005, 200, "Brown Bandage"),
            new Entry(1007102, 300, "Scream Mask"),
            new Entry(1047058, 200, "Skull T-Shirt"),
            new Entry(1067166, 300, "Bone Buckled Slacks"),
            new Entry(1007374, 300, "Skull Beanie"),
            new Entry(1057036, 300, "Dark Suit"),
            new Entry(1057052, 300, "Dark Enamel Suit"),
            new Entry(1077014, 300, "Black Leather Boots"),
            new Entry(1087006, 200, "Black Bandage"),
            new Entry(1027019, 100, "Skull Patch"),
            new Entry(1057024, 250, "Grey Skull Overall"),
            new Entry(1057025, 250, "Red Skull Overall"),
            new Entry(1087036, 200, "Skull Gloves"),
            new Entry(1057040, 200, "Black Coat of Death"),
            new Entry(1057058, 200, "Ghost Suit"),
            new Entry(1077034, 300, "Black Shoes of Death"),
            new Entry(1007104, 200, "Hat of Death"),
            new Entry(1077099, 200, "Ragged Gomushin"),
            new Entry(1007115, 200, "Witch Hat"),
            new Entry(1057037, 300, "Ghost Costume"),
            new Entry(1057053, 200, "Witch Clothes"),
            new Entry(1702036, 100, "Witch's Broomstick"),
            new Entry(1107006, 100, "Gargoyle Wings"),
            new Entry(1017000, 100, "Battle Scar"),
            new Entry(1007135, 200, "Mummy Hat"),
            new Entry(1057100, 200, "Mummy Suit"),
            new Entry(1017021, 200, "Mummy Mask"),
            new Entry(1087018, 200, "White Bandage"),
            new Entry(1107012, 100, "Devil Wings"),
            new Entry(1007013, 200, "Blue Chinese Undead Hat"),
            new Entry(1057003, 200, "Blue Chinese Undead Costume"),
            new Entry(1007368, 200, "Maple-Stein Head"),
            new Entry(1017074, 200, "Maple-Stein Face"),
            new Entry(1007367, 100, "Demon Goblin"),
            new Entry(1007465, 200, "Pumpkin Hat"),
            new Entry(1007362, 200, "Pumpkin Headgear"),
            new Entry(1057346, 200, "Pumpkin Suit"),
            new Entry(1702096, 200, "Glowing Pumpkin Basket"),
            new Entry(1702325, 100, "Evil Skull"),
            new Entry(1702326, 100, "Cat Soul"),
            new Entry(1007287, 200, "Devilish Horns"),
            new Entry(1007525, 200, "Devil Horns"),
            new Entry(1007706, 200, "Dark Devil Hat"),
            new Entry(1107052, 200, "Coffin of Gloom"),
            new Entry(1107065, 100, "Count Dracula Cape"),
            new Entry(1007489, 200, "Iljimae Mask"),
            new Entry(1057354, 200, "Stealth Suit")
        );
    }

    // Nexon general-post/48411
    private static Pool blackFridayFashionCrate() {
        return new Pool(
            new Entry(1007157, 200, "Dark Musician Headphones"),
            new Entry(1057105, 200, "Dark Musician Coat"),
            new Entry(1107024, 100, "Dark Musician Scarf"),
            new Entry(1077152, 200, "Dark Musician Shoes"),
            new Entry(1007190, 200, "Chained Princess Ribbon"),
            new Entry(1057124, 100, "Chained Princess Coat"),
            new Entry(1107025, 100, "Chained Princess Chain"),
            new Entry(1077153, 200, "Chained Princess Shoes"),
            new Entry(1027081, 200, "Chained Princess Face Accessory"),
            new Entry(1007223, 250, "Fluffy Cat Hood"),
            new Entry(1057253, 250, "Fluffy Cat Outfit"),
            new Entry(1087069, 250, "Cat Lolita Gloves"),
            new Entry(1107023, 200, "Cat Lolita Cape"),
            new Entry(1077223, 250, "Cat Lolita Shoes"),
            new Entry(1007641, 250, "Lucia Hat"),
            new Entry(1057431, 250, "Lucia Outfit"),
            new Entry(1107022, 250, "Lucia Cape"),
            new Entry(1077092, 300, "Lucia Shoes"),
            new Entry(1007514, 150, "Maid Headband"),
            new Entry(1057209, 200, "Maid Dress"),
            new Entry(1077082, 250, "Maid Shoes"),
            new Entry(1007208, 200, "Elizabeth Hat"),
            new Entry(1057218, 200, "Elizabeth Dress"),
            new Entry(1087028, 200, "Elizabeth Gloves"),
            new Entry(1702052, 150, "Elizabeth Fan"),
            new Entry(1027050, 150, "Butterfly Ball Mask"),
            new Entry(1047272, 300, "Rabbit Top"),
            new Entry(1067197, 300, "Rabbit Bottom"),
            new Entry(1047213, 200, "80's Knit Pullover"),
            new Entry(1067195, 300, "Funky Xylophone Leggings"),
            new Entry(1047165, 300, "Black Skull Hooded Vest"),
            new Entry(1067137, 300, "Low-Rise Ripped Jeans"),
            new Entry(1027095, 150, "Aviator Shades"),
            new Entry(1702242, 100, "Alien Mug"),
            new Entry(1017054, 150, "Blush"),
            new Entry(1007431, 200, "Pierced Apple"),
            new Entry(1007324, 200, "Slime Hair Pin"),
            new Entry(1007325, 200, "Mushroom Hair Pin"),
            new Entry(1007212, 200, "Red Hood Bandana"),
            new Entry(1057229, 200, "Little Red Riding Dress"),
            new Entry(1077090, 300, "Red Ribbon Shoes"),
            new Entry(1702225, 100, "Strawberry Basket"),
            new Entry(1057291, 200, "Hip Hop Sweats"),
            new Entry(1057101, 200, "Pink Pop Suit"),
            new Entry(1702024, 100, "Blazing Sword"),
            new Entry(1702130, 100, "Slime Stick"),
            new Entry(1087038, 200, "Love Gloves"),
            new Entry(1027002, 200, "Yellow Shades"),
            new Entry(1112144, 100, "Frog Label Ring"),
            new Entry(1112259, 150, "Frog Word Bubble Ring")
        );
    }

    // Nexon general-post/45659
    private static Pool auroraFashionCrate() {
        return new Pool(
            new Entry(1007144, 150, "White Choco Bunny"),
            new Entry(1057092, 250, "Splash Choco Boy"),
            new Entry(1057098, 250, "Splash Choco Girl"),
            new Entry(1077060, 250, "Cacao Bear Shoes"),
            new Entry(1087021, 250, "Chocolate Ribbon"),
            new Entry(1702048, 150, "Soft Chocolate Fondue Scepter"),
            new Entry(1017024, 200, "Choco Candy Cookie"),
            new Entry(1007145, 500, "Black Cat Beanie"),
            new Entry(1007146, 500, "Sky Blue Cat Beanie"),
            new Entry(1007147, 500, "Orange Cat Beanie"),
            new Entry(1007143, 500, "Heart Sunglasses"),
            new Entry(1047100, 500, "Red Check Rider"),
            new Entry(1067082, 500, "Violet Dot Jeans"),
            new Entry(1047099, 500, "Pink Bunny Sweater"),
            new Entry(1067081, 500, "Hearts Tights"),
            new Entry(1077059, 500, "Pink Elephant Slippers"),
            new Entry(1047098, 450, "Loose Fit Sweater"),
            new Entry(1067080, 450, "Stocking Shorts"),
            new Entry(1702047, 200, "Detective Glass"),
            new Entry(1027037, 200, "Blank Eye Patch"),
            new Entry(1017023, 200, "Heartbreaker Lips"),
            new Entry(1702046, 200, "Starlight Heart Scepter"),
            new Entry(1112227, 575, "Ink-and-Wash Thought Bubble Ring"),
            new Entry(1112223, 575, "Ink-and-Wash Painting Name Tag Ring"),
            new Entry(1112113, 575, "Chocolate Label Ring"),
            new Entry(1112231, 575, "Chocolate Chat Ring")
        );
    }

    // Outfit set coupons land in the Cash tab (inventory type 5), not the Cash Equipment tab.
    private static Pool signatureStyleCollection() {
        return new Pool(
            new Entry(5680002, 150, "Frieren Outfit Set Coupon"),
            new Entry(5680003, 150, "Frieren Outfit Set (Ringlets) Coupon"),
            new Entry(5680004, 150, "Frieren Outfit Set (Sleep) Coupon"),
            new Entry(5680007, 250, "Himmel Outfit Set Coupon"),
            new Entry(5680005, 700, "Fern Outfit Set Coupon"),
            new Entry(5680008, 800, "\u00dcbel Outfit Set Coupon"),
            new Entry(5680006, 800, "Stark Outfit Set Coupon"),
            new Entry(5680009, 2000, "Aura Outfit Set Coupon"),
            new Entry(5680010, 2000, "Linie Outfit Set Coupon"),
            new Entry(5680011, 3000, "L\u00fcgner Outfit Set Coupon")
        );
    }
}
