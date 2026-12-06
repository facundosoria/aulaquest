package ar.edu.utn.frc.tup.p4.community.agentnotes.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MentionDetectorTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "@agente ¿qué es un record?",
        "Consulta para @agente: records",
        "Hola @AGENTE",
        "(@Agente)",
        "Ver esto,@agente.",
        "linea uno\n@agente linea dos"
    })
    @DisplayName("Detecta la mencion suelta sin importar mayusculas ni puntuacion")
    void detectsStandaloneMention(final String text) {
        assertThat(MentionDetector.mentions(text)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "sin mencion",
        "@agentes no es el agente",
        "@agente_bot tampoco",
        "mail a juan@agente.com",
        "agente sin arroba",
        "`@agente` en codigo inline",
        "```\n@agente dentro de un bloque\n```",
        "~~~java\n// @agente\n~~~",
        "```\n@agente bloque sin cerrar"
    })
    @DisplayName("No detecta palabras pegadas, mails ni menciones dentro de codigo")
    void ignoresGluedWordsAndCode(final String text) {
        assertThat(MentionDetector.mentions(text)).isFalse();
    }

    @Test
    @DisplayName("Un texto nulo o en blanco no menciona al agente")
    void nullOrBlankDoesNotMention() {
        assertThat(MentionDetector.mentions(null)).isFalse();
        assertThat(MentionDetector.mentions("   ")).isFalse();
    }

    @Test
    @DisplayName("Una mencion fuera del bloque de codigo cuenta aunque haya otra adentro")
    void mentionOutsideCodeCounts() {
        assertThat(MentionDetector.mentions("```\n@agente\n```\nY ahora si, @agente")).isTrue();
    }

    @Test
    @DisplayName("Una edicion dispara solo cuando agrega la mencion")
    void editTriggersOnlyWhenItAddsTheMention() {
        assertThat(MentionDetector.addedMention("texto viejo", "texto nuevo @agente")).isTrue();
        assertThat(MentionDetector.addedMention(null, "@agente")).isTrue();
        assertThat(MentionDetector.addedMention("@agente viejo", "@agente nuevo")).isFalse();
        assertThat(MentionDetector.addedMention("@agente viejo", "sin mencion")).isFalse();
        assertThat(MentionDetector.addedMention("`@agente`", "@agente")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<p>Hola @agente, ayuda</p>",
        "<p>@AGENTE</p>",
        "<pre>codigo</pre><p>y ahora @agente</p>",
        "<code>x</code> @agente"
    })
    @DisplayName("HTML: detects the mention outside code")
    void htmlDetectsMentionOutsideCode(final String html) {
        assertThat(MentionDetector.mentions(html, "HTML")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<pre>@agente</pre>",
        "<PRE class=\"x\">\n@agente\n</PRE>",
        "<p>uso <code>@agente</code> asi</p>",
        "<pre><code class=\"language-java\">// @agente\n</code></pre>",
        "<pre>@agente sin cerrar",
        "<p>mail a juan@agente.com</p>"
    })
    @DisplayName("HTML: ignores the mention inside pre and code")
    void htmlIgnoresMentionInsideCode(final String html) {
        assertThat(MentionDetector.mentions(html, "HTML")).isFalse();
    }

    @Test
    @DisplayName("HTML: Markdown fences are text, and pre-like tag names are not code")
    void htmlDoesNotApplyMarkdownRules() {
        assertThat(MentionDetector.mentions("```\n@agente\n```", "HTML")).isTrue();
        assertThat(MentionDetector.mentions("<precious>@agente</precious>", "HTML")).isTrue();
    }

    @Test
    @DisplayName("Markdown and text keep ignoring only Markdown code")
    void otherFormatsKeepMarkdownRules() {
        assertThat(MentionDetector.mentions("<pre>@agente</pre>", "MARKDOWN")).isTrue();
        assertThat(MentionDetector.mentions("<pre>@agente</pre>", "TEXT")).isTrue();
        assertThat(MentionDetector.mentions("`@agente`", "MARKDOWN")).isFalse();
        assertThat(MentionDetector.mentions("`@agente`", null)).isFalse();
    }

    @Test
    @DisplayName("An edit reads each text in its own format")
    void editReadsEachTextInItsFormat() {
        assertThat(MentionDetector.addedMention("<pre>@agente</pre>", "HTML", "@agente", "MARKDOWN")).isTrue();
        assertThat(MentionDetector.addedMention("`@agente`", "MARKDOWN", "<p>@agente</p>", "HTML")).isTrue();
        assertThat(MentionDetector.addedMention("<p>@agente</p>", "HTML", "<pre>@agente</pre>", "HTML")).isFalse();
        assertThat(MentionDetector.addedMention("@agente", "MARKDOWN", "<p>@agente</p>", "HTML")).isFalse();
    }
}
