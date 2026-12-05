// Credits: NagasakiGG
package provider.wz;

import java.awt.Point;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import provider.MapleCanvas;
import provider.MapleData;
import provider.MapleDataEntity;
import provider.MapleDataTool;

/**
 * In-memory MapleData tree parsed directly from decrypted WZ IMG bytes without writing XML files.
 */
public final class WzMapleData implements MapleData {

    private final String name;
    private final MapleDataType type;
    private Object value;
    private final MapleDataEntity parent;
    private List<MapleData> children = Collections.emptyList();
    private Map<String, MapleData> childIndex;

    private WzMapleData(String name, MapleDataType type, Object value, MapleDataEntity parent) {
        this.name = name;
        this.type = type;
        this.value = value;
        this.parent = parent;
    }

    /** Parses one WZ IMG payload (decrypted if sourced from an .ms pack) with root name {@code name}. */
    public static WzMapleData parse(String name, byte[] bytes) throws IOException {
        return WzImgParser.create(bytes, 0, bytes.length).parse(name, TreeSink.INSTANCE);
    }

    private void setChildren(List<MapleData> items) {
        if (items.isEmpty()) {
            this.children = Collections.emptyList();
            return;
        }
        this.children = Collections.unmodifiableList(items);
        if (items.size() > 4) {
            Map<String, MapleData> index = new HashMap<>(items.size() * 2);
            for (MapleData item : items) {
                index.putIfAbsent(item.getName(), item);
            }
            this.childIndex = index;
        }
    }

    private MapleData directChild(String childName) {
        if (childIndex != null) {
            return childIndex.get(childName);
        }
        for (MapleData child : children) {
            if (childName.equals(child.getName())) {
                return child;
            }
        }
        return null;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public MapleDataType getType() {
        return type;
    }

    @Override
    public List<MapleData> getChildren() {
        return children;
    }

    @Override
    public MapleData getChildByPath(String path) {
        if (path == null || path.isEmpty()) {
            return this;
        }
        MapleData current = this;
        int start = 0;
        int length = path.length();
        while (start <= length) {
            int slash = path.indexOf('/', start);
            String segment = slash < 0 ? path.substring(start) : path.substring(start, slash);
            if ("..".equals(segment)) {
                MapleDataEntity up = current.getParent();
                if (!(up instanceof MapleData)) {
                    return null;
                }
                current = (MapleData) up;
            } else if (!segment.isEmpty()) {
                current = current instanceof WzMapleData
                        ? ((WzMapleData) current).directChild(segment)
                        : MapleDataTool.child(current, segment);
                if (current == null) {
                    return null;
                }
            }
            if (slash < 0) {
                break;
            }
            start = slash + 1;
        }
        return current;
    }

    @Override
    public Object getData() {
        return value;
    }

    @Override
    public MapleDataEntity getParent() {
        return parent;
    }

    @Override
    public Iterator<MapleData> iterator() {
        return children.iterator();
    }

    private static final class UnsupportedCanvas implements MapleCanvas {

        private final int width;
        private final int height;

        UnsupportedCanvas(int width, int height) {
            this.width = width;
            this.height = height;
        }

        @Override
        public int getHeight() {
            return height;
        }

        @Override
        public int getWidth() {
            return width;
        }

        @Override
        public BufferedImage getImage() {
            throw new UnsupportedOperationException("Canvas image payloads are not loaded by the server");
        }
    }

    private enum TreeSink implements WzImgParser.Sink<WzMapleData> {
        INSTANCE;

        @Override
        public WzMapleData createImgDir(String name, WzMapleData parent) {
            return new WzMapleData(name, MapleDataType.PROPERTY, null, parent);
        }

        @Override
        public WzMapleData createNull(String name, WzMapleData parent) {
            return new WzMapleData(name, MapleDataType.IMG_0x00, null, parent);
        }

        @Override
        public WzMapleData createShort(String name, short value, WzMapleData parent) {
            return new WzMapleData(name, MapleDataType.SHORT, Short.valueOf(value), parent);
        }

        @Override
        public WzMapleData createInt(String name, int value, WzMapleData parent) {
            return new WzMapleData(name, MapleDataType.INT, Integer.valueOf(value), parent);
        }

        @Override
        public WzMapleData createLong(String name, long value, WzMapleData parent) {
            return new WzMapleData(name, MapleDataType.LONG, Long.valueOf(value), parent);
        }

        @Override
        public WzMapleData createFloat(String name, float value, boolean zero, WzMapleData parent) {
            return new WzMapleData(name, MapleDataType.FLOAT, Float.valueOf(value), parent);
        }

        @Override
        public WzMapleData createDouble(String name, double value, WzMapleData parent) {
            return new WzMapleData(name, MapleDataType.DOUBLE, Double.valueOf(value), parent);
        }

        @Override
        public WzMapleData createString(String name, String value, WzMapleData parent) {
            return new WzMapleData(name, MapleDataType.STRING, value, parent);
        }

        @Override
        public WzMapleData createVector(String name, int x, int y, WzMapleData parent) {
            return new WzMapleData(name, MapleDataType.VECTOR, new Point(x, y), parent);
        }

        @Override
        public WzMapleData createConvex(String name, WzMapleData parent) {
            return new WzMapleData(name, MapleDataType.CONVEX, null, parent);
        }

        @Override
        public WzMapleData createUol(String name, String target, WzMapleData parent) {
            return new WzMapleData(name, MapleDataType.UOL, target, parent);
        }

        @Override
        public WzMapleData createCanvas(String name, WzMapleData parent) {
            return new WzMapleData(name, MapleDataType.CANVAS, null, parent);
        }

        @Override
        public void finishCanvas(WzMapleData canvas, int width, int height) {
            canvas.value = new UnsupportedCanvas(width, height);
        }

        @Override
        public WzMapleData createSound(String name, int length, int duration, WzMapleData parent) {
            return new WzMapleData(name, MapleDataType.SOUND, null, parent);
        }

        @Override
        @SuppressWarnings("unchecked")
        public void finishChildren(WzMapleData parent, List<WzMapleData> children) {
            parent.setChildren((List<MapleData>) (List<?>) children);
        }
    }
}
