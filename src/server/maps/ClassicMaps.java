package server.maps;

import static provider.MapleDataTool.child;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import provider.MapleData;
import provider.MapleDataTool;
import provider.wz.MapleDataType;
import provider.MapleDataProviderFactory;

/**
 * Actual exported Classic map metadata; no implicit legacy ID conversion.
 */
public final class ClassicMaps {

    /** Map.wz value for "no map": no portal target, no return map; also the highest map ID. */
    public static final int NO_MAP = 999999999;

    private static final Map<Long, MapData> CACHE = new ConcurrentHashMap<Long, MapData>();

    private ClassicMaps() {
    }

    public static final class Portal {

        public final int index, type, x, y;
        public final long targetMap;
        public final String name, targetName, script;

        Portal(MapleData e) {
            index = Integer.parseInt(e.getName());
            type = MapleDataTool.getValueInt(e, "pt", 0);
            x = MapleDataTool.getValueInt(e, "x", 0);
            y = MapleDataTool.getValueInt(e, "y", 0);
            targetMap = MapleDataTool.getValueInt(e, "tm", NO_MAP) & 0xffffffffL;
            name = MapleDataTool.getValueText(e, "pn", "");
            targetName = MapleDataTool.getValueText(e, "tn", "");
            script = MapleDataTool.getValueText(e, "script", "");
        }
    }

    public static final class Npc {

        public final int template, x, y, cy, fh, rx0, rx1, direction;

        Npc(MapleData e) {
            template = Integer.parseInt(MapleDataTool.getValueText(e, "id", "0"));
            x = MapleDataTool.getValueInt(e, "x", 0);
            y = MapleDataTool.getValueInt(e, "y", 0);
            cy = MapleDataTool.getValueInt(e, "cy", y);
            fh = MapleDataTool.getValueInt(e, "fh", 0);
            rx0 = MapleDataTool.getValueInt(e, "rx0", x);
            rx1 = MapleDataTool.getValueInt(e, "rx1", x);
            direction = MapleDataTool.getValueInt(e, "f", 0);
        }
    }

    public static final class Mob {

        public final int template, x, y, foothold, direction, mobTime;

        public Mob(int template, int x, int y, int foothold, int direction, int mobTime) {
            this.template = template;
            this.x = x;
            this.y = y;
            this.foothold = foothold;
            this.direction = direction;
            this.mobTime = mobTime;
        }

        Mob(MapleData life) {
            template = MapleDataTool.getValueInt(life, "id", 0);
            x = MapleDataTool.getValueInt(life, "x", 0);
            y = MapleDataTool.getValueInt(life, "cy", MapleDataTool.getValueInt(life, "y", 0));
            foothold = MapleDataTool.getValueInt(life, "fh", 0);
            direction = MapleDataTool.getValueInt(life, "f", 0);
            mobTime = MapleDataTool.getValueInt(life, "mobTime", 0);
        }
    }

    public static final class Reactor {

        public final int id, x, y, reactorTime;
        public final boolean facesLeft;
        public final String name;

        Reactor(MapleData node) {
            id = MapleDataTool.getValueInt(node, "id", 0);
            x = MapleDataTool.getValueInt(node, "x", 0);
            y = MapleDataTool.getValueInt(node, "y", 0);
            facesLeft = MapleDataTool.getValueInt(node, "f", 0) != 0;
            reactorTime = MapleDataTool.getValueInt(node, "reactorTime", -1);
            name = MapleDataTool.getValueText(node, "name", "");
        }
    }

    public static final class MapData {

        public final long id;
        public final boolean syncEffects;
        public final int createMobInterval;
        /** Map.wz info/returnMap (MoopleDEV getReturnMapId); the map itself when absent or 999999999. */
        public final long returnMap;
        /** Map.wz info/forcedReturn (MoopleDEV getForcedReturnId): where a character who left here logs in again; the map itself without one. */
        public final long forcedReturn;
        public final List<Portal> portals;
        public final List<Npc> npcs;
        public final List<Mob> mobs;
        public final List<Reactor> reactors;

        MapData(long id, MapleData root) {
            this.id = id;
            MapleData info = child(root, "info");
            syncEffects = info != null && MapleDataTool.getValueInt(info, "syncEffectObjectOnEnter", 0) != 0;
            createMobInterval = info == null ? 0 : MapleDataTool.getValueInt(info, "createMobInterval", 0);
            long back = info == null ? NO_MAP : MapleDataTool.getValueInt(info, "returnMap", NO_MAP);
            returnMap = back == NO_MAP ? id : back;
            long forced = info == null ? NO_MAP : MapleDataTool.getValueInt(info, "forcedReturn", NO_MAP);
            forcedReturn = forced == NO_MAP ? id : forced;
            List<Portal> ps = new ArrayList<Portal>();
            MapleData p = child(root, "portal");
            if (p != null) {
                for (MapleData e : p.getChildren()) {
                    if (e.getType() == MapleDataType.PROPERTY)
                        ps.add(new Portal(e));
                }
            }
            List<Npc> ns = new ArrayList<>();
            List<Mob> ms = new ArrayList<>();
            MapleData life = child(root, "life");
            if (life != null) {
                for (MapleData e : life.getChildren()) {
                    String type = MapleDataTool.getValueText(e, "type", "");
                    if (type.equals("n"))
                        ns.add(new Npc(e));
                    else if (type.equals("m") && MapleDataTool.getValueInt(e, "hide", 0) == 0)
                        ms.add(new Mob(e));
                }
            }
            List<Reactor> rs = new ArrayList<>();
            MapleData reactorNode = child(root, "reactor");
            if (reactorNode != null) {
                for (MapleData e : reactorNode.getChildren()) {
                    if (e.getType() == MapleDataType.PROPERTY) {
                        Reactor r = new Reactor(e);
                        if (r.id > 0) {
                            rs.add(r);
                        }
                    }
                }
            }
            portals = Collections.unmodifiableList(ps);
            npcs = Collections.unmodifiableList(ns);
            mobs = Collections.unmodifiableList(ms);
            reactors = Collections.unmodifiableList(rs);
        }

        public Portal portal(int index) throws IOException {
            for (Portal p : portals) {
                if (p.index == index) {
                    return p;
                }
            }
            throw new IOException("Map spawn portal is absent");
        }

        /** Where a character returning to this map arrives: beside the job instructor (job00, only in the maps of the 2nd job tests), else portal 0. */
        public int returnPortal() {
            for (Portal p : portals) {
                if (p.name.equals("job00")) {
                    return p.index;
                }
            }
            return 0;
        }

        public Portal named(String name) throws IOException {
            for (Portal p : portals) {
                if (p.name.equals(name)) {
                    return p;
                }
            }
            throw new IOException("Map portal name is absent");
        }
    }

    public static MapData load(long id) throws IOException {
        if (id < 0 || id > 0xffffffffL) {
            throw new IOException("Map ID outside native range");
        }
        MapData cached = CACHE.get(id);
        if (cached != null) {
            return cached;
        }
        String image = "Map/Map" + (id / 100000000L) + "/" + String.format(Locale.ROOT, "%09d.img", id);
        MapData map;
        try {
            map = new MapData(id, MapleDataProviderFactory.getImage("Map.wz", image));
        } catch (NumberFormatException malformed) {
            throw new IOException("Invalid Classic map metadata", malformed);
        }
        if (map.portals.isEmpty()) {
            throw new IOException("Map has no portal metadata");
        }
        CACHE.put(id, map);
        return map;
    }
}
