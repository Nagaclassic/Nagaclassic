// Credits: NagasakiGG
package server.quest;

import client.CharacterStore;
import constants.ServerConstants;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import provider.MapleData;
import provider.MapleDataTool;

/**
 * One Act.img entry of a quest stage, as in MoopleDEV. The rewards themselves are granted inside the
 * quest transaction (ClassicQuests), so they commit together with the quest state.
 */
public final class MapleQuestAction {

    private final MapleQuestActionType type;
    private final MapleData data;

    MapleQuestAction(MapleData data) {
        this.type = MapleQuestActionType.getByWZName(data.getName());
        this.data = data;
    }

    public MapleQuestActionType getType() {
        return type;
    }

    /** One item of an item act: a positive count is given, a negative count is taken. */
    public static final class ItemEntry {

        public final int itemId, count;

        ItemEntry(int itemId, int count) {
            this.itemId = itemId;
            this.count = count;
        }
    }

    /**
     * MoopleDEV ItemAction for this character: entries filtered by gender and job, and one entry drawn by
     * weight among those with a positive prop. Entries with prop -1 are the player's choice: selection is the index among
     * them, as the client's reward window numbers them (18.11 1F0B180, 1F103A0). Returns null for an invalid choice.
     */
    public List<ItemEntry> getItems(CharacterStore.Stored character, Random random, int selection) throws IOException {
        List<ItemEntry> fixed = new ArrayList<>();
        List<ItemEntry> choices = new ArrayList<>();
        List<ItemEntry> weighted = new ArrayList<>();
        List<Integer> weights = new ArrayList<>();
        int total = 0;
        List<MapleData> entries = new ArrayList<>(data.getChildren());
        entries.sort(java.util.Comparator.comparingInt(entry -> Integer.parseInt(entry.getName())));
        for (MapleData entry : entries) {
            int itemId = MapleDataTool.getValueInt(entry, "id", 0);
            int count = MapleDataTool.getValueInt(entry, "count", 0);
            if (itemId <= 0 || count == 0) {
                throw new IOException("Invalid quest item act entry: " + itemId + " x" + count);
            }
            if (!isFor(entry, character)) {
                continue;
            }
            MapleData prop = MapleDataTool.child(entry, "prop");
            if (prop == null) {
                fixed.add(new ItemEntry(itemId, count));
                continue;
            }
            int weight = MapleQuestRequirement.value(prop);
            if (weight < 0) {
                choices.add(new ItemEntry(itemId, count));
            } else if (weight > 0) {
                weighted.add(new ItemEntry(itemId, count));
                weights.add(weight);
                total += weight;
            }
        }
        if (!choices.isEmpty()) {
            if (selection < 0 || selection >= choices.size()) {
                return null;
            }
            fixed.add(choices.get(selection));
        }
        if (total > 0) {
            int roll = random.nextInt(total);
            for (int i = 0; i < weighted.size(); i++) {
                roll -= weights.get(i);
                if (roll < 0) {
                    fixed.add(weighted.get(i));
                    break;
                }
            }
        }
        return Collections.unmodifiableList(fixed);
    }

    /** The entries with a positive count as {itemId, count, resignRemove}; character null for every gender and job. */
    List<int[]> getGivenItems(CharacterStore.Stored character) {
        List<int[]> result = new ArrayList<>();
        for (MapleData entry : data.getChildren()) {
            int count = MapleDataTool.getValueInt(entry, "count", 0);
            if (count > 0 && (character == null || isFor(entry, character))) {
                result.add(new int[] { MapleDataTool.getValueInt(entry, "id", 0), count, MapleDataTool.getValueInt(entry, "resignRemove", 0) });
            }
        }
        return result;
    }

    private static boolean isFor(MapleData entry, CharacterStore.Stored character) {
        int gender = MapleDataTool.getValueInt(entry, "gender", 2);
        long job = Integer.toUnsignedLong(MapleDataTool.getValueInt(entry, "job", 0))
                | (Integer.toUnsignedLong(MapleDataTool.getValueInt(entry, "jobEx", 0)) << 32);
        return (gender == 2 || gender == character.gender) && (job == 0L || jobMatches(job, character.runtime.job));
    }

    /** Client Act/item bitmask (18.11 28B1370): bit (job / 100) in (job | (jobEx << 32)). GM jobs get every entry. */
    static boolean jobMatches(long encoded, int job) {
        if (job / 100 == 9) {
            return true;
        }
        int branch = job / 100;
        return branch >= 0 && branch < 64 && (encoded & (1L << branch)) != 0;
    }

    /**
     * Profession skill acts as {skillId, crafting EXP}; null when an entry is not a profession skill (job
     * skill acts need their own rules).
     */
    public List<int[]> getProfessionExp() {
        List<int[]> result = new ArrayList<>();
        for (MapleData entry : data.getChildren()) {
            int skillId = MapleDataTool.getValueInt(entry, "id", 0);
            int exp = MapleDataTool.getValueInt(entry, "exp", 0);
            if (server.CraftingFactory.profession(skillId) < 0 || exp <= 0) {
                return null;
            }
            result.add(new int[] { skillId, exp });
        }
        return result;
    }

    /** Town contribution reward of a citizenshipContr act (18.11 0x140328750 / Quest.wz Act). */
    public static final class CitizenshipContribution {

        public final int town;
        private final int fixedAmount;
        private final String formula;

        CitizenshipContribution(int town, int fixedAmount, String formula) {
            this.town = town;
            this.fixedAmount = fixedAmount;
            this.formula = formula;
        }

        public int amount(int grade) {
            return formula != null ? Citizenship.evalFormula(formula, grade) : fixedAmount;
        }
    }

    /** Parses Quest.wz Act/citizenshipContr (`town` + `amount` or `amountFormula`). */
    public CitizenshipContribution getCitizenshipContribution() throws IOException {
        int town = MapleDataTool.getValueInt(data, "town", 0);
        if (!Citizenship.isValidTown(town)) {
            throw new IOException("Invalid citizenshipContr town: " + town);
        }
        String formula = MapleDataTool.getValueText(data, "amountFormula", "");
        if (!formula.isEmpty()) {
            Citizenship.evalFormula(formula, 1);
            return new CitizenshipContribution(town, 0, formula);
        }
        int amount = MapleDataTool.getValueInt(data, "amount", 0);
        if (amount <= 0) {
            throw new IOException("Invalid citizenshipContr amount: " + amount);
        }
        return new CitizenshipContribution(town, amount, null);
    }

    /** MoopleDEV FameAction. */
    public int getFame() {
        return MapleQuestRequirement.value(data);
    }

    /** MoopleDEV MesoAction: a positive amount times the meso rate is given, a negative amount is taken. */
    public long getMeso() {
        long mesos = MapleQuestRequirement.value(data);
        ServerConstants.getProperties();
        return mesos > 0 ? mesos * ServerConstants.MESO_RATE : mesos;
    }

    /** EXP reward with the server EXP rate applied; values &lt;= 0 are returned unchanged (invalid). */
    public int getExp() throws IOException {
        int experience = MapleQuestRequirement.value(data);
        if (experience <= 0) {
            return experience;
        }
        ServerConstants.getProperties();
        try {
            return Math.multiplyExact(experience, ServerConstants.EXP_RATE);
        } catch (ArithmeticException overflow) {
            throw new IOException("Quest EXP exceeds the supported range", overflow);
        }
    }
}
