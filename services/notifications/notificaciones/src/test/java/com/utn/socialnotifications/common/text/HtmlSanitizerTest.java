package com.utn.socialnotifications.common.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class HtmlSanitizerTest {

    private final HtmlSanitizer sanitizer = new HtmlSanitizer();

    @Test
    void keepsPlainTextIntact() {
        assertEquals("Recuerden subir el informe en PDF",
                sanitizer.stripToPlainText("Recuerden subir el informe en PDF"));
    }

    @Test
    void stripsTagButKeepsInnerText() {
        assertEquals("Importante", sanitizer.stripToPlainText("<b>Importante</b>"));
    }

    @Test
    void removesScriptTagAndItsContent() {
        assertEquals("", sanitizer.stripToPlainText("<script>alert(1)</script>"));
    }

    @Test
    void removesImgTagWithOnErrorAttributeKeepingSiblingText() {
        assertEquals("Texto", sanitizer.stripToPlainText("<img src=\"x\" onerror=\"alert(1)\">Texto"));
    }

    @Test
    void returnsNullForNullInput() {
        assertNull(sanitizer.stripToPlainText(null));
    }

    @Test
    void keepsAmpersandsAndSymbolsDecodedInsteadOfHtmlEntities() {
        assertEquals("TP & Algoritmos: \"arboles\" + O(n) = user@x",
                sanitizer.stripToPlainText("TP & Algoritmos: \"arboles\" + O(n) = user@x"));
    }

    @Test
    void stripsTagRevealedByDecodingHtmlEntities() {
        assertEquals("Texto", sanitizer.stripToPlainText("&lt;img src=x onerror=alert(1)&gt;Texto"));
    }

    @Test
    void stripsScriptTagRevealedByDoubleDecodingNestedEntities() {
        String doubleEncoded = "&amp;lt;script&amp;gt;alert(1)&amp;lt;/script&amp;gt;";

        String result = sanitizer.stripToPlainText(doubleEncoded);

        assertFalse(result.contains("<script"));
    }

    @Test
    void keeps_pathological_multi_encoded_input_safe_after_max_passes() {
        String encoded = "&amp;amp;amp;amp;amp;amp;lt;b&amp;amp;amp;amp;amp;amp;gt;x";

        String result = sanitizer.stripToPlainText(encoded);

        assertFalse(result.contains("<"));
    }
}
