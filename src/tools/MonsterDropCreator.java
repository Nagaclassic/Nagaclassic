/*
	This file is part of the OdinMS Maple Story Server
    Copyright (C) 2008 ~ 2010 Patrick Huy <patrick.huy@frz.cc>
                       Matthias Butz <matze@odinms.de>
                       Jan Christian Meyer <vimes@odinms.de>

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License version 3
    as published by the Free Software Foundation. You may not use, modify
    or distribute this program under any other version of the
    GNU Affero General Public License.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
package tools;

import constants.ServerConstants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashSet;
import java.util.Set;
import provider.MapleData;
import provider.MapleDataProviderFactory;
import provider.MapleDataTool;
import provider.wz.MapleDataType;
import provider.wz.XMLDomMapleData;

/**
 * MonsterBook reward export adapted from MoopleEurope-v70. Original generator: Bassoe;
 * modifications: LightPepsi; item lookup: Snow. Classic XML validation and standalone SQL output:
 * NagasakiGG. Chances are reference heuristics, not recovered Classic server probabilities.
 */
public final class MonsterDropCreator {

    private static final int COMMON_ETC_RATE = 600000;
    private static final int SUPER_BOSS_ITEM_RATE = 300000;
    private static final int POTION_RATE = 20000;
    private static final int ARROWS_RATE = 25000;

