package com.utn.tpi.roadmap.parameters;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Pins the complete wire declaration, including readiness, to a monotonic catalog version. */
class ParameterCatalogTest {

    @Test
    void declarationMatchesItsVersionedSnapshot() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        var catalog = new ParameterCatalog();
        var snapshot = new ParameterCatalog.Snapshot(ParameterCatalog.OWNER,
                ParameterCatalog.CATALOG_VERSION, catalog.parameters());
        try (InputStream expected = getClass().getResourceAsStream(
                "/contracts/parameter-catalog-v" + ParameterCatalog.CATALOG_VERSION + ".json")) {
            assertThat(expected).as("Every catalog version needs an explicit snapshot").isNotNull();
            com.fasterxml.jackson.databind.JsonNode actual = mapper.valueToTree(snapshot);
            assertThat(actual).isEqualTo(mapper.readTree(expected));
        }
    }

    @Test
    void ownedKeysAreUniqueAndFactoryValuesSatisfyDeclaredBounds() {
        var parameters = new ParameterCatalog().parameters();
        assertThat(parameters).extracting(ParameterCatalog.Declaration::paramKey).doesNotHaveDuplicates();
        for (var parameter : parameters) {
            assertThat(parameter.paramKey()).startsWith("t10.").hasSizeLessThanOrEqualTo(50);
            assertThat(parameter.name()).hasSizeLessThanOrEqualTo(100);
            assertThat(parameter.description()).hasSizeLessThanOrEqualTo(500);
            assertThat(parameter.defaultValue()).isBetween(parameter.validationRules().get("min"),
                    parameter.validationRules().get("max"));
            assertThat(parameter.parameterType()).isEqualTo("SYSTEM");
            assertThat(parameter.valueType()).isEqualTo("INTEGER");
        }
    }

    @Test
    void deploymentDefaultAndDeclaredFactoryCannotDrift() throws Exception {
        var settings = new java.util.Properties();
        try (InputStream input = java.nio.file.Files.newInputStream(
                java.nio.file.Path.of("src/main/resources/application.properties"))) {
            settings.load(input);
        }
        assertThat(settings.getProperty("app.rules.max-depth"))
                .isEqualTo("${RULES_MAX_DEPTH:" + ParameterCatalog.DEFAULT_DEPTH_TEXT + "}");
        assertThat(new ParameterCatalog().declaration(ParameterCatalog.MAX_DEPTH).orElseThrow().defaultValue())
                .isEqualTo(Integer.parseInt(ParameterCatalog.DEFAULT_DEPTH_TEXT));
    }
}
