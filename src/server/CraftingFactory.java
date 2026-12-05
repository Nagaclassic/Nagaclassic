// Credits: NagasakiGG
package server;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import provider.MapleData;
import provider.MapleDataProviderFactory;
import provider.MapleDataTool;

/**
 * Crafting recipes from Etc.wz/CraftRecipe.img, as MoopleDEV's MakerItemFactory: one entry per recipe,
 * keyed like the client (loader 21C8D0): (10 * profession + level) * 1000 + index.
 *
 * Professions are profession skills 92000000 + 10000 * index (21B990): 0 Smithing, 1 Weaponcrafting,
 * 2 Tailoring, 3 Woodcrafting, 4 Leatherworking, 5 Arcforge. The skill value packs the crafting level and
 * EXP as level &lt;&lt; 24 | exp (client 829790/828280).
 */
public final class CraftingFactory {

    public static final int FIRST_PROFESSION_SKILL = 92000000;
    public static final int PROFESSIONS = 6;

    private static Map<Integer, Recipe> recipes;

    private CraftingFactory() {
    }

    public static final class Ingredient {

        public final int itemId, count;

        Ingredient(int itemId, int count) {
            this.itemId = itemId;
            this.count = count;
        }
    }

    public static final class Recipe {

        public final int id, profession, level, index;
        public final int coolTimeSec, processTimeMs, meso, additiveItemId, additiveCount;
        public final int skillId, reqSkillLevel;
        public final List<Ingredient> ingredients;
        public final int resultItemId, resultCount, exp;

        Recipe(int profession, int level, int index, MapleData node) throws IOException {
            this.profession = profession;
            this.level = level;
            this.index = index;
            this.id = (10 * profession + level) * 1000 + index;
            coolTimeSec = MapleDataTool.getValueInt(node, "CoolTimeSec", 0);
            processTimeMs = MapleDataTool.getValueInt(node, "ProcessTimeMS", 0);
            meso = MapleDataTool.getValueInt(node, "Meso", 0);
            additiveItemId = MapleDataTool.getValueInt(node, "AdditiveItemID", 0);
            additiveCount = MapleDataTool.getValueInt(node, "AdditiveCount", 0);
            MapleData check = MapleDataTool.child(MapleDataTool.child(node, "Conditions"), "SkillCheck");
            skillId = check == null ? 0 : MapleDataTool.getValueInt(check, "SkillID", 0);
            reqSkillLevel = check == null ? 0 : MapleDataTool.getValueInt(check, "reqSkillLevel", 0);
            List<Ingredient> parts = new ArrayList<>();
            MapleData list = MapleDataTool.child(node, "Ingredients");
            if (list != null) {
                for (MapleData part : list.getChildren()) {
                    parts.add(new Ingredient(MapleDataTool.getValueInt(part, "item", 0), MapleDataTool.getValueInt(part, "count", 0)));
                }
            }
            ingredients = Collections.unmodifiableList(parts);
            MapleData result = MapleDataTool.child(node, "Results");
            resultItemId = result == null ? 0 : MapleDataTool.getValueInt(result, "item", 0);
            resultCount = result == null ? 0 : MapleDataTool.getValueInt(result, "count", 0);
            exp = result == null ? 0 : MapleDataTool.getValueInt(result, "exp", 0);
            if (skillId != professionSkill(profession) || resultItemId <= 0 || resultCount <= 0 || meso < 0 || processTimeMs < 0
                    || parts.isEmpty() || parts.stream().anyMatch(p -> p.itemId <= 0 || p.count <= 0)) {
                throw new IOException("Invalid crafting recipe " + id);
            }
        }
    }

    /** The profession skill of a profession index (client 21B990); 0 for an invalid index. */
    public static int professionSkill(int profession) {
        return profession >= 0 && profession < PROFESSIONS ? FIRST_PROFESSION_SKILL + 10000 * profession : 0;
    }

    /** The profession index of a skill ID (client 21BA00), or -1. */
    public static int profession(int skillId) {
        int offset = skillId - FIRST_PROFESSION_SKILL;
        return offset >= 0 && offset % 10000 == 0 && offset / 10000 < PROFESSIONS ? offset / 10000 : -1;
    }

    public static synchronized Recipe getRecipe(int id) throws IOException {
        return recipes().get(id);
    }

    public static synchronized Map<Integer, Recipe> getRecipes() throws IOException {
        return recipes();
    }