    private MonsterDropCreator() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && (args[0].equals("--help") || args[0].equals("-h"))) {
            System.out.println("Usage: MonsterDropCreator [--input MonsterBook.img.xml|WZ_XML_DIRECTORY]" + " [--output FILE.sql]");
            System.out.println("Default input: configured WZ XML directory / String.wz/MonsterBook.img.xml.");
            System.out.println("Default output: sql/MonsterDrops.sql. Existing output is preserved; choose a" + " new filename.");
            System.out.println("Exports explicit MonsterBook reward entries with MoopleEurope-v70 getChance" + " heuristics.");
            System.out.println("Does not connect to MySQL, import v70 drop lists, or reconstruct original" + " Classic drop chances.");
            return;
        }
        Path input = null;
        Path output = Paths.get("sql/MonsterDrops.sql");
        Set<String> options = new LinkedHashSet<>();
        for (int i = 0; i < args.length; i += 2) {
            if (i + 1 >= args.length || args[i + 1].trim().isEmpty() || !options.add(args[i])) {
                throw new IllegalArgumentException("Each option requires one path and may appear once; use --help");
            }
            if (args[i].equals("--input")) {
                input = Paths.get(args[i + 1]);
            } else if (args[i].equals("--output")) {
                output = Paths.get(args[i + 1]);
            } else {
                throw new IllegalArgumentException("Unknown option: " + args[i]);
            }
        }
        if (input == null) {
            ServerConstants.load();
            input = ServerConstants.getWzPath();
        }
        int rows = generate(input, output);
        System.out.println("Generated " + rows + " heuristic drop rows: " + output.toAbsolutePath().normalize());
        System.out.println("Review monster/item IDs and chances before importing. No database was changed.");
    }

    public static int generate(Path input, Path output) throws IOException {
        Path normalizedInput = input.toAbsolutePath().normalize();
        Path destination = output.toAbsolutePath().normalize();
        if (Files.exists(destination)) {
            throw new IOException("Output already exists; choose another --output path: " + destination);
        }
        MapleData root;
        String sourceLabel;
        Path bookFile = findBookOrNull(normalizedInput);
        boolean useProvider = bookFile == null && Files.isDirectory(normalizedInput);
        String previousWz = System.getProperty("wzpath");
        if (useProvider) {
            System.setProperty("wzpath", normalizedInput.toString());
        }
        try {
            if (useProvider) {
                if (!MapleDataProviderFactory.hasImage("String.wz", "MonsterBook.img")) {
                    throw new IOException("MonsterBook.img is missing. The supplied Classic WZ source has no monster"
                            + " reward lists; original drop chances cannot be recovered from Mob.wz alone."
                            + " Supply --input with verified MonsterBook XML. No SQL was generated: " + normalizedInput);
                }
                root = MapleDataProviderFactory.getImage("String.wz", "MonsterBook.img");
                sourceLabel = normalizedInput.resolve("String.wz/MonsterBook.img").toString();
            } else {
                if (bookFile == null) {
                    throw new IOException("MonsterBook.img.xml is missing. The supplied Classic WZ export has no monster"
                            + " reward lists; original drop chances cannot be recovered from Mob.wz alone."
                            + " Supply --input with verified MonsterBook XML. No SQL was generated: " + normalizedInput);
                }
                root = readXml(bookFile);
                sourceLabel = bookFile.toString();
            }
            if (root.getType() != MapleDataType.PROPERTY || !"MonsterBook.img".equals(root.getName())) {
                throw new IOException("Expected a MonsterBook.img root: " + sourceLabel);
            }
            Path stringDirectory = bookFile == null ? null : bookFile.getParent();
            Path mobDirectory = stringDirectory != null && stringDirectory.endsWith("String.wz")
                    ? stringDirectory.getParent().resolve("Mob.wz") : null;
            StringBuilder sql = new StringBuilder();
            sql.append("-- Generated by MonsterDropCreator; Classic adaptation: NagasakiGG.\n")
               .append("-- Original generator: Bassoe, LightPepsi; item lookup credit: Snow;" + " OdinMS AGPL-3.0.\n")
               .append("-- Source: ").append(sourceLabel.replace('\n', ' ').replace('\r', ' ')).append('\n')
               .append("-- Rates: MoopleEurope-v70 getChance reference heuristics (out of" + " 1000000).\n")
               .append("-- These are NOT recovered Classic server probabilities. Review IDs and" + " rates before import.\n")
               .append("-- No hardcoded extra-monster lists or implicit quest/global/meso drops" + " were added.\n")
               .append("-- Existing configured monster/item/quest rules are preserved on repeat" + " import.\n")
               .append("START TRANSACTION;\n");
            Set<String> seen = new LinkedHashSet<>();
            int missingMetadata = 0;
            for (MapleData monster : root.getChildren()) {
                int monsterId = positive(monster.getName(), "monster ID");
                MapleData rewards = MapleDataTool.child(monster, "reward");
                if (rewards == null) {
                    continue;
                }
                boolean boss = false;
                String mobImg = String.format(java.util.Locale.ROOT, "%07d.img", monsterId);
                if (useProvider) {
                    if (MapleDataProviderFactory.hasImage("Mob.wz", mobImg)) {
                        MapleData info = MapleDataTool.child(MapleDataProviderFactory.getImage("Mob.wz", mobImg), "info");
                        boss = info != null && MapleDataTool.getValueInt(info, "boss", 0) != 0;
                    } else if (!rewards.getChildren().isEmpty()) {
                        missingMetadata++;
                    }
                } else {
                    Path mob = mobDirectory == null ? null : mobDirectory.resolve(mobImg + ".xml");
                    if (mob != null && Files.isRegularFile(mob)) {
                        MapleData info = MapleDataTool.child(readXml(mob), "info");
                        boss = info != null && MapleDataTool.getValueInt(info, "boss", 0) != 0;
                    } else if (!rewards.getChildren().isEmpty()) {
                        missingMetadata++;
                    }
                }
                for (MapleData reward : rewards.getChildren()) {
                    int itemId = positive(MapleDataTool.valueText(reward), "reward item ID");
                    if (itemId < 1000000 || itemId >= 6000000) {
                        throw new IOException("Invalid item template category: " + itemId);
                    }
                    if (!seen.add(monsterId + ":" + itemId)) {
                        continue;
                    }
                    int chance = getChance(itemId, monsterId, boss);
                    sql.append("INSERT INTO drop_data" + " (dropperid,itemid,minimum_quantity,maximum_quantity,questid,chance)" + " SELECT ")
                       .append(monsterId).append(',').append(itemId).append(",1,1,0,").append(chance)
                       .append(" WHERE NOT EXISTS (SELECT 1 FROM drop_data WHERE dropperid=").append(monsterId)
                       .append(" AND itemid=").append(itemId).append(" AND questid=0);\n");
                }
            }
            if (seen.isEmpty()) {
                throw new IOException("MonsterBook contains no reward entries; no SQL was generated: " + sourceLabel);
            }
            sql.append("COMMIT;\n");
            if (missingMetadata > 0) {
                String note = "Missing Mob.wz metadata for " + missingMetadata + " reward-bearing monsters; getChance used boss=false for those" + " entries.";
                sql.insert(0, "-- " + note + "\n");
                System.out.println(note);
            }
            Files.createDirectories(destination.getParent());
            Files.write(destination, sql.toString().getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
            return seen.size();
        } finally {
            if (useProvider) {
                if (previousWz == null) {
                    System.clearProperty("wzpath");
                } else {
                    System.setProperty("wzpath", previousWz);
                }
            }
        }
    }

    private static Path findBookOrNull(Path input) {
        Path book = input;
        if (Files.isDirectory(input)) {
            book = input.resolve("String.wz/MonsterBook.img.xml");
            if (!Files.isRegularFile(book)) {
                book = input.resolve("MonsterBook.img.xml");
            }
        }
        return Files.isRegularFile(book) ? book : null;
    }

    private static int positive(String value, String field) throws IOException {
        try {
            int number = Integer.parseInt(value);
            if (number > 0) {
                return number;
            }
        } catch (NumberFormatException ignored) {
        }
        throw new IOException("Invalid " + field + ": " + value);
    }

    // 100000 = 10%
    // 10000 = 1%
    // 1000 = 0.1%
    // 100 = 0.01%
    // 10 = 0.001%
    // 1 = 0.0001%
    private static int getChance(int id, int mobid, boolean boss) throws IOException {
        switch (id / 10000) {
            // Hat
            case 100:
                switch (id) {
                    // Targa hat [Malaysia boss]
                    case 1002926:
                    // Scarlion hat [Malaysia boss]
                    case 1002906:
                    // Scarlion boss hat [Malaysia boss]
                    case 1002927:
                    // Targa hat [Malaysia boss]
                    case 1002905:
                    // Zakum helmet
                    case 1002357:
                    // Zakum helmet 2
                    case 1002390:
                    // Zakum helmet 3
                    case 1002430:
                    // Auf haven
                    case 1002972:
                        return SUPER_BOSS_ITEM_RATE;
                }
                return 1500;
            // Earring
            case 103:
                switch (id) {
                    // Element Pierce - Neo Tokyo
                    case 1032062:
                        // 7 Slots earring with +2 to str/dex/int/luk/ma
                        return 100;
                }
                return 1000;
            // Overall
            case 105:
            // Shield
            case 109:
                switch (id) {
                    // Dragon Khanjar
                    case 1092049:
                        return 100;
                }
                return 700;
            // Topwear
            case 104:
            // Pants
            case 106:
            // Shoes
            case 107:
                switch (id) {
                    // Squachy shoe [King slime, Kerning PQ]
                    case 1072369:
                        // 30%
                        return 300000;
                }
                return 800;
            // Gloves
            case 108:
            // Cape
            case 110:
                return 1000;
            // Pendant
            case 112:
                switch (id) {
                    // HT Necklace
                    case 1122000:
                        return SUPER_BOSS_ITEM_RATE;
                    // Timeless pendant lvl 30
                    case 1122011:
                    // Timeless pendant lvl 140
                    case 1122012:
                        // 80%
                        return 800000;
                }
            // 1 Handed sword
            case 130:
            // 1 Handed Axe
            case 131:
            // 1 Handed BW
            case 132:
            // Wand
            case 137:
                switch (id) {
                    // Zakum Tree Branch
                    case 1372049:
                        return 999999;
                }
                return 700;
            // Staff
            case 138:
            // 1 Handed sword and 2 Handed sword
            case 140:
            // 2 Handed axe
            case 141:
            // 2 Handed BW
            case 142:
            // Pole arm
            case 144:
                return 700;
            // Dagger
            case 133:
            // Spear
            case 143:
            // Bow
            case 145:
            // Crossbow
            case 146:
            // Claw
            case 147:
            // Knuckle
            case 148:
            // Gun
            case 149:
                return 500;
            // Scrolls
            case 204:
                switch (id) {
                    // Chaos scroll
                    case 2049000:
                        return 150;
                }
                return 300;
            // All cure potion, Antidote, eyedrop
            case 205:
                // 5%
                return 50000;
            // Arrows
            case 206:
                return 30000;
            // Skillbook
            case 228:
                return 30000;
            // Mastery book
            case 229:
                switch (id) {
                    // Maple Hero 20
                    case 2290096:
                        // 80% rate for HT
                        return 800000;
                    // Maple Hero 30
                    case 2290125:
                        return 100000;
                }
                return 500;
            // Bullets and capsules
            case 233:
                switch (id) {
                    // Armor-Piercing bullet
                    case 2330007:
                        return 50;
                }
                return 500;
            case 400:
                switch (id) {
                    // Leather
                    case 4000021:
                        return 50000;
                    // Nine spirit egg
                    case 4001094:
                        return 999999;
                    // Awren's glass shoe
                    case 4001000:
                        return 5000;
                    // Seal meat
                    case 4000157:
                        // 10%
                        return 100000;
                    // Rubian [Guild PQ]
                    case 4001024:
                    // Key of dimension [Ludi PQ]
                    case 4001023:
                        // 100%
                        return 999999;
                    // Dragon Scale
                    case 4000245:
                    // Dragon Spirit
                    case 4000244:
                        return 2000;
                    // Ancient scroll
                    case 4001005:
                        return 5000;
                    // Flaming feather
                    case 4001006:
                        // 1%
                        return 10000;
                    // Pig's head
                    case 4000017:
                    // Gold tooth
                    case 4000082:
                        // 4%
                        return 40000;
                    // Smiling cone hat
                    case 4000446:
                    // Expressionless cone hat
                    case 4000451:
                    // Sad cone hat
                    case 4000456:
                        // 1%
                        return 10000;
                    // Black armour piece
                    case 4000459:
                        // 2%
                        return 20000;
                    // Dragon Skin
                    case 4000030:
                        // 6%
                        return 60000;
                    // High-Tier Ninja Giant Star
                    case 4000339:
                        // 7%
                        return 70000;
                    // Magic Powder (Brown)
                    case 4007000:
                    // Magic Powder (White)
                    case 4007001:
                    // Magic Powder (Blue)
                    case 4007002:
                    // Magic Powder (Green)
                    case 4007003:
                    // Magic Powder (Yellow)
                    case 4007004:
                    // Magic Powder (Purple)
                    case 4007005:
                    // Magic Powder (Red)
                    case 4007006:
                    // Magic Powder (Black)
                    case 4007007:
                        // 5%
                        return 50000;
                }
                switch (id / 1000) {
                    // ETC
                    case 4000:
                    // Story book, manon cry, orbis rock, eraser, certificate
                    case 4001:
                        return COMMON_ETC_RATE;
                    // Screw, Processed wood, Piece of Ice, Fairy Wing, Stiff Feather,
                    case 4003:
                        // Soft Feather
                        return 200000;
                    // Crystal Ore
                    case 4004:
                    // Magic rock, summoning rock
                    case 4006:
                        return 10000;
                    // Crystal, refined
                    case 4005:
                        return 1000;
                }
            // mineral Ore and refined
            case 401:
            // Jewel ore and refined
            case 402:
                switch (id) {
                    // Piece of time
                    case 4020009:
                        // 0.5%
                        return 5000;
                    // Time rock
                    case 4021010:
                        return SUPER_BOSS_ITEM_RATE;
                }
                return 9000;
            // Lip lock key, cracked dimension, omok, monster card
            case 403:
                switch (id) {
                    // Jumper Cable [Wolf Spider]
                    case 4032024:
                        // 5%
                        return 50000;
                    // Silver Coin - Neo Tokyo
                    case 4032181:
                        // 30%
                        return boss ? 999999 : 300000;
                    // T-1 Socket Adapter [Wolf Spider]
                    case 4032025:
                    // Overload Lens - Neo Tokyo
                    case 4032156:
                    // Afterroad Caterpillar - Neo Tokyo
                    case 4032155:
                    // Eruwater Lazer gun - Neo Tokyo
                    case 4032161:
                    // Maverick booster - Neo Tokyo
                    case 4032163:
                    // Protoroad Spoiler - Neo Tokyo
                    case 4032159:
                        return COMMON_ETC_RATE;
                    // Nano Plant(Y)
                    case 4032166:
                    // Nano Plant(Sigma)
                    case 4032167:
                    // Nano Plant(Omega)
                    case 4032168:
                        // 3%
                        return 10000;
                    // Twisted Radar - Neo Tokyo
                    case 4032158:
                    // Operation unit - Neo Tokyo
                    case 4032151:
                    // Eruwater Transmitter - Neo Tokyo
                    case 4032180:
                    // Portalble lazer Guidance - Neo Tokyo
                    case 4032164:
                        // 0.1%
                        return 2000;
                    // Macro Molecule Autualater - Neo Tokyo
                    case 4032152:
                    // Conductive Polymer Gain - Neo Tokyo
                    case 4032153:
                    // Calculating Domino - Neo Tokyo
                    case 4032154:
                        return 4000;
                }
                return 300;
            // Production stimulator
            case 413:
                // 0.6%
                return 6000;
            // attendance book, pet guide, production manual
            case 416:
                // 0.6%
                return 6000;
        }
        switch (id / 1000000) {
            // Equipment fallback
            case 1:
                return 999999;
            case 2:
                switch (id) {
                    // Elixir
                    case 2000004:
                    case 2000005:
                        // 5%
                        return boss ? 999999 : POTION_RATE;
                    // Power Elixir
                    case 2000006:
                        return boss ? 999999 : mobid == 9420540 ? 50000 : POTION_RATE;
                    case 2022345:
                        return boss ? 999999 : 3000;
                    case 2012002:
                        return 6000;
                    case 2020013:
                    case 2020015:
                        return boss ? 999999 : POTION_RATE;
                    case 2060000:
                    case 2061000:
                    case 2060001:
                    case 2061001:
                        return ARROWS_RATE;
                    case 2070000:
                    case 2070001:
                    case 2070002:
                    case 2070003:
                    case 2070004:
                    case 2070008:
                    case 2070009:
                    case 2070010:
                        return 500;
                    case 2070005:
                        return 400;
                    case 2070006:
                    case 2070007:
                        return 200;
                    case 2070012:
                    case 2070013:
                        return 1500;
                    case 2070019:
                        return 100;
                    case 2210006:
                        return 999999;
                    default:
                        // Mana Elixir Pill, unagi.. etc
                        return POTION_RATE;
                }
            case 3:
                switch (id) {
                    case 3010007:
                    case 3010008:
                        return 500;
                }
                return 2000;
        }
        throw new IOException("No reference drop-rate heuristic for item " + id + "; no SQL was generated. Configure this item explicitly instead.");
    }
    /** An exported XML file as MapleData (any path; the tool does not use -Dwzpath). */
    private static MapleData readXml(Path path) throws IOException {
        try (java.io.FileInputStream input = new java.io.FileInputStream(path.toFile())) {
            return new XMLDomMapleData(input, path.getParent().toFile());
        } catch (RuntimeException malformed) {
            throw new IOException("Invalid Classic XML metadata", malformed);
        }
    }
}
