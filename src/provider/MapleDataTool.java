/*
	This file is part of the OdinMS Maple Story Server
    Copyright (C) 2008 Patrick Huy <patrick.huy@frz.cc>
		       Matthias Butz <matze@odinms.de>
		       Jan Christian Meyer <vimes@odinms.de>

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as
    published by the Free Software Foundation version 3 as published by
    the Free Software Foundation. You may not use, modify or distribute
    this program under any other version of the GNU Affero General Public
    License.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
package provider;

import java.awt.Point;
import java.awt.image.BufferedImage;
import provider.wz.MapleDataType;

public class MapleDataTool {

    /**
     * NagaClassic: the value text exactly as the WZ importer wrote it (its "value" attribute); "" for nodes
     * without a value (imgdir, vector, canvas, ...). Numbers round-trip: the importer wrote them with
     * Integer/Long/Float/Double.toString.
     */
    public static String valueText(MapleData node) {
        Object value = node.getData();
        if (value instanceof String || value instanceof Number) {
            return value.toString();
        }
        return "";
    }

    /** Value text of the direct child with this name, or fallback when there is no such child. */
    public static String getValueText(MapleData parent, String name, String fallback) {
        MapleData child = child(parent, name);
        return child == null ? fallback : valueText(child);
    }

    /** Integer.parseInt of getValueText, like the former ClassicXml.number. */
    public static int getValueInt(MapleData parent, String name, int fallback) {
        return Integer.parseInt(getValueText(parent, name, String.valueOf(fallback)));
    }

    /**
     * NagaClassic: follows a uol node (a path relative to the node's parent, "../" allowed) to its target;
     * other nodes are returned as they are. null when a target is missing or the links form a cycle
     * (more than 16 links).
     */
    public static MapleData resolveUol(MapleData node) {
        for (int links = 0; node != null && node.getType() == MapleDataType.UOL; links++) {
            if (links == 16 || !(node.getParent() instanceof MapleData)) {
                return null;
            }
            node = ((MapleData) node.getParent()).getChildByPath(String.valueOf(node.getData()));
        }
        return node;
    }

    /** The first direct child with this name (no path splitting), or null. */
    public static MapleData child(MapleData parent, String name) {
        if (parent == null) {
            return null;
        }
        for (MapleData child : parent.getChildren()) {
            if (name.equals(child.getName())) {
                return child;
            }
        }
        return null;
    }

    public static String getString(MapleData data) {
        return ((String) data.getData());
    }

    public static String getString(MapleData data, String def) {
        if (data == null || data.getData() == null) {
            return def;
        } else {
            return ((String) data.getData());
        }
    }

    public static String getString(String path, MapleData data) {
        return getString(data.getChildByPath(path));
    }

    public static String getString(String path, MapleData data, String def) {
        return getString(data.getChildByPath(path), def);
    }

    public static double getDouble(MapleData data) {
        return ((Double) data.getData()).doubleValue();
    }

    public static float getFloat(MapleData data) {
        return ((Float) data.getData()).floatValue();
    }

    public static int getInt(MapleData data) {
        if (data == null || data.getData() == null) {
            return 0;
        }
        return exactInt(data);
    }

    public static int getInt(String path, MapleData data) {
        return getInt(data.getChildByPath(path));
    }

    public static int getIntConvert(MapleData data) {
        if (data.getType() == MapleDataType.STRING) {
            return Integer.parseInt(getString(data));
        } else {
            return getInt(data);
        }
    }

    public static int getIntConvert(String path, MapleData data) {
        MapleData d = data.getChildByPath(path);
        if (d.getType() == MapleDataType.STRING) {
            return Integer.parseInt(getString(d));
        } else {
            return getInt(d);
        }
    }

    public static int getInt(MapleData data, int def) {
        if (data == null || data.getData() == null) {
            return def;
        } else if (data.getType() == MapleDataType.STRING) {
            return Integer.parseInt(getString(data));
        } else {
            return exactInt(data);
        }
    }

    public static int getInt(String path, MapleData data, int def) {
        return getInt(data.getChildByPath(path), def);
    }

    public static int getIntConvert(String path, MapleData data, int def) {
        MapleData d = data.getChildByPath(path);
        if (d == null) {
            return def;
        }
        if (d.getType() == MapleDataType.STRING) {
            try {
                return Integer.parseInt(getString(d));
            } catch (NumberFormatException nfe) {
                return def;
            }
        } else {
            return getInt(d, def);
        }
    }

    /**
     * Read an integral XML/WZ value without routing through floating point.
     */
    private static long integralValue(MapleData data) {
        Object value = data.getData();
        if (value instanceof Long || value instanceof Integer || value instanceof Short || value instanceof Byte) {
            return ((Number) value).longValue();
        }
        throw new ClassCastException("Expected integral property '" + data.getName() + "', got " + data.getType());
    }

    private static int exactInt(MapleData data) {
        long value = integralValue(data);
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new ArithmeticException("Property '" + data.getName() + "' is outside signed 32-bit range: " + value);
        }
        return (int) value;
    }

    public static long getLong(MapleData data) {
        if (data == null || data.getData() == null) {
            return 0L;
        }
        return integralValue(data);
    }

    public static long getLong(String path, MapleData data) {
        return getLong(data.getChildByPath(path));
    }

    public static long getLong(MapleData data, long def) {
        if (data == null || data.getData() == null) {
            return def;
        } else if (data.getType() == MapleDataType.STRING) {
            return Long.parseLong(getString(data));
        }
        return integralValue(data);
    }

    public static long getLong(String path, MapleData data, long def) {
        return getLong(data.getChildByPath(path), def);
    }

    public static long getLongConvert(MapleData data) {
        if (data != null && data.getType() == MapleDataType.STRING) {
            return Long.parseLong(getString(data));
        }
        return getLong(data);
    }

    public static long getLongConvert(String path, MapleData data) {
        return getLongConvert(data.getChildByPath(path));
    }

    /**
     * Mirrors getIntConvert: malformed numeric strings may use the explicit default.
     */
    public static long getLongConvert(String path, MapleData data, long def) {
        MapleData child = data.getChildByPath(path);
        if (child == null) {
            return def;
        }
        if (child.getType() == MapleDataType.STRING) {
            try {
                return Long.parseLong(getString(child));
            } catch (NumberFormatException e) {
                return def;
            }
        }
        return getLong(child, def);
    }

    public static BufferedImage getImage(MapleData data) {
        return ((MapleCanvas) data.getData()).getImage();
    }

    public static Point getPoint(MapleData data) {
        return ((Point) data.getData());
    }

    public static Point getPoint(String path, MapleData data) {
        return getPoint(data.getChildByPath(path));
    }

    public static Point getPoint(String path, MapleData data, Point def) {
        final MapleData pointData = data.getChildByPath(path);
        if (pointData == null) {
            return def;
        }
        return getPoint(pointData);
    }

    public static String getFullDataPath(MapleData data) {
        String path = "";
        MapleDataEntity myData = data;
        while (myData != null) {
            path = myData.getName() + "/" + path;
            myData = myData.getParent();
        }
        return path.substring(0, path.length() - 1);
    }
}
