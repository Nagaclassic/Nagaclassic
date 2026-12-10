// Credits: NagasakiGG
package client;

import constants.ClassicJobs;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import provider.MapleData;
import provider.MapleDataProviderFactory;
import provider.MapleDataTool;
import provider.wz.MapleDataType;
import provider.wz.XMLWZFile;
import server.MapleStatEffect;
import tools.PacketIO;

/**
 * Skills from Skill.wz and String.wz/Skill.img, as in MoopleDEV (loadAllSkills, getSkill).
 * <p>
 * The whole catalog (every numeric book of Skill.wz, visible and invisible skills, all levels with their
 * MapleStatEffect) is built once and published as one immutable generation. Every cast, attack check,
 * cost, passive bonus and diagnostic of the running server reads that generation, so a changed export
 * never mixes old levels or prerequisites with new effect values. Changes of the export take effect after
 * a controlled restart (DataWarmup loads the catalog at channel start); there is no hot reload.
 */
public final class SkillFactory {

    /** One loaded generation of the skill catalog. */
    public static final class Catalog {

        final Path source;
        final Map<Integer, Skill> skills;
        final Map<Integer, String> names;
        final List<Integer> books;
        final String fingerprint;
        final List<String> diagnostics;
        final Map<Integer, Map<Integer, Skill.VitalBonus>> vitals;
        final long loadedAt;

        Catalog(Path source, Map<Integer, Skill> skills, Map<Integer, String> names, List<Integer> books, String fingerprint,
                List<String> diagnostics) {
            this.source = source;
            this.skills = Collections.unmodifiableMap(skills);
            this.names = Collections.unmodifiableMap(names);
            this.books = Collections.unmodifiableList(books);
            this.fingerprint = fingerprint;
            this.diagnostics = Collections.unmodifiableList(diagnostics);
            Map<Integer, Map<Integer, Skill.VitalBonus>> v = new TreeMap<>();
            skills.forEach((id, skill) -> {
                if (!skill.vitals.isEmpty()) v.put(id, skill.vitals);
            });
            this.vitals = Collections.unmodifiableMap(v);
            this.loadedAt = System.currentTimeMillis();
        }

        public Map<Integer, Skill> getSkills() {
            return skills;
        }

        /** String.wz/Skill.img name, or null (the export lacks the names of many third job skills). */
        public String getName(int skillId) {
            return names.get(skillId);
        }

        public List<Integer> getBooks() {
            return books;
        }

        /** SHA-256 over the Skill.wz books and String.wz/Skill.img of this generation. */
        public String getFingerprint() {
            return fingerprint;
        }

        /** "skill level: key: reason" lines for unknown, unresolved or inconsistent data. */
        public List<String> getDiagnostics() {
            return diagnostics;
        }
    }

    private static volatile Catalog catalog;

    private SkillFactory() {
    }

    /** String.wz/Skill.img: skill and skill book names. */
    public static MapleData getSkillStrings() throws IOException {
        return MapleDataProviderFactory.getImage("String.wz", "Skill.img");
    }

    /** IDs of the skill books installed in Skill.wz (files named &lt;id&gt;.img), ascending. */
    public static List<Integer> getSkillBookIds() throws IOException {
        List<Integer> ids = new ArrayList<>();
        for (String filename : MapleDataProviderFactory.listImages("Skill.wz", null)) {
            if (filename.matches("[0-9]+\\.img")) {
                ids.add(Integer.parseInt(filename.substring(0, filename.indexOf('.'))));
            }
        }
        Collections.sort(ids);
        return ids;
    }

    /** Whether Skill.wz has the book of this job. */
    public static boolean hasSkillBook(long job) {
        return job >= 0 && job <= 65535 && MapleDataProviderFactory.hasImage("Skill.wz", String.format(Locale.ROOT, "%03d.img", job));
    }