    private static Map<Integer, Recipe> recipes() throws IOException {
        if (recipes == null) {
            Map<Integer, Recipe> loaded = new HashMap<>();
            MapleData root = MapleDataProviderFactory.getImage("Etc.wz", "CraftRecipe.img");
            for (MapleData profession : root.getChildren()) {
                for (MapleData level : profession.getChildren()) {
                    for (MapleData recipe : level.getChildren()) {
                        Recipe parsed = new Recipe(Integer.parseInt(profession.getName()), Integer.parseInt(level.getName()),
                                Integer.parseInt(recipe.getName()), recipe);
                        if (loaded.put(parsed.id, parsed) != null) {
                            throw new IOException("Duplicate crafting recipe " + parsed.id);
                        }
                    }
                }
            }
            recipes = Collections.unmodifiableMap(loaded);
        }
        return recipes;
    }

    // ---- Crafting level and EXP (client 21B7F0, 21B880, 829790) ----

    public static int level(int skillValue) {
        return skillValue >>> 24;
    }

    public static int exp(int skillValue) {
        return skillValue & 0xffffff;
    }

    /**
     * Profession kits (String.wz/Consume.img: "increases the amount of crafting skill EXP gained from <profession>
     * by 10% for 15 minutes"): item ID -> profession index, or -1.
     */
    public static int kitProfession(int itemId) {
        switch (itemId) {
            case 2002005: return 1; // Weaponcrafting Kit
            case 2002006: return 3; // Woodcrafting Kit
            case 2002007: return 0; // Smithing Kit
            case 2002008: return 4; // Leatherworking Kit
            case 2002009: return 2; // Tailoring Kit
            case 2002010: return 5; // Arcforging Kit
            default: return -1;
        }
    }

    /** Kit bonus from the item descriptions: +10% crafting EXP for 15 minutes. */
    public static final int KIT_EXP_PERCENT = 110;
    public static final long KIT_MILLIS = 15 * 60 * 1000L;

    public static int pack(int level, int exp) {
        return level << 24 | exp;
    }

    /** EXP to the next level (21B7F0): 50, then *1.32 + 100 up to level 10 (*1.22 after); 0 above level 8. */
    public static int expToNext(int level) {
        if (level > 8) {
            return 0;
        }
        int exp = 50;
        for (int step = 2; step <= level; step++) {
            exp = (int) Math.floor(exp * (step <= 10 ? 1.32 : 1.22)) + 100;
        }
        return exp;
    }

    /**
     * Highest crafting level: 9. Levels are 1-based (the skill value's level byte, 0 = not learned), the
     * client's EXP table (21B7F0) ends after level 8 -> 9, and CraftRecipe.img has reqSkillLevel 9 recipes.
     * The level 10 recipes stay out of reach (disabled in Classic World).
     */
    public static final int TOP_LEVEL = 9;

    /**
     * Highest crafting level the character level allows: level / 5 from character level 10 (unlock), capped
     * at {@link #TOP_LEVEL}, so crafting level 9 needs character level 45. The client's 21B880 (no direct
     * caller) clamps the same quotient to 8; the EXP table and the recipes above decide the top instead.
     */
    public static int maxLevel(int characterLevel) {
        return characterLevel < 10 ? 0 : Math.min(TOP_LEVEL, characterLevel / 5);
    }

    /**
     * Adds crafting EXP to a profession skill value. An unlearned profession (0) is learned at level 1.
     * EXP levels up while the character level allows; at the cap the bar stays full (exp = expToNext) and
     * further EXP is lost, as the guides describe.
     */
    public static int addExp(int skillValue, int gain, int characterLevel) {
        if (gain <= 0) {
            return skillValue;
        }
        int level = level(skillValue), exp = exp(skillValue);
        if (level == 0) {
            return pack(1, 0);
        }
        long total = (long) exp + gain;
        int cap = Math.max(level, maxLevel(characterLevel));
        while (level < cap && expToNext(level) > 0 && total >= expToNext(level)) {
            total -= expToNext(level);
            level++;
        }
        int next = expToNext(level);
        if (next == 0) {
            total = 0; // top level: the client shows no EXP there (829790 clamps to expToNext = 0)
        } else if (total > next) {
            total = next; // at the character-level cap the bar stays full until the character levels up
        }
        return pack(level, (int) Math.min(total, 0xffffff));
    }
}
