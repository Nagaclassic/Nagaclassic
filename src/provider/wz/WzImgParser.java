// Credits: NagasakiGG
package provider.wz;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared binary WZ IMG property parser driving both in-memory {@link WzMapleData} and DOM {@link WzProperties}.
 */
final class WzImgParser {

    static final int MAX_NODES = 2_000_000;

    interface Sink<N> {

        N createImgDir(String name, N parent) throws IOException;

        N createNull(String name, N parent) throws IOException;

        N createShort(String name, short value, N parent) throws IOException;

        N createInt(String name, int value, N parent) throws IOException;

        N createLong(String name, long value, N parent) throws IOException;

        N createFloat(String name, float value, boolean zero, N parent) throws IOException;

        N createDouble(String name, double value, N parent) throws IOException;

        N createString(String name, String value, N parent) throws IOException;

        N createVector(String name, int x, int y, N parent) throws IOException;

        N createConvex(String name, N parent) throws IOException;

        N createUol(String name, String target, N parent) throws IOException;

        N createCanvas(String name, N parent) throws IOException;

        void finishCanvas(N canvas, int width, int height);

        N createSound(String name, int length, int duration, N parent) throws IOException;

        void finishChildren(N parent, List<N> children);
    }

    private final WzInput input;
    private final int imageStart;
    int nodes;
    int omittedMedia;

    private WzImgParser(WzInput input, int imageStart) {
        this.input = input;
        this.imageStart = imageStart;
    }

    static <N> WzImgParser create(byte[] bytes, int offset, int size) {
        return new WzImgParser(new WzInput(bytes, offset, offset, offset + size), offset);
    }

    <N> N parse(String rootName, Sink<N> typedSink) throws IOException {
        if (!input.stringBlock(imageStart).equals("Property") || input.u16() != 0) {
            throw new IOException("Unsupported IMG header");
        }
        N root = countNode(typedSink.createImgDir(rootName, null));
        readProperties(root, 0, typedSink);
        return root;
    }

    private <N> N countNode(N created) throws IOException {
        if (++nodes > MAX_NODES) {
            throw new IOException("WZ IMG property count limit");
        }
        return created;
    }

    private <N> void readProperties(N parent, int depth, Sink<N> typedSink) throws IOException {
        if (depth > WzInput.MAX_DEPTH) {
            throw new IOException("WZ property depth limit");
        }
        int count = input.count();
        List<N> children = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            String name = input.stringBlock(imageStart);
            int type = input.u8();
            N child;
            switch (type) {
                case 0:
                    child = typedSink.createNull(name, parent);
                    break;
                case 2:
                case 11:
                    child = typedSink.createShort(name, (short) input.i16(), parent);
                    break;
                case 3:
                case 19:
                    child = typedSink.createInt(name, input.compact(), parent);
                    break;
                case 20:
                    child = typedSink.createLong(name, input.compactLong(), parent);
                    break;
                case 4:
                    int subtype = input.u8();
                    if (subtype != 0 && subtype != 128) {
                        throw new IOException("Unknown WZ float subtype");
                    }
                    boolean zero = subtype == 0;
                    child = typedSink.createFloat(name, zero ? 0.0f : Float.intBitsToFloat(input.i32()), zero, parent);
                    break;
                case 5:
                    child = typedSink.createDouble(name, Double.longBitsToDouble(input.i64()), parent);
                    break;
                case 8:
                    child = typedSink.createString(name, input.stringBlock(imageStart), parent);
                    break;
                case 9:
                    long size = input.u32();
                    long end = input.position + size;
                    if (end > input.upper) {
                        throw new IOException("WZ extended property exceeds IMG bounds");
                    }
                    int oldUpper = input.upper;
                    input.upper = (int) end;
                    child = readExtended(name, parent, depth + 1, typedSink);
                    input.position = (int) end;
                    input.upper = oldUpper;
                    children.add(child);
                    continue;
                default:
                    throw new IOException("Unsupported WZ property type: " + type);
            }
            children.add(countNode(child));
        }
        typedSink.finishChildren(parent, children);
    }

    private <N> N readExtended(String name, N parent, int depth, Sink<N> typedSink) throws IOException {
        if (depth > WzInput.MAX_DEPTH) {
            throw new IOException("WZ extended property depth limit");
        }
        String type = input.stringBlock(imageStart);
        switch (type) {
            case "Property":
                input.skip(2);
                N imgDir = countNode(typedSink.createImgDir(name, parent));
                readProperties(imgDir, depth, typedSink);
                return imgDir;
            case "Shape2D#Vector2D":
                return countNode(typedSink.createVector(name, input.compact(), input.compact(), parent));
            case "Shape2D#Convex2D":
                N convex = countNode(typedSink.createConvex(name, parent));
                int count = input.count();
                List<N> points = new ArrayList<>(count);
                for (int index = 0; index < count; index++) {
                    points.add(readExtended(Integer.toString(index), convex, depth + 1, typedSink));
                }
                typedSink.finishChildren(convex, points);
                return convex;
            case "UOL":
                input.skip(1);
                return countNode(typedSink.createUol(name, input.stringBlock(imageStart), parent));
            case "Canvas":
                input.skip(1);
                int linked = input.u8();
                if (linked != 0 && linked != 1) {
                    throw new IOException("Invalid WZ Canvas child flag");
                }
                N canvas = countNode(typedSink.createCanvas(name, parent));
                if (linked == 1) {
                    input.skip(2);
                    readProperties(canvas, depth, typedSink);
                }
                typedSink.finishCanvas(canvas, input.compact(), input.compact());
                omittedMedia++;
                return canvas;
            case "Sound_DX8":
                input.skip(1);
                N sound = countNode(typedSink.createSound(name, input.compact(), input.compact(), parent));
                omittedMedia++;
                return sound;
            default:
                throw new IOException("Unsupported WZ extended property: " + type);
        }
    }
}