    /**
     * MoopleDEV loadAllSkills: the catalog of the configured WZ source, loaded on first use. A catalog of
     * another path (tests switch -Dwzpath) is replaced by a complete new generation.
     */
    public static Catalog loadAllSkills() throws IOException {
        Path source = MapleDataProviderFactory.getSourceKey();
        Catalog current = catalog;
        if (current != null && current.source.equals(source)) return current;
        synchronized (SkillFactory.class) {
            current = catalog;
            if (current == null || !current.source.equals(source)) {
                current = build(source);
                catalog = current;
            }
            return current;
        }
    }

    /** MoopleDEV getSkill: any skill of the catalog (also invisible helper definitions), or null. */
    public static Skill getSkill(int skillId) throws IOException {
        return loadAllSkills().skills.get(skillId);
    }

    /** The name in String.wz/Skill.img, or null. */
    public static String getSkillName(int skillId) throws IOException {
        return loadAllSkills().names.get(skillId);
    }

    /** Maximum level of every visible skill of every available job (GM book from String.wz when not installed). */
    public static Map<Integer, Integer> maximumRanks() throws IOException {
        Catalog loaded = loadAllSkills();
        Map<Integer, Integer> ranks = new TreeMap<>();
        for (int job : ClassicJobs.available().keySet()) {
            if (ClassicJobs.hasSkillData(job)) {
                loaded.skills.forEach((id, skill) -> {
                    if (ClassicJobs.skillBook(id) == job && !skill.invisible) ranks.put(id, skill.maximum);
                });
            } else if (job == ClassicJobs.GAME_MASTER) {
                addGameMasterRanks(ranks);
            }
        }
        return ranks;
    }

    /** Skills with passive max HP/MP percentages, by skill ID and level. */
    public static Map<Integer, Map<Integer, Skill.VitalBonus>> vitalBonuses() throws IOException {
        return loadAllSkills().vitals;
    }

    private static void addGameMasterRanks(Map<Integer, Integer> ranks) throws IOException {
        // Classic can pack the admin book separately. Its String WZ still lists
        // the actual ranks as h1, h2, ... (one description per skill level).
        MapleData strings = MapleDataProviderFactory.getImage("String.wz", "Skill.img");
        for (MapleData entry : strings.getChildren()) {
            String id = entry.getName();
            if (!id.matches("[0-9]{1,8}") || ClassicJobs.skillBook(Integer.parseInt(id)) != ClassicJobs.GAME_MASTER) {
                continue;
            }
            int maximum = 0;
            for (MapleData description : entry.getChildren()) {
                String rank = description.getName();
                if (description.getType() == MapleDataType.STRING && rank.matches("h[1-9][0-9]{0,2}")) {
                    maximum = Math.max(maximum, Integer.parseInt(rank.substring(1)));
                }
            }
            if (maximum > 0) {
                ranks.put(Integer.parseInt(id), maximum);
            }
        }
    }

    // ---- Building one generation ----

