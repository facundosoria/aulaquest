package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Guards the production springdoc paths. The test profile overrides the whole
 * {@code application.properties}, so the real file is read from disk instead.
 */
class SpringDocPropertiesTest {

    private static final Path MAIN_PROPERTIES = Path.of("src/main/resources/application.properties");

    private static List<String> springDocEntries(String key) throws IOException {
        return Files.readAllLines(MAIN_PROPERTIES, StandardCharsets.ISO_8859_1).stream()
                .map(String::strip)
                .filter(line -> line.startsWith(key + "="))
                .toList();
    }

    @Test
    void apiDocsPathIsExposedUnderGatewayPrefix() throws IOException {
        assertEquals(List.of("springdoc.api-docs.path=/api/market/v3/api-docs"),
                springDocEntries("springdoc.api-docs.path"));
    }

    @Test
    void swaggerUiPathIsDefinedOnceUnderGatewayPrefix() throws IOException {
        assertEquals(List.of("springdoc.swagger-ui.path=/api/market/swagger-ui.html"),
                springDocEntries("springdoc.swagger-ui.path"));
    }
}
