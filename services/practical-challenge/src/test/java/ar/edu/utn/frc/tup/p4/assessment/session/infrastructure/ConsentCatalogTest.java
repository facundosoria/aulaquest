package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsentText;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.DefaultResourceLoader;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConsentCatalogTest {

    private static final Duration SKEW = Duration.ofMinutes(2);

    private static ConsentCatalog catalogOf(String current, Set<String> accepted) {
        return new ConsentCatalog(new ConsentProperties(current, "es", accepted, SKEW), new DefaultResourceLoader());
    }

    @Test
    void theHashDoesNotDependOnLineEndingsOrTrailingSpaces() {
        String lf = "# Título\n\nPrimera línea\nSegunda línea\n";
        String crlf = "# Título\r\n\r\nPrimera línea\r\nSegunda línea\r\n";
        String cr = "# Título\r\rPrimera línea\rSegunda línea\r";
        String spaces = "# Título  \n\nPrimera línea\t\nSegunda línea   \n\n\n";
        String bom = "﻿" + lf;

        String expected = ConsentCatalog.hash(ConsentCatalog.normalize(lf));

        for (String variant : List.of(crlf, cr, spaces, bom)) {
            assertThat(ConsentCatalog.hash(ConsentCatalog.normalize(variant))).isEqualTo(expected);
        }
    }

    @Test
    void normalizingGivesLfAndExactlyOneFinalLineEnd() {
        assertThat(ConsentCatalog.normalize("a  \r\nb\r\n\r\n\r\n")).isEqualTo("a\nb\n");
        assertThat(ConsentCatalog.normalize("a\n\nb")).isEqualTo("a\n\nb\n");
    }

    @Test
    void anotherWordMeansAnotherHash() {
        assertThat(ConsentCatalog.hash(ConsentCatalog.normalize("Cinco años\n")))
                .isNotEqualTo(ConsentCatalog.hash(ConsentCatalog.normalize("Seis años\n")));
    }

    @Test
    void theHashIsLowercaseHexSha256() {
        assertThat(ConsentCatalog.hash("abc")).isEqualTo(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void loadsTheCurrentVersionWithItsHash() {
        ConsentText current = catalogOf("1", Set.of()).current();

        assertThat(current.version()).isEqualTo("1");
        assertThat(current.locale()).isEqualTo("es");
        assertThat(current.textHash()).isEqualTo(ConsentCatalog.hash(current.text())).matches("[0-9a-f]{64}");
        assertThat(current.text()).endsWith("\n").doesNotContain("\r");
    }

    @Test
    void theReleasedTextHasTheSixSectionsInOrder() {
        String text = catalogOf("1", Set.of()).current().text();

        List<String> headings = Pattern.compile("^## (.+)$", Pattern.MULTILINE).matcher(text).results()
                .map(match -> match.group(1)).toList();
        assertThat(headings).containsExactly("1. Qué se registra", "2. Qué no se registra", "3. Para qué sirve",
                "4. Quién puede verlo", "5. Cuánto tiempo se guarda", "6. Qué pasa si no aceptás");
    }

    @Test
    void theReleasedTextSaysWhatIsAndIsNotRecordedAndForHowLong() {
        String text = catalogOf("1", Set.of()).current().text();

        assertThat(text).contains("archivos", "terminal", "Git", "inteligencia artificial", "estado de conexión")
                .contains("cámara", "micrófono", "pantalla", "resto de tu computadora")
                .contains("no es una sanción").contains("profesores del curso").contains("cinco años");
    }

    @Test
    void versionTwoKeepsTheSixSectionsAndAddsTheClipboardAndFocusDisclosures() {
        ConsentCatalog catalog = catalogOf("2", Set.of("1"));
        String text = catalog.current().text();

        List<String> headings = Pattern.compile("^## (.+)$", Pattern.MULTILINE).matcher(text).results()
                .map(match -> match.group(1)).toList();
        assertThat(headings).containsExactly("1. Qué se registra", "2. Qué no se registra", "3. Para qué sirve",
                "4. Quién puede verlo", "5. Cuánto tiempo se guarda", "6. Qué pasa si no aceptás");
        assertThat(text).contains("copiar y pegar", "foco", "portapapeles", "pulsaciones de teclado", "secretos")
                .contains("cámara", "micrófono", "pantalla", "no es una sanción", "profesores del curso", "cinco años");
        assertThat(catalog.current().textHash()).isNotEqualTo(catalog.find("1").orElseThrow().textHash());
    }

    @Test
    void theReleasedVersionOneIsNeverEdited() {
        assertThat(catalogOf("1", Set.of()).current().textHash())
                .isEqualTo("8c861f7812b73dd79558e3d093aab8431de2f5061b3f730e56d9d204365e9231");
    }

    @Test
    void theReleasedVersionTwoIsNeverEdited() {
        assertThat(catalogOf("2", Set.of()).current().textHash())
                .isEqualTo("0920838f83a34cf51e0b60118e38dd6398e0e1bd1f10d322edcd53e3d247d20e");
    }

    @Test
    void versionThreeKeepsTheSixSectionsAndAddsThePreviewWindowDisclosures() {
        ConsentCatalog catalog = catalogOf("3", Set.of("2"));
        String text = catalog.current().text();

        List<String> headings = Pattern.compile("^## (.+)$", Pattern.MULTILINE).matcher(text).results()
                .map(match -> match.group(1)).toList();
        assertThat(headings).containsExactly("1. Qué se registra", "2. Qué no se registra", "3. Para qué sirve",
                "4. Quién puede verlo", "5. Cuánto tiempo se guarda", "6. Qué pasa si no aceptás");
        assertThat(text).contains("vista previa", "herramientas para desarrolladores", "consola",
                "tachan los secretos", "dirección distinta de la permitida")
                .contains("copiar y pegar", "foco", "portapapeles", "pulsaciones de teclado", "cámara", "micrófono",
                        "no es una sanción", "profesores del curso", "cinco años");
        assertThat(text).contains("no se registra qué escribís ni qué modificás ahí");
        assertThat(catalog.current().textHash())
                .isEqualTo("017e217e617817b1182acda54d84ba3c7cc3ee2e0de3ffd78e78667abab2d011")
                .isNotEqualTo(catalog.find("2").orElseThrow().textHash());
    }

    @Test
    void versionFourAddsTheInsertionAndTheStudentComparisonDisclosures() {
        ConsentCatalog catalog = catalogOf("4", Set.of("3"));
        String text = catalog.current().text();

        List<String> headings = Pattern.compile("^## (.+)$", Pattern.MULTILINE).matcher(text).results()
                .map(match -> match.group(1)).toList();
        assertThat(headings).containsExactly("1. Qué se registra", "2. Qué no se registra", "3. Para qué sirve",
                "4. Comparación entre alumnos", "5. Quién puede verlo", "6. Cuánto tiempo se guarda",
                "7. Qué pasa si no aceptás");
        assertThat(text).contains("sin que uses el atajo de pegar", "nunca el texto en sí",
                "una huella de tu equipo", "detectar copias entre entregas", "mismo desafío y curso",
                "No son una acusación", "A los demás alumnos no se les muestra tu código")
                .contains("vista previa", "herramientas para desarrolladores", "no es una sanción", "cinco años");
        assertThat(catalog.current().textHash())
                .isEqualTo("7cc82e47571445a29f32a563f0862ca1b24998ab438140fc5d5792c43ff77b0d")
                .isNotEqualTo(catalog.find("3").orElseThrow().textHash());
    }

    @Test
    void versionFiveKeepsTheSevenSectionsAndAddsTheConsoleMessagesOfThePreview() {
        ConsentCatalog catalog = catalogOf("5", Set.of("4"));
        String text = catalog.current().text();

        List<String> headings = Pattern.compile("^## (.+)$", Pattern.MULTILINE).matcher(text).results()
                .map(match -> match.group(1)).toList();
        assertThat(headings).containsExactly("1. Qué se registra", "2. Qué no se registra", "3. Para qué sirve",
                "4. Comparación entre alumnos", "5. Quién puede verlo", "6. Cuánto tiempo se guarda",
                "7. Qué pasa si no aceptás");
        assertThat(text).contains("los mensajes que tu página escribe en esa consola", "console.log",
                "con los secretos tachados", "no la expresión que escribiste")
                .contains("sin que uses el atajo de pegar", "una huella de tu equipo", "No son una acusación",
                        "no se registra qué escribís ni qué modificás ahí", "cinco años")
                .doesNotContain("asistente de inteligencia artificial del entorno");
        assertThat(catalog.current().textHash())
                .isEqualTo("28cb0687e2f4b076ebff853cfc6253cd13cd780f921ec5d8f0ccf68398d3fa97")
                .isNotEqualTo(catalog.find("4").orElseThrow().textHash());
    }

    @Test
    void versionSixKeepsVersionFiveAndAddsTheAiAssistantDisclosures() {
        ConsentCatalog catalog = catalogOf("6", Set.of("5"));
        String text = catalog.current().text();

        List<String> headings = Pattern.compile("^## (.+)$", Pattern.MULTILINE).matcher(text).results()
                .map(match -> match.group(1)).toList();
        assertThat(headings).containsExactly("1. Qué se registra", "2. Qué no se registra", "3. Para qué sirve",
                "4. Comparación entre alumnos", "5. Quién puede verlo", "6. Cuánto tiempo se guarda",
                "7. Qué pasa si no aceptás");
        assertThat(text).contains("los mensajes que tu página escribe en esa consola", "una huella de tu equipo",
                        "no la expresión que escribiste", "cinco años")
                .contains("asistente de inteligencia artificial del entorno", "las preguntas que le hacés",
                        "el código que te devuelve")
                .contains("los cambios que el asistente propone en tus archivos", "la ruta del archivo",
                        "una huella del cambio propuesto", "una huella de cada línea que agrega",
                        "si lo rechazás", "deshacés o borrás líneas")
                .contains("quién lanzó cada ejecución de tu código")
                .contains("configuración del IDE relacionados con la inteligencia artificial",
                        "una huella de sus valores", "fuera de la carpeta de tu proyecto",
                        "la huella alcanza para deducir el valor")
                .contains("cuánta ayuda de inteligencia artificial usaste");
        assertThat(catalog.current().textHash())
                .isEqualTo("2aba5a098997ebf9d4d1fd8abd9f37c8a09c3af6a8ce6f9ad6b1d3bac0a1ccf5")
                .isNotEqualTo(catalog.find("5").orElseThrow().textHash());
    }

    @Test
    void versionSevenKeepsVersionSixAndAddsTheConsoleOfTheDeveloperTools() {
        ConsentCatalog catalog = catalogOf("7", Set.of("6"));
        String text = catalog.current().text();

        List<String> headings = Pattern.compile("^## (.+)$", Pattern.MULTILINE).matcher(text).results()
                .map(match -> match.group(1)).toList();
        assertThat(headings).containsExactly("1. Qué se registra", "2. Qué no se registra", "3. Para qué sirve",
                "4. Comparación entre alumnos", "5. Quién puede verlo", "6. Cuánto tiempo se guarda",
                "7. Qué pasa si no aceptás");
        assertThat(text).contains("lo que escribís en la consola de las herramientas para desarrolladores",
                        "cada expresión que ejecutás", "su resultado", "o el error si falló")
                .contains("lo que hacés dentro de las herramientas para desarrolladores fuera de su consola")
                .doesNotContain("pero no la expresión que escribiste")
                .contains("los mensajes que tu página escribe en esa consola", "una huella de tu equipo",
                        "asistente de inteligencia artificial del entorno", "cinco años")
                .contains("Deshabilitar las extensiones del entorno de práctica", "nota 0", "señal grave",
                        "corregir la nota");
        assertThat(catalog.current().textHash())
                .isEqualTo("3c83ed3f42a59ff73f56bd1b9679f3754414afa9a8efdf90a795a856200b5865")
                .isNotEqualTo(catalog.find("6").orElseThrow().textHash());
    }

    @Test
    void theReleasedVersionFourIsNeverEdited() {
        assertThat(catalogOf("4", Set.of()).current().textHash())
                .isEqualTo("7cc82e47571445a29f32a563f0862ca1b24998ab438140fc5d5792c43ff77b0d");
    }

    @Test
    void byDefaultVersionSevenIsCurrentVersionsTwoToSixStayAcceptedAndVersionOneIsRetired() {
        new ApplicationContextRunner()
                .withUserConfiguration(DefaultsConfig.class)
                .run(context -> {
                    ConsentCatalog catalog = new ConsentCatalog(context.getBean(ConsentProperties.class),
                            new DefaultResourceLoader());

                    assertThat(catalog.current().version()).isEqualTo("7");
                    assertThat(catalog.find("6")).isPresent();
                    assertThat(catalog.find("5")).isPresent();
                    assertThat(catalog.find("4")).isPresent();
                    assertThat(catalog.find("3")).isPresent();
                    assertThat(catalog.find("2")).isPresent();
                    assertThat(catalog.find("1")).isEmpty();
                });
    }

    @EnableConfigurationProperties(ConsentProperties.class)
    static class DefaultsConfig {
    }

    @Test
    void onlyTheCurrentAndTheAcceptedVersionsAreFound() {
        ConsentCatalog catalog = catalogOf("1", Set.of("99"));

        assertThat(catalog.find("1")).contains(catalog.current());
        assertThat(catalog.find("99")).isPresent();
        assertThat(catalog.find("99").orElseThrow().textHash()).isNotEqualTo(catalog.current().textHash());
        assertThat(catalog.find("2")).isEmpty();
        assertThat(catalog.find(null)).isEmpty();
        assertThat(catalogOf("1", Set.of()).find("99")).isEmpty();
    }

    @Test
    void startupFailsWhenAConfiguredVersionHasNoText() {
        assertThatThrownBy(() -> catalogOf("8", Set.of())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("8.es.md");
        assertThatThrownBy(() -> catalogOf("1", Set.of("9"))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("9.es.md");
    }

    @Test
    void propertiesOnlyAcceptPlainNames() {
        assertThatThrownBy(() -> new ConsentProperties("../secret", "es", Set.of(), SKEW))
                .hasMessageContaining("current-version");
        assertThatThrownBy(() -> new ConsentProperties("1", "es/x", Set.of(), SKEW))
                .hasMessageContaining("locale");
        assertThatThrownBy(() -> new ConsentProperties("1", "es", Set.of("a b"), SKEW))
                .hasMessageContaining("accepted-versions");
        assertThatThrownBy(() -> new ConsentProperties("1", "es", Set.of(), Duration.ofSeconds(-1)))
                .hasMessageContaining("max-future-skew");
    }
}