    private static Catalog build(Path source) throws IOException {
        MessageDigest digest = PacketIO.sha256();
        List<String> diagnostics = new ArrayList<>();
        Map<Integer, String> names = new HashMap<>();
        if (MapleDataProviderFactory.hasImage("String.wz", "Skill.img")) {
            boolean xmlString = MapleDataProviderFactory.getWzProvider("String.wz") instanceof XMLWZFile;
            digest.update((xmlString ? "String.wz/Skill.img.xml\n" : "String.wz/Skill.img\n").getBytes(StandardCharsets.UTF_8));
            byte[] stringBytes = MapleDataProviderFactory.getImageBytes("String.wz", "Skill.img");
            if (stringBytes != null) {
                digest.update(stringBytes);
            }
            for (MapleData entry : getSkillStrings().getChildren()) {
                if (entry.getName().matches("[0-9]{1,8}")) {
                    String name = MapleDataTool.getValueText(entry, "name", null);
                    if (name != null) names.put(Integer.parseInt(entry.getName()), name);
                }
            }
        }
        List<Integer> books = getSkillBookIds();
        boolean xmlSkill = MapleDataProviderFactory.getWzProvider("Skill.wz") instanceof XMLWZFile;
        Map<Integer, Skill> skills = new TreeMap<>();
        Map<Integer, Integer> helpers = new TreeMap<>();
        for (int book : books) {
            String image = String.format(Locale.ROOT, "%03d.img", book);
            digest.update(((xmlSkill ? "Skill.wz/" + image + ".xml\n" : "Skill.wz/" + image + "\n")).getBytes(StandardCharsets.UTF_8));
            byte[] bookBytes = MapleDataProviderFactory.getImageBytes("Skill.wz", image);
            if (bookBytes != null) {
                digest.update(bookBytes);
            }
            MapleData root = MapleDataProviderFactory.getImage("Skill.wz", image);
            MapleData entries = MapleDataTool.child(root, "skill");
            if (entries == null) continue;
            for (MapleData entry : entries.getChildren()) {
                String id = entry.getName();
                if (!id.matches("[0-9]{1,8}")) continue;
                int skillId = Integer.parseInt(id);
                if (ClassicJobs.skillBook(skillId) != book) diagnostics.add(skillId + ": listed in book " + book);
                MapleData extra = MapleDataTool.child(entry, "extraSkillInfo");
                if (extra != null) {
                    for (MapleData info : extra.getChildren()) {
                        Integer helper = numberOf(MapleDataTool.child(info, "skill"));
                        if (helper != null) helpers.put(helper, skillId);
                    }
                }
                Skill skill = loadSkill(skillId, entry, diagnostics);
                if (skill != null && skills.putIfAbsent(skillId, skill) != null) diagnostics.add(skillId + ": defined twice");
            }
        }
        helpers.forEach((helper, parent) -> {
            Skill skill = skills.get(helper);
            if (skill == null) diagnostics.add(parent + ": extraSkillInfo names the missing skill " + helper);
            else if (skill.invisible) skill.parent = parent;
        });
        return new Catalog(source, skills, names, books, PacketIO.hex(digest.digest()), diagnostics);
    }

    private static Skill loadSkill(int skillId, MapleData entry, List<String> diagnostics) {
        List<String> found = new ArrayList<>();
        MapleData common = MapleDataTool.child(entry, "common");
        MapleData levels = MapleDataTool.child(entry, "level");
        Map<Integer, MapleData> byLevel = new TreeMap<>();
        if (levels != null) {
            for (MapleData level : levels.getChildren()) {
                if (level.getName().matches("[0-9]{1,3}")) byLevel.put(Integer.parseInt(level.getName()), level);
            }
        }
        int maximum = 0;
        while (byLevel.containsKey(maximum + 1)) maximum++;
        if (maximum != byLevel.size()) found.add("levels are not 1.." + byLevel.size() + "; using 1.." + maximum);
        Integer commonMax = common == null ? null : numberOf(MapleDataTool.child(common, "maxLevel"));
        if (byLevel.isEmpty() && commonMax != null && commonMax > 0) {
            maximum = Math.min(commonMax, 255);
        } else if (commonMax != null && commonMax != maximum) {
            found.add("common/maxLevel " + commonMax + " differs from " + maximum + " level nodes");
        }
        if (maximum == 0) {
            diagnostics.add(skillId + ": no levels");
            return null;
        }
        List<MapleStatEffect> effects = new ArrayList<>(maximum);
        Map<Integer, Skill.VitalBonus> vitals = new HashMap<>();
        java.util.Set<String> levelNotes = new java.util.TreeSet<>();
        for (int level = 1; level <= maximum; level++) {
            List<String> notes = new ArrayList<>();
            MapleStatEffect effect = MapleStatEffect.loadSkillEffect(skillId, level, entry, common, byLevel.get(level), notes);
            levelNotes.addAll(notes);
            effects.add(effect);
            int hp = effect.has("mhpR") ? effect.getValue("mhpR") : 0, mp = effect.has("mmpR") ? effect.getValue("mmpR") : 0;
            if (hp != 0 || mp != 0) vitals.put(level, new Skill.VitalBonus(hp, mp));
        }
        found.addAll(levelNotes);
        Map<Integer, Integer> requirements = new TreeMap<>();
        MapleData req = MapleDataTool.child(entry, "req");
        if (req != null) {
            for (MapleData requirement : req.getChildren()) {
                Integer level = numberOf(requirement);
                // The export writes some prerequisite names with spaces ("2110000 ", " 2211002").
                String other = requirement.getName().trim();
                if (other.matches("[0-9]{1,8}") && level != null) {
                    requirements.put(Integer.parseInt(other), level);
                } else {
                    found.add("req/" + requirement.getName() + ": not a skill level");
                }
            }
        }
        Map<String, String> properties = new TreeMap<>();
        for (MapleData child : entry.getChildren()) {
            if (child.getType() != MapleDataType.PROPERTY && child.getType() != MapleDataType.CANVAS
                    && child.getType() != MapleDataType.SOUND && child.getType() != MapleDataType.UOL) {
                properties.put(child.getName(), MapleDataTool.valueText(child));
            }
        }
        MapleData info = MapleDataTool.child(entry, "info");
        if (info != null) {
            for (MapleData child : info.getChildren()) properties.put("info/" + child.getName(), MapleDataTool.valueText(child));
        }
        boolean invisible = "1".equals(properties.get("invisible"));
        int processType = intOf(properties.get("processtype"));
        int masterLevel = intOf(properties.get("masterLevel"));
        for (String note : found) diagnostics.add(skillId + ": " + note);
        return new Skill(skillId, masterLevel, invisible, processType, requirements, effects, vitals,
                skillId == MapleStatEffect.HEAL ? Skill.Mechanic.HEAL : mechanic(properties, effects), properties);
    }

