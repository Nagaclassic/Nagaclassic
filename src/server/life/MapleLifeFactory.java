// Credits: NagasakiGG
package server.life;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import provider.MapleData;
import provider.MapleDataProviderFactory;
import provider.MapleDataTool;

/**
 * Monster and NPC data from Mob.wz, Npc.wz and String.wz, as in MoopleDEV.
 */
public final class MapleLifeFactory {

    private static final Logger LOG = Logger.getLogger(MapleLifeFactory.class.getName());
    private static final Map<Integer, MapleMonsterStats> monsterStats = new ConcurrentHashMap<>();
    private static Map<String, String> npcNames;
    private static Map<String, java.util.List<String>> npcDialogue;

    private MapleLifeFactory() {
    }

    /** NPC name from String.wz/Npc.img; "NPC" when the NPC or its name is absent. */
    public static synchronized String getNPCName(int nid) throws IOException {
        if (npcNames == null) {
            Map<String, String> loaded = new HashMap<>();
            MapleData root = MapleDataProviderFactory.getImage("String.wz", "Npc.img");
            for (MapleData npc : root.getChildren()) {
                loaded.put(npc.getName(), MapleDataTool.getValueText(npc, "name", "NPC"));
            }
            npcNames = loaded;
        }
        return npcNames.getOrDefault(Integer.toString(nid), "NPC");
    }

    /**
     * The talk lines of an NPC from String.wz/Npc.img (d0, d1, ... in order), empty when it has none. The
     * other keys are speech balloons (s, n, ...) or function labels.
     */
    public static synchronized java.util.List<String> getNPCDialogue(int nid) throws IOException {
        if (npcDialogue == null) {
            Map<String, java.util.List<String>> loaded = new HashMap<>();
            MapleData root = MapleDataProviderFactory.getImage("String.wz", "Npc.img");
            for (MapleData npc : root.getChildren()) {
                java.util.TreeMap<Integer, String> lines = new java.util.TreeMap<>();
                for (MapleData line : npc.getChildren()) {
                    if (line.getName().matches("d[0-9]{1,3}")) {
                        String text = MapleDataTool.valueText(line).trim();
                        if (!text.isEmpty()) {
                            lines.put(Integer.parseInt(line.getName().substring(1)), text);
                        }
                    }
                }
                if (!lines.isEmpty()) {
                    loaded.put(npc.getName(), java.util.Collections.unmodifiableList(new java.util.ArrayList<>(lines.values())));
                }
            }
            npcDialogue = loaded;
        }
        return npcDialogue.getOrDefault(Integer.toString(nid), java.util.Collections.<String>emptyList());
    }

    /**
     * Ordinary monster template (maxHP, maxMP, EXP, initial action). Unsupported or unreadable monsters
     * are cached with maxHp 0, so callers treat them as absent.
     */
    public static MapleMonsterStats getMonsterStats(int mid) {
        return monsterStats.computeIfAbsent(mid, MapleLifeFactory::readMonsterStats);
    }

    /** The stats of a monster of the supported ordinary CMob family, or null; shared with the packet encoder. */
    public static MapleMonsterStats getSupportedMonsterStats(int mid) {
        MapleMonsterStats stats = getMonsterStats(mid);
        return stats.maxHp > 0 ? stats : null;
    }

    private static MapleData mobImage(int id) throws IOException {
        return MapleDataProviderFactory.getImage("Mob.wz", String.format(Locale.ROOT, "%07d.img", id));
    }

    private static MapleMonsterStats readMonsterStats(int id) {
        try {
            if (id < 1 || id >= 1000000) throw new IOException("Unsupported template family");
            MapleData root = mobImage(id), info = MapleDataTool.child(root, "info");
            if (info == null) throw new IOException("Missing info");
            if (MapleDataTool.getValueInt(info, "skeleton", 0) != 0 || MapleDataTool.getValueInt(info, "targetFromSvr", 0) != 0
                    || MapleDataTool.child(info, "patrol") != null || MapleDataTool.child(root, "patrol") != null)
                throw new IOException("Unsupported skeleton/server-target/patrol metadata");
            long hp = Long.parseLong(MapleDataTool.getValueText(info, "maxHP", ""));
            long mp = Long.parseLong(MapleDataTool.getValueText(info, "maxMP", "0"));
            long exp = Long.parseLong(MapleDataTool.getValueText(info, "exp", "0"));
            if (hp <= 0 || mp < 0 || exp < 0) throw new IOException("Invalid maxHP/maxMP/exp");
            return new MapleMonsterStats(id, MapleDataTool.getValueInt(info, "level", 0), hp, mp, exp, initialAction(id, root, info),
                    MapleDataTool.getValueInt(info, "boss", 0) != 0, MapleDataTool.getValueText(info, "elemAttr", ""),
                    MapleDataTool.getValueInt(info, "PADamage", 0), MapleDataTool.getValueInt(info, "PDDamage", 0),
                    MapleDataTool.getValueInt(info, "damagedByMob", 0) > 0);
        } catch (IOException | NumberFormatException unavailable) {
            LOG.warning("Mob " + id + " not loaded: " + unavailable.getMessage());
            return new MapleMonsterStats(id, 0, 0, 0, 0, 4, false, "", 0, 0, false);
        }
    }

    private static int initialAction(int id, MapleData root, MapleData info) throws IOException {
        // Native template loading uses animation availability, not flySpeed.
        Set<Integer> visited = new HashSet<>();
        visited.add(id);
        MapleData visual = root;
        while (true) {
            MapleData visualInfo = MapleDataTool.child(visual, "info");
            if (visualInfo == null) throw new IOException("Missing linked mob info");
            String link = MapleDataTool.getValueText(visualInfo, "link", "");
            if (link.isEmpty()) break;
            int linked = Integer.parseInt(link);
            if (linked < 0 || linked > 9999999 || !visited.add(linked))
                throw new IOException("Invalid or cyclic mob animation link: " + link);
            visual = mobImage(linked);
        }
        int type = MapleDataTool.getValueInt(info, "moveAbility", 0);
        if (type == 0) {
            if (MapleDataTool.child(visual, "fly") != null) type = 3;
            else if (MapleDataTool.child(visual, "move") != null)
                type = MapleDataTool.child(visual, "jump") != null ? 2 : 1;
        }
        if (MapleDataTool.getValueInt(info, "forward", 0) != 0) type = 5;
        int escort = MapleDataTool.getValueInt(info, "escort", 0);
        if (escort == 1) type = 4;
        else if (escort == 2) type = 1;
        if (type < 0 || type > 11) throw new IOException("Unsupported mob moveAbility: " + type);
        // Explicit action avoids the client's default-action callback before vector initialization.
        return type == 3 ? 12 : 4;
    }
}
