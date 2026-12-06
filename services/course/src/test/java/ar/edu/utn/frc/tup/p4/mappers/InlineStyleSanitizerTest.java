package ar.edu.utn.frc.tup.p4.mappers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InlineStyleSanitizerTest {

    @Test
    void nullAndBlankInputsReturnAppropriately() {
        assertEquals("", InlineStyleSanitizer.sanitize(null));
        assertEquals("", InlineStyleSanitizer.sanitize("   "));
        assertEquals("", InlineStyleSanitizer.sanitizeStyle(null));
        assertEquals("", InlineStyleSanitizer.sanitizeStyle("   "));
    }

    @Test
    void preservesWhitelistedProperties() {
        String input = "color:#fff;background-color:#123456;font-size:16px;font-weight:bold;"
                + "font-style:italic;font-family:sans-serif;text-align:center;text-decoration:underline;"
                + "line-height:1.5;letter-spacing:2px;width:100px;max-width:200px;"
                + "margin:10px;margin-top:5px;margin-bottom:5px;margin-left:0;margin-right:0;"
                + "padding:12px;padding-top:6px;padding-inline:4px;"
                + "border:1px solid black;border-radius:8px;border-top:2px dashed red";

        String sanitized = InlineStyleSanitizer.sanitizeStyle(input);
        assertEquals(input, sanitized);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "position:absolute",
            "position:fixed",
            "display:none",
            "display:flex",
            "float:left",
            "z-index:1000",
            "opacity:0.5",
            "top:10px",
            "cursor:pointer",
            "overflow:hidden"
    })
    void discardsNonWhitelistedProperties(String declaration) {
        assertEquals("", InlineStyleSanitizer.sanitizeStyle(declaration));
    }

    @Test
    void blocksBorderImagePropertiesAndExternalImageFunctions() {
        assertEquals("", InlineStyleSanitizer.sanitizeStyle("border-image-source:image-set(\"http://x\" 1x)"));
        assertEquals("", InlineStyleSanitizer.sanitizeStyle("border-image:url(a)"));
        assertEquals("", InlineStyleSanitizer.sanitizeStyle("border-image-slice:10"));
        assertEquals("", InlineStyleSanitizer.sanitizeStyle("background-color:image-set(\"http://x\" 1x)"));
        assertEquals("", InlineStyleSanitizer.sanitizeStyle("color:src(x)"));

        assertEquals("border:1px solid red", InlineStyleSanitizer.sanitizeStyle("border:1px solid red"));
        assertEquals("border-radius:4px", InlineStyleSanitizer.sanitizeStyle("border-radius:4px"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "background:url(http://evil.com/x.png)",
            "background-color:url('https://evil.com')",
            "color:url(javascript:alert(1))",
            "color:expression(alert(1))",
            "font-size:expression(document.cookie)",
            "width:@import url('style.css')",
            "color:javascript:alert(1)",
            "color:behavior:url(x.htc)",
            "font-family:-moz-binding:url(x.xml)",
            "color:red\\000020",
            "font-family:\\'Arial\\'",
            "background-color:image-set('img.png' 1x)",
            "background-color:image('img.png')",
            "color:src('font.woff')",
            "background-color:cross-fade(url(a), url(b), 50%)",
            "background-color:element(#my-canvas)",
            "background-color:paint(worklet)",
            "color:attr(data-color)"
    })
    void discardsDangerousValues(String declaration) {
        assertEquals("", InlineStyleSanitizer.sanitizeStyle(declaration));
    }

    @Test
    void removesStyleAttributeWhenAllDeclarationsAreDiscarded() {
        String html = "<p style=\"position:absolute;display:block\">Hello</p>";
        String sanitized = InlineStyleSanitizer.sanitize(html);
        assertEquals("<p>Hello</p>", sanitized);
    }

    @Test
    void handlesMalformedDeclarationsGracefully() {
        assertEquals("", InlineStyleSanitizer.sanitizeStyle("noColonHere;;;:;"));
        assertEquals("color:red", InlineStyleSanitizer.sanitizeStyle(";;;color:red;;;:invalid;"));
    }

    @Test
    void propertyAllowedCheck() {
        assertTrue(InlineStyleSanitizer.isPropertyAllowed("color"));
        assertTrue(InlineStyleSanitizer.isPropertyAllowed("background-color"));
        assertTrue(InlineStyleSanitizer.isPropertyAllowed("margin"));
        assertTrue(InlineStyleSanitizer.isPropertyAllowed("margin-top"));
        assertTrue(InlineStyleSanitizer.isPropertyAllowed("padding"));
        assertTrue(InlineStyleSanitizer.isPropertyAllowed("padding-bottom"));
        assertTrue(InlineStyleSanitizer.isPropertyAllowed("border"));
        assertTrue(InlineStyleSanitizer.isPropertyAllowed("border-radius"));
        assertTrue(InlineStyleSanitizer.isPropertyAllowed("width"));
        assertTrue(InlineStyleSanitizer.isPropertyAllowed("max-width"));

        assertFalse(InlineStyleSanitizer.isPropertyAllowed(""));
        assertFalse(InlineStyleSanitizer.isPropertyAllowed(null));
        assertFalse(InlineStyleSanitizer.isPropertyAllowed("border-image"));
        assertFalse(InlineStyleSanitizer.isPropertyAllowed("border-image-source"));
        assertFalse(InlineStyleSanitizer.isPropertyAllowed("border-image-slice"));
        assertFalse(InlineStyleSanitizer.isPropertyAllowed("background"));
        assertFalse(InlineStyleSanitizer.isPropertyAllowed("position"));
        assertFalse(InlineStyleSanitizer.isPropertyAllowed("display"));
        assertFalse(InlineStyleSanitizer.isPropertyAllowed("float"));
        assertFalse(InlineStyleSanitizer.isPropertyAllowed("z-index"));
    }

    @Test
    void valueAllowedCheck() {
        assertTrue(InlineStyleSanitizer.isValueAllowed("#ffffff"));
        assertTrue(InlineStyleSanitizer.isValueAllowed("12px"));
        assertTrue(InlineStyleSanitizer.isValueAllowed("1px solid #ccc"));
        assertTrue(InlineStyleSanitizer.isValueAllowed("sans-serif, Arial"));

        assertFalse(InlineStyleSanitizer.isValueAllowed(null));
        assertFalse(InlineStyleSanitizer.isValueAllowed(""));
        assertFalse(InlineStyleSanitizer.isValueAllowed("url(x)"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("URL(x)"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("url (x)"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("expression(x)"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("@import 'x'"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("javascript:x"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("behavior:x"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("-moz-binding:x"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("image-set('a' 1x)"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("image('a')"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("src('a')"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("cross-fade(a, b, 50%)"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("element(#x)"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("paint(x)"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("attr(data-x)"));
        assertFalse(InlineStyleSanitizer.isValueAllowed("val\\ue"));
    }
}
