// Credits: NagasakiGG
package provider.wz;

import java.io.IOException;
import java.util.List;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * IMG properties exported in the XML dialect consumed by XMLWZFile (MapleDataProvider).
 */
final class WzProperties implements WzImgParser.Sink<Element> {

    private final WzImgParser parser;
    private final Document document;

    int nodes;
    int omittedMedia;

    WzProperties(byte[] bytes, WzArchive.Image image) throws IOException {
        this.parser = WzImgParser.create(bytes, image.offset, image.size);
        try {
            document = XmlSecurity.newDocumentBuilderFactory(false).newDocumentBuilder().newDocument();
        } catch (ParserConfigurationException failure) {
            throw new IOException("Cannot create WZ XML document", failure);
        }
    }

    Document read(String name) throws IOException {
        Element root = parser.parse(name, this);
        document.appendChild(root);
        nodes = parser.nodes;
        omittedMedia = parser.omittedMedia;
        return document;
    }

    private Element element(String tag, String name) throws IOException {
        Element element = document.createElement(tag);
        element.setAttribute("name", WzInput.xmlText(name));
        return element;
    }

    private Element value(String tag, String name, String value) throws IOException {
        Element element = element(tag, name);
        element.setAttribute("value", WzInput.xmlText(value));
        return element;
    }

    @Override
    public Element createImgDir(String name, Element parent) throws IOException {
        return element("imgdir", name);
    }

    @Override
    public Element createNull(String name, Element parent) throws IOException {
        return element("null", name);
    }

    @Override
    public Element createShort(String name, short value, Element parent) throws IOException {
        return value("short", name, Integer.toString(value));
    }

    @Override
    public Element createInt(String name, int value, Element parent) throws IOException {
        return value("int", name, Integer.toString(value));
    }

    @Override
    public Element createLong(String name, long value, Element parent) throws IOException {
        return value("long", name, Long.toString(value));
    }

    @Override
    public Element createFloat(String name, float value, boolean zero, Element parent) throws IOException {
        return value("float", name, zero ? "0" : Float.toString(value));
    }

    @Override
    public Element createDouble(String name, double value, Element parent) throws IOException {
        return value("double", name, Double.toString(value));
    }

    @Override
    public Element createString(String name, String value, Element parent) throws IOException {
        return value("string", name, value);
    }

    @Override
    public Element createVector(String name, int x, int y, Element parent) throws IOException {
        Element element = element("vector", name);
        element.setAttribute("x", Integer.toString(x));
        element.setAttribute("y", Integer.toString(y));
        return element;
    }

    @Override
    public Element createConvex(String name, Element parent) throws IOException {
        return element("convex", name);
    }

    @Override
    public Element createUol(String name, String target, Element parent) throws IOException {
        return value("uol", name, target);
    }

    @Override
    public Element createCanvas(String name, Element parent) throws IOException {
        return element("canvas", name);
    }

    @Override
    public void finishCanvas(Element canvas, int width, int height) {
        canvas.setAttribute("width", Integer.toString(width));
        canvas.setAttribute("height", Integer.toString(height));
        canvas.setAttribute("payloadExported", "false");
    }

    @Override
    public Element createSound(String name, int length, int duration, Element parent) throws IOException {
        Element element = element("sound", name);
        element.setAttribute("length", Integer.toString(length));
        element.setAttribute("duration", Integer.toString(duration));
        element.setAttribute("payloadExported", "false");
        return element;
    }

    @Override
    public void finishChildren(Element parent, List<Element> children) {
        for (Element child : children) {
            parent.appendChild(child);
        }
    }
}