    /**
     * The cast mechanic from WZ properties (see Skill.Mechanic):
     * - ATTACK: processtype 1, 2, 108, 115 or 116. The client sends such a skill as an attack request, also when it
     *   only weakens monsters (analysis/skill-process).
     * - MOVEMENT: processtype 12 (the client's SetUserBoundJump), or info/casterMove=1 and every level holds only
     *   mpCon, hpCon and range (teleports).
     * - PASSIVE: psd=1, info/type 50 or 51, or no level with a cost, time, damage, target or range value.
     * - ATTACK without a processtype: a level with damage or fixdamage, or with mad and attackCount.
     * - BUFF: a level with timed temporary stats.
     * - UNSUPPORTED otherwise.
     */
    static Skill.Mechanic mechanic(Map<String, String> properties, List<MapleStatEffect> effects) {
        String type = properties.getOrDefault("info/type", "");
        switch (intOf(properties.get("processtype"))) {
            case 1: case 2: case 108: case 115: case 116:
                return Skill.Mechanic.ATTACK;
            case 12:
                return Skill.Mechanic.MOVEMENT;
            default:
        }
        if ("1".equals(properties.get("psd")) || type.equals("50") || type.equals("51")) return Skill.Mechanic.PASSIVE;
        boolean active = false, attack = false, movementOnly = true, buff = false;
        for (MapleStatEffect effect : effects) {
            for (String key : new String[] { "mpCon", "hpCon", "itemCon", "moneyCon", "time", "damage", "fixdamage", "mad", "mobCount", "range" }) {
                active |= effect.has(key);
            }
            attack |= effect.has("damage") || effect.has("fixdamage") || (effect.has("mad") && effect.has("attackCount"));
            for (String key : effect.getValues().keySet()) {
                movementOnly &= key.equals("mpCon") || key.equals("hpCon") || key.equals("range");
            }
            buff |= effect.isBuff();
        }
        if (!active) return Skill.Mechanic.PASSIVE;
        if (attack) return Skill.Mechanic.ATTACK;
        if ("1".equals(properties.get("info/casterMove")) && movementOnly) return Skill.Mechanic.MOVEMENT;
        return buff ? Skill.Mechanic.BUFF : Skill.Mechanic.UNSUPPORTED;
    }

    private static Integer numberOf(MapleData node) {
        node = MapleDataTool.resolveUol(node);
        if (node == null) return null;
        String text = MapleDataTool.valueText(node).trim();
        return text.matches("-?[0-9]{1,9}") ? Integer.valueOf(text) : null;
    }

    private static int intOf(String text) {
        return text != null && text.trim().matches("-?[0-9]{1,9}") ? Integer.parseInt(text.trim()) : 0;
    }
}
