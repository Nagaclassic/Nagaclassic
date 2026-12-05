// Credits: NagasakiGG
package provider.wz;

import java.io.IOException;
import java.io.InputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.stream.XMLInputFactory;
import org.w3c.dom.Document;
import org.xml.sax.SAXException;

/**
 * Shared XXE-hardened XML DOM and StAX parser helpers.
 */
public final class XmlSecurity {

    private XmlSecurity() {
    }

    public static DocumentBuilderFactory newDocumentBuilderFactory(boolean disableDeferredExpansion) throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        if (disableDeferredExpansion) {
            factory.setFeature("http://apache.org/xml/features/dom/defer-node-expansion", false);
        }
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        return factory;
    }

    public static Document parseDocument(InputStream input, boolean disableDeferredExpansion) throws IOException {
        try {
            return newDocumentBuilderFactory(disableDeferredExpansion).newDocumentBuilder().parse(input);
        } catch (ParserConfigurationException | SAXException malformed) {
            throw new IOException("Invalid Classic XML metadata", malformed);
        }
    }

    public static XMLInputFactory newXmlInputFactory() {
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        return factory;
    }
}
