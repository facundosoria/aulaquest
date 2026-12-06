package ar.edu.utn.frc.tup.p4.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** HU109-CA5 (#8221) - El HTML de Moodle se guarda como texto, conservando los saltos de linea y el codigo. */
class MoodleTextTest {

    @Test
    @DisplayName("HU109-CA5: se quitan las etiquetas y se decodifican las entidades")
    void tagsAreRemovedAndEntitiesDecoded() {
        assertThat(MoodleText.fromHtml("<p>¿Qué estructura sigue la política <strong>LIFO</strong> &amp; FIFO?</p>"))
                .isEqualTo("¿Qué estructura sigue la política LIFO & FIFO?");
    }

    @Test
    @DisplayName("HU109-CA5 / escenario 3: el codigo de un <pre> queda con sus simbolos, su sangria y sus saltos")
    void codeKeepsItsSymbolsIndentationAndLineBreaks() {
        final String html = "<p>¿Qué imprime?</p>\n<pre>for (int i = 0; i &lt; 3; i++) {\n"
                + "    System.out.println(i &gt; 0);\n}</pre>";

        assertThat(MoodleText.fromHtml(html))
                .isEqualTo("¿Qué imprime?\nfor (int i = 0; i < 3; i++) {\n    System.out.println(i > 0);\n}");
    }

    @Test
    @DisplayName("HU109-CA5 / escenario 3: dentro de <pre> no se toca nada: ni la sangria de la primera linea, ni las lineas "
            + "en blanco, ni los espacios del final (revision del #133)")
    void codeIsKeptExactlyAsWritten() {
        assertThat(MoodleText.fromHtml("<pre>    int x = 1;\n\n\n    return x;  </pre>"))
                .isEqualTo("    int x = 1;\n\n\n    return x;  ");
        assertThat(MoodleText.fromHtml("<p>  Mirá:   </p>\n\n<pre>  a &lt; b</pre>\n<p>Listo.  </p>"))
                .isEqualTo("Mirá:\n  a < b\nListo.");
    }

    @Test
    @DisplayName("HU109-CA5: los parrafos y los <br> son saltos de linea, y los espacios del HTML se juntan")
    void blocksAndBreaksAreLineBreaks() {
        assertThat(MoodleText.fromHtml("<p>Primera   linea<br>segunda</p>\n   <p>  Tercera</p><ul><li>uno</li><li>dos</li></ul>"))
                .isEqualTo("Primera linea\nsegunda\nTercera\nuno\ndos");
    }

    @Test
    @DisplayName("HU109-CA5: un texto sin HTML queda igual")
    void plainTextStaysTheSame() {
        assertThat(MoodleText.fromHtml("HTTP funciona sobre TCP.")).isEqualTo("HTTP funciona sobre TCP.");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<p><img src=\"@@PLUGINFILE@@/diagrama.png\"></p>",
        "<p>Mirá el diagrama: @@PLUGINFILE@@/diagrama.png</p>",
        "<p><img src=\"data:image/png;base64,AAAA\"></p>",
        "<video src=\"clase.mp4\"></video>"
    })
    @DisplayName("HU109-CA2: una imagen, un archivo de Moodle o un video embebido se detectan")
    void embeddedFilesAreDetected(final String html) {
        assertThat(MoodleText.embedsFile(html)).isTrue();
    }

    @Test
    @DisplayName("HU109-CA2: un enunciado sin archivos no tiene nada embebido")
    void aStatementWithoutFilesEmbedsNothing() {
        assertThat(MoodleText.embedsFile("<p>¿Qué es una <code>&lt;img&gt;</code>?</p>")).isFalse();
    }
}
