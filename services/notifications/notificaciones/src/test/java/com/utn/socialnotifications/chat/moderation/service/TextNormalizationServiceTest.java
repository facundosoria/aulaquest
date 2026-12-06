package com.utn.socialnotifications.chat.moderation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TextNormalizationServiceTest {

    private TextNormalizationService normalizationService;

    @BeforeEach
    void setUp() {
        normalizationService = new TextNormalizationServiceImpl();
    }

    @Test
    @DisplayName("Should convert text to lowercase, remove accents, and preserve word spaces")
    void shouldRemoveAccentsAndConvertToLowercase() {
        String input = "¡HÓLÁ MÚNDÓ!";
        String result = normalizationService.normalize(input);
        assertEquals("hola mundo", result);
    }

    @Test
    @DisplayName("Should replace leet-speak characters while keeping word boundaries")
    void shouldReplaceLeetSpeak() {
        String input = "h3ll0 w0rld 4nd $tuff";
        String result = normalizationService.normalize(input);
        assertEquals("hello world and stuff", result);
    }

    @Test
    @DisplayName("Should strip intrusive separation characters (dots, underscores, hyphens)")
    void shouldStripSeparators() {
        String input = "h.o.l.a_m_u_n_d_o-t-e-s-t";
        String result = normalizationService.normalize(input);
        assertEquals("holamundotest", result);
    }

    @Test
    @DisplayName("Should deduplicate repeated consecutive characters (3+)")
    void shouldDeduplicateRepeatedCharacters() {
        String input = "hoooolaaaaa";
        String result = normalizationService.normalize(input);
        assertEquals("hola", result);
    }

    @Test
    @DisplayName("Should handle combined evasion attempt: leet + accents + dots + repetitions")
    void shouldHandleCombinedEvasion() {
        String input = "h.0.o.o.l.4.á.á";
        String result = normalizationService.normalize(input);
        assertEquals("hola", result);
    }

    @Test
    @DisplayName("Should normalize spaced and dotted evasions correctly")
    void shouldNormalizeEvasionAttempts() {
        assertEquals("puto", normalizationService.normalize("p.u.t.o"));
        assertEquals("puto", normalizationService.normalize("p u t o"));
        assertEquals("puto", normalizationService.normalize("p_u_t_o"));
        assertEquals("pelotudo", normalizationService.normalize("p3l0tud0"));
        assertEquals("pelotudo", normalizationService.normalize("p e l o t u d o"));
        assertEquals("mierda", normalizationService.normalize("m13rd4"));
        assertEquals("mierda", normalizationService.normalize("mieeerdaaaa"));
    }

    @Test
    @DisplayName("Should remove zero-width and invisible control characters")
    void shouldRemoveZeroWidthCharacters() {
        String input = "p\u200Bu\u200Ct\u200Do";
        assertEquals("puto", normalizationService.normalize(input));
    }

    @Test
    @DisplayName("Should preserve word boundaries in legitimate sentences")
    void shouldPreserveWordBoundariesInLegitimateSentences() {
        assertEquals(
                "el computo del ejercicio dio bien",
                normalizationService.normalize("El cómputo del ejercicio dio bien")
        );
        assertEquals(
                "alguien tiene la solucion del punto 3",
                normalizationService.normalize("¿Alguien tiene la solución del punto 3?")
        );
        assertEquals(
                "hice una copia del repositorio",
                normalizationService.normalize("Hice una copia del repositorio")
        );
        assertEquals(
                "el auto es un campeon garantizado",
                normalizationService.normalize("El auto es un campeón garantizado")
        );
    }

    @Test
    @DisplayName("Should return empty string for null or blank input")
    void shouldHandleNullOrBlank() {
        assertEquals("", normalizationService.normalize(null));
        assertEquals("", normalizationService.normalize("   "));
        assertEquals("", normalizationService.normalizePhonetic(null));
        assertEquals("", normalizationService.normalizePhonetic("   "));
    }

    @Test
    @DisplayName("Should apply phonetic and visual unifications in normalizePhonetic")
    void shouldApplyPhoneticUnifications() {
        // v -> u
        assertEquals("putito", normalizationService.normalizePhonetic("pvtito"));
        assertEquals("puta", normalizationService.normalizePhonetic("pvta"));
        assertEquals("culo", normalizationService.normalizePhonetic("cvlo"));

        // k / qu / q -> c
        assertEquals("caca", normalizationService.normalizePhonetic("kaka"));
        assertEquals("cbron", normalizationService.normalizePhonetic("kbron"));
        assertEquals("ceso", normalizationService.normalizePhonetic("queso"));
        assertEquals("clo", normalizationService.normalizePhonetic("qlo"));

        // z -> s
        assertEquals("asesino", normalizationService.normalizePhonetic("azezino"));
        assertEquals("nasi", normalizationService.normalizePhonetic("nazi"));

        // y -> i, w -> u, x -> j
        assertEquals("gai", normalizationService.normalizePhonetic("gay"));
        assertEquals("uacho", normalizationService.normalizePhonetic("wacho"));
        assertEquals("judio", normalizationService.normalizePhonetic("xudio"));
    }

    @Test
    @DisplayName("Should ensure baseline normalization does not apply aggressive phonetic collapses")
    void shouldKeepBaselineNormalizationSeparate() {
        assertEquals("pvtito", normalizationService.normalize("pvtito"));
        assertEquals("kaka", normalizationService.normalize("kaka"));
        assertEquals("azezino", normalizationService.normalize("azezino"));
    }
}
