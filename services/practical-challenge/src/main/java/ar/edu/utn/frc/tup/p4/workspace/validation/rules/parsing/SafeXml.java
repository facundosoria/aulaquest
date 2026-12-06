package ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

/**
 * Parses a descriptor as XML without ever resolving anything. A DOCTYPE is refused outright, so no entity, internal
 * or external, can be declared, expanded or fetched: a descriptor with an XXE payload is rejected before anything is
 * read from disk or from the network. The caller bounds the size of the text.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public final class SafeXml {

    /** Parser feature that refuses any DOCTYPE. */
    private static final String DISALLOW_DOCTYPE = "http://apache.org/xml/features/disallow-doctype-decl";

    /** Parser feature for external general entities. */
    private static final String EXTERNAL_GENERAL = "http://xml.org/sax/features/external-general-entities";

    /** Parser feature for external parameter entities. */
    private static final String EXTERNAL_PARAMETER = "http://xml.org/sax/features/external-parameter-entities";

    /** Parser feature for external DTDs. */
    private static final String LOAD_EXTERNAL_DTD = "http://apache.org/xml/features/nonvalidating/load-external-dtd";

    private SafeXml() {
    }

    /**
     * Parses the text.
     * @param text the XML text
     * @return the document
     * @throws DescriptorRejectedException when the text is not well formed XML or declares a DOCTYPE
     */
    public static Document parse(String text) {
        try {
            DocumentBuilder builder = factory().newDocumentBuilder();
            builder.setEntityResolver((publicId, systemId) -> {
                throw new DescriptorRejectedException("An external entity was requested");
            });
            return builder.parse(new InputSource(new StringReader(text)));
        } catch (ParserConfigurationException | java.io.IOException | org.xml.sax.SAXException failure) {
            throw new DescriptorRejectedException("The XML is not well formed or declares a DOCTYPE");
        }
    }

    /**
     * Collects the elements with a local name, wherever they are.
     * @param document the document
     * @param localName the local name, namespaces ignored
     * @return the elements in document order
     */
    public static List<Element> elements(Document document, String localName) {
        List<Element> found = new ArrayList<>();
        NodeList all = document.getElementsByTagName("*");
        for (int index = 0; index < all.getLength(); index++) {
            Node node = all.item(index);
            if (node instanceof Element element && localName.equals(localNameOf(element))) {
                found.add(element);
            }
        }
        return found;
    }

    /**
     * Returns the local name of an element.
     * @param element the element
     * @return its name without prefix
     */
    public static String localNameOf(Element element) {
        String name = element.getLocalName() == null ? element.getTagName() : element.getLocalName();
        int colon = name.indexOf(':');
        return colon < 0 ? name : name.substring(colon + 1);
    }

    private static DocumentBuilderFactory factory() throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature(DISALLOW_DOCTYPE, true);
        factory.setFeature(EXTERNAL_GENERAL, false);
        factory.setFeature(EXTERNAL_PARAMETER, false);
        factory.setFeature(LOAD_EXTERNAL_DTD, false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        factory.setNamespaceAware(true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory;
    }
}
