package ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing;

import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Hardened XML parsing of untrusted template descriptors. */
class SafeXmlTest {

    @Test
    void parsesAWellFormedDocument() {
        Document document = SafeXml.parse("<project><name>demo</name></project>");

        assertEquals("project", document.getDocumentElement().getTagName());
    }

    @Test
    void rejectsADoctypeThatDeclaresAnExternalEntity() {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><a>&x;</a>";

        DescriptorRejectedException rejected = assertThrows(DescriptorRejectedException.class,
                () -> SafeXml.parse(xxe));

        assertTrue(rejected.getMessage().contains("DOCTYPE"));
    }

    @Test
    void rejectsAnyDoctypeIncludingInternalEntityExpansion() {
        String laughs = "<!DOCTYPE l [<!ENTITY a \"aaaa\"><!ENTITY b \"&a;&a;&a;&a;\">]><l>&b;</l>";

        assertThrows(DescriptorRejectedException.class, () -> SafeXml.parse(laughs));
        assertThrows(DescriptorRejectedException.class, () -> SafeXml.parse("<!DOCTYPE a><a/>"));
    }

    @Test
    void rejectsXmlThatIsNotWellFormed() {
        assertThrows(DescriptorRejectedException.class, () -> SafeXml.parse("<a><b></a>"));
        assertThrows(DescriptorRejectedException.class, () -> SafeXml.parse(""));
    }

    @Test
    void findsElementsByLocalNameIgnoringNamespacePrefixesAndOtherNames() {
        Document document = SafeXml.parse("<project xmlns:m=\"urn:m\"><m:dependency id=\"1\"/>"
                + "<dependencies><dependency id=\"2\"/></dependencies><dependencyManagement/></project>");

        List<Element> found = SafeXml.elements(document, "dependency");

        assertEquals(List.of("1", "2"), found.stream().map(element -> element.getAttribute("id")).toList());
        assertEquals(List.of(), SafeXml.elements(document, "missing"));
        assertEquals(1, SafeXml.elements(document, "dependencies").size());
        assertEquals(1, SafeXml.elements(document, "project").size());
    }

    @Test
    void reportsTheLocalNameOfNamespacedAndPlainElements() {
        Document document = SafeXml.parse("<a xmlns:p=\"urn:p\"><p:b/><c/></a>");

        assertEquals("b", SafeXml.localNameOf(SafeXml.elements(document, "b").get(0)));
        assertEquals("c", SafeXml.localNameOf(SafeXml.elements(document, "c").get(0)));
    }

    @Test
    void fallsBackToTheTagNameWhenTheElementHasNoLocalName() throws Exception {
        Document level1 = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();

        assertEquals("b", SafeXml.localNameOf(level1.createElement("p:b")));
        assertEquals("plain", SafeXml.localNameOf(level1.createElement("plain")));
    }
}
