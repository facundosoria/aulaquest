package com.utn.socialnotifications.notifications.templates.sanitizer;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemplateVariableSanitizerTest {

    private TemplateVariableSanitizer sanitizer;

    @BeforeEach
    void setUp() {
        sanitizer = new TemplateVariableSanitizer();
    }

    @Test
    @DisplayName("Should return null when input is null")
    void shouldReturnNullWhenInputIsNull() {
        assertNull(sanitizer.sanitize(null));
    }

    @Test
    @DisplayName("Should return empty string when input is empty")
    void shouldReturnEmptyWhenInputIsEmpty() {
        assertEquals("", sanitizer.sanitize(""));
    }

    @Test
    @DisplayName("Should not alter regular, clean text (BR-02)")
    void shouldNotAlterCleanText() {
        String input = "Hola Juan Perez, tenes un nuevo desafio en Algoritmos y Estructuras de Datos!";
        assertEquals(input, sanitizer.sanitize(input));
    }

    @Test
    @DisplayName("Escenario BDD 2: Should neutralize script tag injection")
    void shouldNeutralizeScriptTagInjection() {
        String input = "<script>alert('xss')</script>TP 1";
        String expected = "&lt;script&gt;alert(&#39;xss&#39;)&lt;/script&gt;TP 1";
        assertEquals(expected, sanitizer.sanitize(input));
    }

    @Test
    @DisplayName("Should neutralize inline event handlers (onerror, onload, onclick)")
    void shouldNeutralizeInlineEventHandlers() {
        String input = "<img src=\"x\" onerror=\"alert('hacked')\">";
        String expected = "&lt;img src=&quot;x&quot; onerror=&quot;alert(&#39;hacked&#39;)&quot;&gt;";
        assertEquals(expected, sanitizer.sanitize(input));
    }

    @Test
    @DisplayName("Should escape individual special characters (&, <, >, \", ')")
    void shouldEscapeSpecialCharacters() {
        assertEquals("&amp;", sanitizer.sanitize("&"));
        assertEquals("&lt;", sanitizer.sanitize("<"));
        assertEquals("&gt;", sanitizer.sanitize(">"));
        assertEquals("&quot;", sanitizer.sanitize("\""));
        assertEquals("&#39;", sanitizer.sanitize("'"));

        String text = "Tom & Jerry: 1 < 2 y 5 > 3 con 'comillas simples' y \"dobles\"";
        String expected = "Tom &amp; Jerry: 1 &lt; 2 y 5 &gt; 3 con &#39;comillas simples&#39; y &quot;dobles&quot;";
        assertEquals(expected, sanitizer.sanitize(text));
    }

    @Test
    @DisplayName("Should neutralize javascript: and vbscript: pseudoprotocols")
    void shouldNeutralizeDangerousPseudoprotocols() {
        assertEquals("javascript&#58;alert(1)", sanitizer.sanitize("javascript:alert(1)"));
        assertEquals("JAVASCRIPT&#58;void(0)", sanitizer.sanitize("JAVASCRIPT:void(0)"));
        assertEquals("vbscript&#58;msgbox(1)", sanitizer.sanitize("vbscript:msgbox(1)"));
        assertEquals("data:text/html&#58;&lt;h1&gt;test&lt;/h1&gt;", sanitizer.sanitize("data:text/html:<h1>test</h1>"));
    }

    @Test
    @DisplayName("Should preserve legitimate word 'javascript' when not used as a URL scheme")
    void shouldPreserveLegitimateWordJavascript() {
        String text = "Aprender javascript en el curso de UTN";
        assertEquals(text, sanitizer.sanitize(text));
    }

    @Test
    @DisplayName("Should strip non-printable ASCII control characters but preserve whitespace (WCAG)")
    void shouldStripControlCharactersPreservingWhitespace() {
        String input = "Linea 1\nLinea 2\tTab\u0000\u0008\u001FFin";
        String expected = "Linea 1\nLinea 2\tTabFin";
        assertEquals(expected, sanitizer.sanitize(input));
    }

    @Test
    @DisplayName("Should strip invisible Unicode and bidirectional override characters")
    void shouldStripUnicodeInvisibleAndBidiCharacters() {
        String input = "Hola\u200B\u200C\uFEFF\u202EInvertido";
        String expected = "HolaInvertido";
        assertEquals(expected, sanitizer.sanitize(input));
    }

    @Test
    @DisplayName("Should sanitize entire payload map recursively")
    void shouldSanitizeEntirePayloadMap() {
        Map<String, Object> nested = Map.of(
                "comentario", "<b>Genial</b>",
                "votos", 10
        );

        Map<String, Object> payload = Map.of(
                "nombre_usuario", "Carlos <script>alert(1)</script>",
                "edad", 25,
                "activo", true,
                "hobbies", List.of("Futbol", "<style>body{color:red;}</style>"),
                "detalle", nested
        );

        Map<String, Object> sanitized = sanitizer.sanitizePayload(payload);

        assertNotNull(sanitized);
        assertEquals("Carlos &lt;script&gt;alert(1)&lt;/script&gt;", sanitized.get("nombre_usuario"));
        assertEquals(25, sanitized.get("edad"));
        assertEquals(true, sanitized.get("activo"));

        @SuppressWarnings("unchecked")
        List<Object> hobbies = (List<Object>) sanitized.get("hobbies");
        assertEquals("Futbol", hobbies.get(0));
        assertEquals("&lt;style&gt;body{color:red;}&lt;/style&gt;", hobbies.get(1));

        @SuppressWarnings("unchecked")
        Map<String, Object> sanitizedNested = (Map<String, Object>) sanitized.get("detalle");
        assertEquals("&lt;b&gt;Genial&lt;/b&gt;", sanitizedNested.get("comentario"));
        assertEquals(10, sanitizedNested.get("votos"));
    }

    @Test
    @DisplayName("Should return empty map when payload map is null")
    void shouldReturnEmptyMapWhenPayloadIsNull() {
        assertTrue(sanitizer.sanitizePayload(null).isEmpty());
    }

    @Test
    @DisplayName("Should correctly evaluate isSafe")
    void shouldEvaluateIsSafeCorrectly() {
        assertTrue(sanitizer.isSafe(null));
        assertTrue(sanitizer.isSafe(""));
        assertTrue(sanitizer.isSafe("Texto normal sin cosas raras"));
        assertFalse(sanitizer.isSafe("<script>alert(1)</script>"));
        assertFalse(sanitizer.isSafe("Comillas \"dobles\""));
        assertFalse(sanitizer.isSafe("Comillas 'simples'"));
        assertFalse(sanitizer.isSafe("javascript:alert(1)"));
        assertFalse(sanitizer.isSafe("Invisible\u200BSpace"));
    }

    @Test
    @DisplayName("Should meet high-throughput performance requirement (>500 ops/sec)")
    void shouldMeetHighThroughputRequirement() {
        String complexPayload = "<script>alert('xss')</script> Mensaje con 'quotes' y & ampersand en curso de Programación 4";
        int iterations = 20000;
        long minimumOpsPerSecond = 500L;
        for (int i = 0; i < 1000; i++) {
            sanitizer.sanitize(complexPayload);
        }

        long start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            sanitizer.sanitize(complexPayload);
        }
        long durationMillis = (System.nanoTime() - start) / 1_000_000L;
        long opsPerSecond = durationMillis == 0 ? Long.MAX_VALUE : iterations * 1000L / durationMillis;

        assertTrue(opsPerSecond > minimumOpsPerSecond,
                "Sanitizing " + iterations + " strings took " + durationMillis + " ms ("
                        + opsPerSecond + " ops/sec), expected > " + minimumOpsPerSecond + " ops/sec");
    }
}
