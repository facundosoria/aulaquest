package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU30, tarea 2 - Lo que publica GitHub Pages desde {@code main:/docs}.
 *
 * <p>Pages ya estaba activo, pero la pagina del contrato cargaba Swagger UI 3, que no sabe leer
 * OpenAPI 3.1: los demas grupos entraban y veian un error en lugar de los endpoints. Estos tests no
 * levantan Spring; leen los archivos que se publican, para que nadie vuelva a una version que no puede
 * mostrar el contrato ni saque el enlace del README.</p>
 */
class PublishedDocsTest {

    /** La pagina publicada: https://2026-p4-be.github.io/tpi-theoristcal-challenge/. */
    private static final String PAGES = "https://2026-p4-be.github.io/tpi-theoristcal-challenge/";

    /** La version de Swagger UI que carga la pagina del contrato. */
    private static final Pattern SWAGGER_UI = Pattern.compile("swagger-ui-dist@(\\d+)\\.(\\d+)\\.(\\d+)/");

    /** Swagger UI lee OpenAPI 3.1 desde la version 5. */
    private static final int FIRST_MAJOR_WITH_OPENAPI_31 = 5;

    @Test
    @DisplayName("HU30 tarea 2: la pagina del contrato carga una version fija de Swagger UI que lee OpenAPI 3.1")
    void hu30Task2ContractPageCanRenderOpenApi31() throws IOException {
        final String page = read("docs", "api_doc", "index.html");
        final Matcher version = SWAGGER_UI.matcher(page);

        assertTrue(version.find(), "La pagina tiene que cargar swagger-ui-dist con una version fija (x.y.z)");
        do {
            assertTrue(Integer.parseInt(version.group(1)) >= FIRST_MAJOR_WITH_OPENAPI_31,
                    "Swagger UI " + version.group(1) + " no lee OpenAPI 3.1");
        } while (version.find());
        assertTrue(page.contains("url: \"swagger.json\""), "La pagina tiene que leer el swagger.json de al lado");
        assertTrue(read("docs", "api_doc", "swagger.json").contains("\"openapi\" : \"3.1"),
                "Si cambia la version de OpenAPI, revisar que Swagger UI la lea");
    }

    @Test
    @DisplayName("HU30 tarea 2: Pages sirve docs/ tal cual y la portada enlaza al contrato")
    void hu30Task2PagesServesTheContractFromTheHome() throws IOException {
        assertTrue(Files.exists(Path.of("docs", ".nojekyll")),
                "Sin .nojekyll, Jekyll ignora las carpetas que empiezan con _ (el sidebar de docsify)");
        assertTrue(read("docs", "index.html").contains("href=\"./api_doc\""), "La portada tiene que enlazar al contrato");
    }

    @Test
    @DisplayName("HU30 tarea 2: el README enlaza al contrato publicado y dice como regenerarlo")
    void hu30Task2ReadmeLinksThePublishedContract() throws IOException {
        final String readme = read("README.md");

        assertTrue(readme.contains(PAGES + "api_doc/"), "Falta el enlace al contrato navegable");
        assertTrue(readme.contains(PAGES + "api_doc/swagger.json"), "Falta el enlace al JSON del contrato");
        assertTrue(readme.contains("-D" + PublishedContractTest.UPDATE + "=true"), "Falta como regenerar el contrato");
        assertFalse(readme.contains("swagger-ui.html"), "Swagger UI local esta en /api/theoretical-challenge/public/docs");
    }

    private static String read(final String first, final String... more) throws IOException {
        return Files.readString(Path.of(first, more), StandardCharsets.UTF_8);
    }
}
